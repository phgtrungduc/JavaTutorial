# 15.3. Kafka nâng cao: các bài toán khi vận hành thật

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi ở vòng Senior, đặc biệt các câu "lag tăng thì làm gì", "rebalance liên tục", "retry mà vẫn giữ thứ tự") — Thời gian ôn đề xuất: 8–10 giờ

File này giả định bạn đã nắm Kafka cơ bản: topic, partition, offset, consumer group, ISR, `acks`, idempotent producer, các mức delivery semantics, `DefaultErrorHandler`, `@RetryableTopic`. Nếu chưa, hãy đọc trước [09.2. Messaging & Distributed Transaction](../09-microservices/02-messaging-distributed-transaction.md). Ở đây chúng ta không học lại định nghĩa. Chúng ta đi thẳng vào những sự cố mà đội vận hành gặp thật: lag tăng lúc 2 giờ sáng, consumer group rebalance không dứt, một partition nóng rực trong khi 11 partition còn lại ngồi chơi, một message hỏng làm tắc cả luồng thanh toán.

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Consumer lag — đo, chẩn đoán và xử lý](#phần-1-consumer-lag--đo-chẩn-đoán-và-xử-lý)
- [Phần 2: Rebalance storm và static membership](#phần-2-rebalance-storm-và-static-membership)
- [Phần 3: Hot partition và chọn partition key](#phần-3-hot-partition-và-chọn-partition-key)
- [Phần 4: Poison pill và retry làm mất thứ tự](#phần-4-poison-pill-và-retry-làm-mất-thứ-tự)
- [Phần 5: Exactly-once read-process-write](#phần-5-exactly-once-read-process-write)
- [Phần 6: Request-reply qua Kafka](#phần-6-request-reply-qua-kafka)
- [Phần 7: Schema evolution và Schema Registry](#phần-7-schema-evolution-và-schema-registry)
- [Phần 8: Log compaction — Kafka như kho state](#phần-8-log-compaction--kafka-như-kho-state)
- [Phần 9: Vận hành và capacity planning](#phần-9-vận-hành-và-capacity-planning)
- [Phần 10: Case study từ các công ty thật](#phần-10-case-study-từ-các-công-ty-thật)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

Sau khi học xong file này, bạn nên tự kiểm tra xem mình đã làm được những việc sau chưa:

- [ ] Định nghĩa được consumer lag (log-end offset trừ committed offset), biết đo bằng `kafka-consumer-groups.sh`, metric `records-lag-max`, Burrow, và giải thích vì sao lag tính theo thời gian hữu ích hơn lag tính theo số message.
- [ ] Có một quy trình chẩn đoán lag tăng: tải vào tăng, consumer chậm, partition lệch, rebalance liên tục, GC pause, poison pill.
- [ ] Giải thích được vòng lặp "xử lý lâu → vượt `max.poll.interval.ms` → bị đá khỏi group → rebalance → xử lý lại" và phân biệt nó với chuyện heartbeat thread / `session.timeout.ms`.
- [ ] So sánh được eager rebalance với cooperative sticky rebalance; biết static membership (`group.instance.id`) giúp gì khi rolling deploy trên Kubernetes và vì sao nó cần tên pod ổn định.
- [ ] Biết giao thức rebalance mới KIP-848 (GA từ Kafka 4.0, bật bằng `group.protocol=consumer`) thay đổi những gì.
- [ ] Nhận diện được hot partition, biết salting key và đánh đổi của nó, biết vì sao tăng số partition phá thứ tự theo key, và biết cách ước lượng số partition ban đầu.
- [ ] Giải thích được vì sao blocking retry làm tắc partition còn retry topic làm đảo thứ tự theo key; mô tả được pattern "park các message cùng key phía sau message lỗi".
- [ ] Mô tả được exactly-once read-process-write: `transactional.id`, producer epoch, zombie fencing, `sendOffsetsToTransaction`, `read_committed`, LSO; và nói rõ giới hạn của nó.
- [ ] Viết được request-reply qua Kafka đúng cách (`ConcurrentHashMap<String, CompletableFuture>` + `orTimeout` + dọn map) hoặc dùng `ReplyingKafkaTemplate`; biết khi nào không nên làm request-reply qua Kafka.
- [ ] Giải thích được các mức compatibility BACKWARD/FORWARD/FULL của Schema Registry và thứ tự deploy producer/consumer tương ứng; biết rủi ro của serializer nhị phân dựa vào thứ tự field.
- [ ] Dùng được compacted topic và tombstone để dựng lại state khi khởi động.
- [ ] Tính được dung lượng đĩa thô từ throughput, retention và replication factor; giải thích được RF=3 + `min.insync.replicas=2`, rack awareness, tiered storage, KRaft, MirrorMaker 2.
- [ ] Kể đúng được vài case study có thật: LinkedIn (Burrow), Uber (retry/DLQ, uReplicator, Consumer Proxy), Netflix (Keystone), Cloudflare.

---

## Phần 1: Consumer lag — đo, chẩn đoán và xử lý

### 1.1. Bài toán: "hệ thống không lỗi gì, nhưng khách hàng nhận thông báo trễ 20 phút"

Hãy hình dung một hệ thống thanh toán. Mỗi giao dịch thành công sinh một event `PaymentCompleted` vào topic `payments` (12 partition). Service `notification-service` (3 instance, mỗi instance concurrency 4, tổng 12 consumer thread) đọc topic này để gửi push notification và email.

Bình thường mọi thứ ổn: producer ghi khoảng 800 message/giây, consumer xử lý khoảng 1.500 message/giây. Đến ngày khuyến mãi, tải tăng lên 3.000 message/giây trong 2 giờ. Không có exception nào trong log, dashboard CPU vẫn xanh, nhưng support bắt đầu nhận phàn nàn "tôi trả tiền xong 20 phút mới có thông báo".

Thủ phạm là **consumer lag** (độ trễ của consumer). Hệ thống không hỏng, nó chỉ chậm hơn tốc độ dữ liệu đổ vào, và khoảng chênh đó tích lũy từng giây.

### 1.2. Lag là gì, chính xác

Mỗi partition là một cuốn sổ chỉ ghi thêm. Có hai con số quan trọng trên mỗi partition:

- **Log-end offset (LEO)**: offset của message *tiếp theo* sẽ được ghi vào partition. Nói nôm na là "trang cuối cùng của cuốn sổ".
- **Committed offset** của một consumer group: offset mà group đó đã commit, nghĩa là "lần tới tôi sẽ đọc tiếp từ đây".

```
Partition payments-3:

offset:   0 ... 9_000  9_001  9_002 ... 13_999  14_000
                         ^                          ^
              committed offset = 9_001     log-end offset = 14_000

lag = 14_000 - 9_001 = 4_999 message
```

**Lag của một partition = log-end offset − committed offset.** Lag của cả group là tổng lag các partition. Chú ý hai chi tiết:

1. Lag tính theo committed offset, không phải theo vị trí consumer đang đọc trong bộ nhớ. Nếu bạn commit theo lô 500 record, lag sẽ "nhảy bậc thang", đó là bình thường.
2. Với consumer dùng `isolation.level=read_committed`, giới hạn đọc được không phải LEO mà là **LSO (last stable offset)**, sẽ nói ở Phần 5. Một transaction treo lâu sẽ làm lag tăng dù consumer rảnh.

So sánh đời thường: LEO là số thứ tự vừa được bấm ở máy lấy số của ngân hàng, committed offset là số mà quầy giao dịch đang gọi. Lag là số người đang ngồi chờ.

### 1.3. Đo lag bằng gì

**Cách 1: dòng lệnh, dùng khi điều tra tại chỗ.**

```bash
kafka-consumer-groups.sh --bootstrap-server kafka:9092 \
  --describe --group notification-service

GROUP                 TOPIC     PARTITION  CURRENT-OFFSET  LOG-END-OFFSET  LAG    CONSUMER-ID       HOST
notification-service  payments  0          120334          120410          76     consumer-1-ab..   /10.0.1.5
notification-service  payments  3          9001            14000           4999   consumer-2-cd..   /10.0.1.6
notification-service  payments  7          88012           88020           8      consumer-3-ef..   /10.0.1.7
...
```

Chỉ cần nhìn bảng này đã có thông tin quý: lag dồn vào một partition (dấu hiệu hot partition hoặc một consumer bị kẹt) hay rải đều mọi partition (consumer nói chung quá chậm)? Cột `CONSUMER-ID` trống nghĩa là partition đó đang không có ai đọc, thường do đang rebalance.

**Cách 2: metric phía client.** Kafka consumer tự tính lag cho các partition nó đang được giao và đưa ra qua JMX:

- `records-lag-max`: lag lớn nhất trong các partition consumer đang đọc (nhóm metric `consumer-fetch-manager-metrics`).
- `records-lag` theo từng partition (có tag `topic`, `partition`).

Spring Boot với Micrometer tự bind metric Kafka client, nên trên Prometheus bạn sẽ thấy tên kiểu `kafka_consumer_fetch_manager_records_lag_max`. Điểm yếu: metric này chỉ tồn tại khi consumer *đang sống*. Consumer chết hẳn thì metric biến mất, và một dashboard "không có dữ liệu" rất dễ bị đọc nhầm thành "không có lag".

**Cách 3: giám sát từ bên ngoài.** Vì điểm yếu trên, production nên có một thành phần đứng ngoài, đọc committed offset của group từ broker và so với LEO. Đó là lý do LinkedIn viết **Burrow** (mã nguồn mở, `github.com/linkedin/Burrow`). Burrow không dùng ngưỡng cố định kiểu "lag > 10.000 thì báo động". Nó xem xét một cửa sổ các lần commit gần nhất của từng partition và đánh giá: consumer có đang commit không, offset có tiến lên không, lag có xu hướng tăng không. Kết quả là trạng thái như `OK`, `WARN`, `ERR`, `STOP` (consumer ngừng commit), `STALL` (consumer vẫn commit nhưng offset không tiến). Cách đánh giá theo xu hướng này tránh được hai lỗi kinh điển của ngưỡng cố định: topic tải lớn thì lag 10.000 là chuyện thường, còn topic tải nhỏ thì lag 50 đứng yên 1 giờ đã là sự cố.

Bạn cũng có thể tự tính bằng `AdminClient`, hữu ích khi muốn expose lag thành metric của chính service hoặc làm health check:

```java
@Component
@RequiredArgsConstructor
public class LagInspector {

    private final AdminClient admin;

    /** Trả về lag theo từng partition của một consumer group. */
    public Map<TopicPartition, Long> lagOf(String groupId) throws Exception {
        // 1. Committed offset của group (đọc từ broker, không cần consumer đang sống)
        Map<TopicPartition, OffsetAndMetadata> committed = admin
                .listConsumerGroupOffsets(groupId)
                .partitionsToOffsetAndMetadata()
                .get(5, TimeUnit.SECONDS);

        // 2. Log-end offset của đúng những partition đó
        Map<TopicPartition, OffsetSpec> request = committed.keySet().stream()
                .collect(Collectors.toMap(tp -> tp, tp -> OffsetSpec.latest()));
        Map<TopicPartition, ListOffsetsResult.ListOffsetsResultInfo> ends =
                admin.listOffsets(request).all().get(5, TimeUnit.SECONDS);

        // 3. lag = LEO - committed
        return committed.entrySet().stream().collect(Collectors.toMap(
                Map.Entry::getKey,
                e -> ends.get(e.getKey()).offset() - e.getValue().offset()));
    }
}
```

### 1.4. Lag theo số message hay theo thời gian?

"Lag = 50.000" nghe đáng sợ, nhưng nếu consumer xử lý 10.000 message/giây thì đó chỉ là 5 giây chậm trễ. Ngược lại "lag = 200" trên topic mà mỗi message mất 3 giây xử lý là 10 phút. Người dùng và SLA không quan tâm số message, họ quan tâm **thời gian**: "thông báo đến chậm bao lâu".

Có hai cách quy lag ra thời gian:

1. **Ước lượng**: lag theo message chia cho tốc độ tiêu thụ. Dự án `kafka-lag-exporter` (mã nguồn mở) làm theo hướng nội suy từ lịch sử offset và timestamp.
2. **Đo trực tiếp**: lấy `record.timestamp()` (thời điểm producer tạo hoặc broker ghi message) so với thời điểm consumer xử lý. Đây là **end-to-end latency** và là con số nên đặt cảnh báo.

Cloudflare mô tả trong bài viết năm 2022 về nền tảng Kafka nội bộ rằng họ đo lag bằng *khoảng thời gian* giữa offset được commit cuối cùng và offset được produce cuối cùng, và mỗi topic mới tự động có cảnh báo lag cao.

```java
@KafkaListener(topics = "payments", groupId = "notification-service")
public void onPayment(ConsumerRecord<String, PaymentCompleted> rec) {
    // Thời gian từ lúc message được ghi tới lúc bắt đầu xử lý
    long ageMs = System.currentTimeMillis() - rec.timestamp();
    meterRegistry.timer("payments.consume.age").record(ageMs, TimeUnit.MILLISECONDS);

    notificationService.send(rec.value());
}
```

Lưu ý: `rec.timestamp()` phụ thuộc cấu hình `message.timestamp.type` của topic (`CreateTime` mặc định là giờ của producer, `LogAppendTime` là giờ của broker). Nếu đồng hồ máy producer lệch thì số đo lệch theo.

### 1.5. Quy trình chẩn đoán khi lag tăng

Khi nhận cảnh báo, đừng vội "thêm pod". Hãy đi theo thứ tự câu hỏi sau, mỗi câu loại trừ một nhóm nguyên nhân.

**Câu hỏi 1: lag tăng ở tất cả partition hay chỉ vài partition?**
- Tất cả partition: tải vào tăng hoặc consumer nói chung chậm đi. Sang câu 2.
- Chỉ một vài partition: nghi hot partition (Phần 3), một poison pill đang bị retry mãi ở partition đó (Phần 4), hoặc một instance consumer cụ thể đang ốm (GC, CPU throttling, node xấu).

**Câu hỏi 2: tốc độ produce có tăng không?** So `rate(LEO)` với `rate(committed offset)`. Nếu produce tăng gấp 3 mà consume không đổi, đây là bài toán capacity. Nếu produce không đổi mà consume giảm, consumer đang chậm đi.

**Câu hỏi 3: consumer chậm vì đâu?** Thường nhất là phụ thuộc bên dưới (database, HTTP API, Redis) chậm. Xem latency của các lời gọi ra ngoài trong listener. Một câu `UPDATE` chờ lock 200 ms nhân 500 record là 100 giây cho một lần poll.

**Câu hỏi 4: có rebalance liên tục không?** Tìm trong log consumer các dòng như `Revoking previously assigned partitions`, `(Re-)joining group`, hoặc lỗi `CommitFailedException` kèm gợi ý về `max.poll.interval.ms`. Mỗi lần rebalance là một khoảng toàn group (với eager protocol) ngừng đọc. Xem Phần 2.

**Câu hỏi 5: JVM có khỏe không?** GC pause dài (Full GC vài giây) làm consumer ngừng xử lý, đôi khi làm lỡ heartbeat và kéo theo rebalance. Kiểm tra GC log, heap usage, và trên Kubernetes thì xem CPU throttling (`container_cpu_cfs_throttled_seconds_total`): pod bị giới hạn CPU sẽ chậm đi mà không có lỗi gì.

### 1.6. Các cách xử lý, từ rẻ tới đắt

1. **Scale consumer tới bằng số partition.** 12 partition thì tối đa 12 consumer thread hữu ích trong một group. Consumer thứ 13 ngồi không. Đây là giới hạn cứng của mô hình consumer group.
2. **Làm cho mỗi message rẻ hơn.** Gom ghi DB theo lô (batch insert), cache dữ liệu tra cứu, bỏ những lời gọi đồng bộ không cần thiết. Batch listener của Spring Kafka giúp ở đây:

```java
@Bean
ConcurrentKafkaListenerContainerFactory<String, PaymentCompleted> batchFactory(
        ConsumerFactory<String, PaymentCompleted> cf) {
    var factory = new ConcurrentKafkaListenerContainerFactory<String, PaymentCompleted>();
    factory.setConsumerFactory(cf);
    factory.setBatchListener(true);   // listener nhận List thay vì từng record
    factory.setConcurrency(4);
    return factory;
}

@KafkaListener(topics = "payments", containerFactory = "batchFactory")
public void onBatch(List<PaymentCompleted> events) {
    // 1 câu INSERT ... VALUES (...), (...), ... thay cho 500 câu INSERT riêng lẻ
    notificationRepository.insertAll(events.stream().map(Notification::from).toList());
}
```

3. **Tăng song song vượt số partition mà vẫn giữ thứ tự theo key**: dùng Confluent Parallel Consumer hoặc share groups. Đây là chủ đề riêng, xem [15.4. Work queue và head-of-line blocking](04-work-queue-va-head-of-line-blocking.md).
4. **Tăng số partition.** Hiệu quả nhưng có tác dụng phụ với thứ tự theo key, xem Phần 3.
5. **Tách luồng**: phần quan trọng (push notification) một consumer group, phần chậm và ít quan trọng (gửi email marketing) một group khác, để phần chậm không kéo phần nhanh.
6. **Chấp nhận lag có kiểm soát**: nếu tải đỉnh chỉ kéo dài 2 giờ và consumer bắt kịp sau đó, có khi chỉ cần SLA rõ ràng và cảnh báo theo thời gian thay vì đầu tư thêm hạ tầng. Kafka được thiết kế để làm bộ đệm hấp thụ tải đỉnh, lag tạm thời không phải là lỗi.

### 1.7. Trade-off và giới hạn

- Thêm consumer làm rebalance thường xuyên hơn và chỉ có ích tới mức bằng số partition.
- Batch listener tăng throughput nhưng làm xử lý lỗi phức tạp hơn: một record hỏng trong lô 500 thì commit tới đâu? Spring Kafka có `BatchListenerFailedException` để chỉ ra record lỗi nằm ở vị trí nào trong lô.
- Cảnh báo theo số message dễ báo động giả; cảnh báo theo thời gian cần timestamp đáng tin.

### 1.8. Ai đang dùng

- **LinkedIn** viết và mở mã nguồn Burrow để giám sát lag theo xu hướng, không theo ngưỡng.
- **Cloudflare** tự động tạo cảnh báo lag cao (đo theo thời gian) cho mỗi topic, và có dashboard tốc độ produce, tốc độ consume và độ lệch partition.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Lag là log-end offset trừ committed offset, tôi đo bằng `kafka-consumer-groups.sh` khi điều tra và bằng một công cụ bên ngoài như Burrow hoặc lag exporter cho cảnh báo, vì metric phía client biến mất khi consumer chết. Tôi cảnh báo theo lag thời gian chứ không theo số message. Khi lag tăng, tôi xem nó tăng ở mọi partition hay vài partition, so tốc độ produce và consume, rồi kiểm tra downstream chậm, rebalance liên tục, GC và CPU throttling. Cách xử lý tùy nguyên nhân: scale tới bằng số partition, batch hóa, tách luồng, hoặc dùng Parallel Consumer nếu cần song song hơn mà vẫn giữ thứ tự theo key."

---

## Phần 2: Rebalance storm và static membership

### 2.1. Bài toán: consumer group rebalance không dứt

Một hệ thống đặt lệnh chứng khoán có service `settlement-consumer` đọc topic `trades`. Mỗi trade cần gọi một API đối soát bên ngoài, trung bình 600 ms, có lúc lên 1,5 giây. Cấu hình để mặc định:

```yaml
spring:
  kafka:
    consumer:
      group-id: settlement
      # max.poll.records mặc định = 500
      # max.poll.interval.ms mặc định = 300000 (5 phút)
```

Ngày thường mọi thứ ổn. Một hôm API đối soát chậm, trung bình 800 ms. Log bắt đầu xuất hiện:

```
WARN  Consumer clientId=consumer-settlement-1 ... consumer poll timeout has expired.
      This means the time between subsequent calls to poll() was longer than the
      configured max.poll.interval.ms, which typically implies that the poll loop
      is spending too much time processing messages...
ERROR CommitFailedException: Offset commit cannot be completed since the consumer
      is not part of an active group for auto partition assignment...
INFO  Revoking previously assigned partitions [trades-0, trades-1, trades-2]
INFO  (Re-)joining group
```

Rồi cứ thế lặp lại hàng giờ: lag tăng, các trade bị xử lý lại nhiều lần, API đối soát nhận request trùng.

### 2.2. Hai cơ chế "còn sống" khác nhau của consumer

Để hiểu vòng lặp này, phải tách bạch hai cơ chế mà người mới hay nhập làm một.

**Cơ chế 1: heartbeat, kiểm tra "process còn sống không".** Từ Kafka 0.10.1, consumer Java có một **heartbeat thread** chạy nền, định kỳ (`heartbeat.interval.ms`, mặc định 3 giây) gửi tín hiệu tới **group coordinator** (một broker quản lý group này). Nếu coordinator không nhận heartbeat trong `session.timeout.ms` (mặc định 45 giây từ Kafka 3.0), nó coi consumer đã chết. Cơ chế này bắt được trường hợp process crash, máy mất mạng, hoặc JVM đứng hình vì GC quá lâu.

**Cơ chế 2: poll interval, kiểm tra "vòng xử lý còn tiến triển không".** Heartbeat thread chạy riêng nên vẫn đập đều ngay cả khi thread xử lý của bạn đang kẹt vô hạn. Để bắt trường hợp đó, consumer tự kiểm tra: nếu khoảng thời gian giữa hai lần gọi `poll()` vượt `max.poll.interval.ms` (mặc định 5 phút), consumer chủ động rời group.

So sánh đời thường: heartbeat là nhân viên bấm thẻ mỗi 3 giây để báo "tôi còn ở công ty". Poll interval là quản lý hỏi "anh nhận việc lúc 9 giờ, giờ đã 9 giờ 5 phút mà chưa xong để nhận việc mới, có chuyện gì?". Một người có thể bấm thẻ đều đặn mà vẫn ngồi kẹt một việc mãi.

### 2.3. Vòng lặp chết người

Giờ ghép lại với con số:

```
poll() trả về 500 record
500 record × 800 ms = 400 giây  >  max.poll.interval.ms = 300 giây

t=0s     poll() → 500 record, bắt đầu xử lý
t=300s   consumer vượt max.poll.interval.ms → rời group
         coordinator bắt đầu rebalance, partition của nó giao cho consumer khác
t=400s   xử lý xong 500 record, cố commit offset → CommitFailedException
         (nó không còn là thành viên, offset KHÔNG được commit)
         poll() lần nữa → join lại group → thêm một lần rebalance
         consumer mới nhận partition và đọc lại từ committed offset cũ
         → xử lý lại chính 500 record vừa rồi, cũng mất 400 giây
         → lại vượt 300 giây → lại bị đá ...
```

Đây là **rebalance storm**: các rebalance nối đuôi nhau, mỗi lần toàn bộ group (với eager protocol) dừng đọc, offset không bao giờ tiến, và mọi message bị xử lý nhiều lần. Hệ thống trông như đang làm việc cật lực nhưng thực chất giẫm chân tại chỗ.

### 2.4. Cách làm ngây thơ và vì sao hỏng

**Ngây thơ 1: tăng `session.timeout.ms` lên 10 phút.** Sai cơ chế. Session timeout là của heartbeat thread, vốn vẫn đập đều. Thứ bị vượt là `max.poll.interval.ms`. Tăng session timeout chỉ làm việc phát hiện consumer chết thật chậm đi 10 phút.

**Ngây thơ 2: tăng `max.poll.interval.ms` lên 1 giờ.** Hết rebalance, nhưng nếu một consumer bị treo thật (deadlock, chờ socket không timeout) thì phải 1 giờ sau partition của nó mới được giao cho người khác. Trong 1 giờ đó partition bị "đóng băng".

**Ngây thơ 3: xử lý bất đồng bộ trong listener** (đẩy record sang một thread pool rồi return ngay). `poll()` được gọi lại nhanh, hết bị đá, nhưng offset được commit trước khi xử lý xong: crash là mất message, và thứ tự theo partition không còn.

### 2.5. Giải pháp: làm cho một vòng poll luôn ngắn hơn giới hạn, có biên an toàn

Nguyên tắc: **`max.poll.records × thời gian xử lý tệ nhất của một record` phải nhỏ hơn nhiều so với `max.poll.interval.ms`.**

Với ví dụ trên: thời gian tệ nhất 1,5 giây/record. Chọn `max.poll.records = 50` thì một vòng tối đa 75 giây, cách xa giới hạn 300 giây. Throughput không giảm, vì poll nhiều lần hơn với lô nhỏ hơn chỉ tốn thêm chút overhead mạng.

Đồng thời, **mọi lời gọi ra ngoài phải có timeout**. Một HTTP client không có read timeout có thể treo vô hạn và không cấu hình Kafka nào cứu được.

```yaml
spring:
  kafka:
    consumer:
      group-id: settlement
      max-poll-records: 50              # lô nhỏ: 50 × 1,5 s = 75 s tệ nhất
      heartbeat-interval: 3s
      properties:
        max.poll.interval.ms: 300000    # giữ 5 phút, có biên an toàn x4
        session.timeout.ms: 45000       # phát hiện process chết sau 45 s
        partition.assignment.strategy: org.apache.kafka.clients.consumer.CooperativeStickyAssignor
```

Nếu xử lý mỗi record thật sự dài (vài phút, ví dụ tạo báo cáo), Kafka consumer group không phải mô hình phù hợp; khi đó nên dùng work queue, xem [15.4](04-work-queue-va-head-of-line-blocking.md).

### 2.6. Eager vs Cooperative Sticky: rebalance "dừng cả nhà" hay "chỉ dời đồ cần dời"

Ngay cả khi không có storm, mỗi lần deploy hay scale cũng sinh rebalance. Cách rebalance diễn ra phụ thuộc **assignor** (thuật toán chia partition).

**Eager rebalance** (cách cũ, dùng bởi `RangeAssignor`, `RoundRobinAssignor`, `StickyAssignor`): khi rebalance bắt đầu, *mọi* consumer thu hồi *toàn bộ* partition của mình, rồi cả group nhận phân công mới. Giữa hai bước đó cả group không đọc gì. Đây là "stop-the-world".

**Cooperative rebalance** (KIP-429, Kafka 2.4, dùng bởi `CooperativeStickyAssignor`): mỗi consumer giữ nguyên các partition không cần di chuyển và tiếp tục đọc chúng. Chỉ những partition thực sự phải chuyển chủ mới bị thu hồi, qua hai vòng rebalance ngắn.

```
3 consumer, 6 partition. C3 được thêm vào group (trước đó C1, C2 mỗi người 3 partition).

Eager:
  C1: [p0 p1 p2] → thu hồi hết → []  → nhận [p0 p1]
  C2: [p3 p4 p5] → thu hồi hết → []  → nhận [p3 p4]
  C3:                              []  → nhận [p2 p5]
  => cả 6 partition ngừng đọc trong lúc rebalance

Cooperative sticky:
  Vòng 1: C1 giữ [p0 p1], chỉ nhả p2; C2 giữ [p3 p4], chỉ nhả p5
  Vòng 2: C3 nhận [p2 p5]
  => p0, p1, p3, p4 không hề ngừng đọc
```

Lưu ý khi chuyển từ eager sang cooperative trên một group đang chạy: phải rolling hai lần (lần một khai báo cả hai assignor, lần hai bỏ assignor cũ) theo hướng dẫn upgrade của Kafka, nếu không các consumer dùng hai giao thức khác nhau sẽ không thống nhất được. Từ Kafka 3.0, giá trị mặc định của `partition.assignment.strategy` phía client Java là `[RangeAssignor, CooperativeStickyAssignor]`, chính là cấu hình trung gian cho việc chuyển đổi này.

### 2.7. Static membership: rolling deploy trên Kubernetes không gây rebalance

**Bài toán**: bạn có 6 pod consumer. Rolling deploy thay từng pod: pod cũ dừng (consumer gửi LeaveGroup → rebalance), pod mới lên (JoinGroup → rebalance). 6 pod là 12 lần rebalance cho một lần deploy.

**Static membership** (KIP-345, Kafka 2.3) cho mỗi consumer một danh tính cố định bằng `group.instance.id`. Khi consumer có `group.instance.id` dừng, nó *không* gửi LeaveGroup. Coordinator giữ chỗ cho nó tới hết `session.timeout.ms`. Nếu trong khoảng đó một consumer với *cùng* `group.instance.id` quay lại, nó nhận lại đúng các partition cũ, không có rebalance nào.

Điều kiện để hoạt động trên Kubernetes:

1. **Tên phải ổn định qua restart.** Pod của `Deployment` có tên ngẫu nhiên (`settlement-7d9f8-xk2p`), pod mới mang tên mới, nên static membership vô dụng (tệ hơn: các id cũ chiếm chỗ tới khi hết session timeout). Dùng `StatefulSet` (pod tên `settlement-0`, `settlement-1`...) hoặc tự gán id ổn định.
2. **`session.timeout.ms` phải lớn hơn thời gian một pod restart**, ví dụ pod cần 60 giây để khởi động thì đặt 90–120 giây. Đổi lại, khi pod chết hẳn thì partition của nó đứng yên tới hết khoảng này.
3. Với Spring Kafka, nếu container có `concurrency > 1`, Spring tự thêm hậu tố `-0`, `-1`... vào `group.instance.id` cho từng consumer con, nên bạn chỉ cần cấp tiền tố.

```yaml
# StatefulSet: HOSTNAME = settlement-0, settlement-1, ...
spring:
  kafka:
    consumer:
      properties:
        group.instance.id: ${HOSTNAME}
        session.timeout.ms: 120000   # > thời gian restart một pod
```

### 2.8. Giao thức rebalance mới: KIP-848 (Kafka 4.0)

Giao thức cũ (từ nay gọi là "classic") có một điểm yếu thiết kế: việc chia partition do *một consumer leader* phía client tính, và mọi rebalance đều cần cả group đồng bộ qua các vòng JoinGroup/SyncGroup. Một consumer chậm làm cả group chờ.

**KIP-848** ("The Next Generation of the Consumer Rebalance Protocol") chuyển việc phân công về **phía broker** (group coordinator tính), và rebalance trở thành **incremental hoàn toàn**: mỗi consumer chỉ nhận thông qua heartbeat những thay đổi liên quan tới chính nó, không có rào chắn đồng bộ toàn group. Giao thức này **GA từ Apache Kafka 4.0** (3/2025): broker bật sẵn, client phải chủ động chọn bằng `group.protocol=consumer`.

Những điều cần biết khi chuyển:

- Các cấu hình `session.timeout.ms`, `heartbeat.interval.ms`, `partition.assignment.strategy` phía client không còn dùng được; timeout và assignor do broker quản lý (ví dụ `group.consumer.session.timeout.ms`), client có thể chọn assignor phía server qua `group.remote.assignor`.
- Assignor tự viết phía client không được hỗ trợ.
- Một group classic có thể chuyển dần sang giao thức mới khi consumer dùng giao thức mới join vào; tài liệu Kafka mô tả đường nâng cấp online này.
- Cần client và framework đủ mới (Spring Kafka 3.3+ hỗ trợ giao thức mới; kiểm tra tài liệu phiên bản bạn dùng).

```yaml
spring:
  kafka:
    consumer:
      properties:
        group.protocol: consumer   # chọn giao thức KIP-848
        # KHÔNG đặt session.timeout.ms / heartbeat.interval.ms / partition.assignment.strategy
```

### 2.9. Trade-off và giới hạn

- `max.poll.records` nhỏ tăng số lần poll nhưng gần như không ảnh hưởng throughput vì consumer vẫn fetch theo lô lớn phía dưới.
- Static membership đổi "ít rebalance" lấy "phát hiện chết chậm hơn".
- Cooperative rebalance giảm thời gian dừng, nhưng code dùng `ConsumerRebalanceListener` phải hiểu rằng `onPartitionsRevoked` giờ chỉ nhận *một phần* partition.

### 2.10. Ai đang dùng

- Static membership (KIP-345), cooperative rebalancing (KIP-429) và giao thức mới (KIP-848) đều là các KIP chính thức của Apache Kafka, ra đời từ chính các sự cố rebalance khi chạy consumer trên hạ tầng container và rolling deploy; bạn đọc phần "Motivation" của từng KIP sẽ thấy đúng các kịch bản trong phần này.
- **Uber** viết uReplicator (Phần 9) một phần vì rebalance tốn kém của MirrorMaker thời đó, một minh chứng rằng rebalance là vấn đề vận hành thật ở quy mô lớn.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Consumer có hai cơ chế sống: heartbeat thread với `session.timeout.ms` bắt process chết, và `max.poll.interval.ms` bắt vòng xử lý bị kẹt. Rebalance storm thường do `max.poll.records × thời gian xử lý` vượt `max.poll.interval.ms`: consumer bị đá, commit thất bại, record bị xử lý lại và lại vượt hạn. Tôi giảm `max.poll.records` để có biên an toàn, đặt timeout cho mọi lời gọi ra ngoài, dùng `CooperativeStickyAssignor` để rebalance không dừng cả group, và static membership với `group.instance.id` lấy từ tên pod StatefulSet để rolling deploy không gây rebalance. Trên Kafka 4.0 có thể chuyển sang giao thức KIP-848 với `group.protocol=consumer`, khi đó việc phân công do broker làm."

---

## Phần 3: Hot partition và chọn partition key

### 3.1. Bài toán: một partition cháy, mười một partition ngồi chơi

Hệ thống đặt lệnh chứng khoán ghi event lệnh vào topic `orders` 12 partition, key là mã chứng khoán (symbol) để mọi lệnh của cùng một mã được xử lý đúng thứ tự. Nghe hợp lý. Rồi một ngày có tin lớn về một mã vốn hóa lớn, 40% toàn bộ lệnh của thị trường đổ vào đúng mã đó.

```
kafka-consumer-groups.sh --describe --group matching

PARTITION  LAG
0          12
1          8
...
5          184_220     <-- partition chứa mã "nóng"
...
11         15
```

Thêm consumer không giúp gì: partition 5 chỉ có thể do một consumer đọc. Đây là **hot partition** (partition nóng), hậu quả của **key skew** (phân bố key lệch).

### 3.2. Vì sao key quyết định partition

Producer Java mặc định với message có key: `partition = toPositive(murmur2(keyBytes)) % numPartitions`. Cùng key luôn vào cùng partition, đó là nền tảng của thứ tự theo key. Nhưng hàm băm chỉ phân đều *các key*, không phân đều *lượng message*. Nếu một key chiếm 40% message, partition chứa nó chiếm ít nhất 40% tải, bất kể bạn có bao nhiêu partition.

Ví dụ đời thường: siêu thị có 12 quầy, chia khách theo chữ cái đầu của tên. Nếu nửa thành phố tên "Nguyễn", quầy chữ N luôn kẹt.

### 3.3. Cách làm ngây thơ và vì sao hỏng

**Ngây thơ 1: bỏ key (key = null)** để message rải đều. Tải đều thật, nhưng mất hẳn thứ tự theo symbol: lệnh hủy có thể được xử lý trước lệnh đặt.

**Ngây thơ 2: dùng key có độ phân tán cao hơn như `orderId`.** Tải đều, nhưng các sự kiện của *cùng một đơn* vẫn đúng thứ tự, còn các đơn cùng symbol thì không. Có thể chấp nhận hoặc không, tùy nghiệp vụ, phải hỏi nghiệp vụ cần thứ tự ở mức nào.

**Ngây thơ 3: tăng partition từ 12 lên 48.** Key nóng vẫn băm vào một partition duy nhất. Không giải quyết được gì cho key đó, mà còn gây ra vấn đề ở mục 3.5.

### 3.4. Giải pháp

**Bước 0: xác định đúng "đơn vị thứ tự" của nghiệp vụ.** Câu hỏi then chốt không phải "key là gì" mà là "những sự kiện nào bắt buộc phải xử lý theo thứ tự với nhau". Với khớp lệnh, có thể là "các lệnh của cùng một symbol". Với thông báo thanh toán, chỉ cần "các sự kiện của cùng một giao dịch". Thứ tự càng hẹp, phân tán càng dễ.

**Giải pháp 1: salting key.** Thêm một "hậu tố muối" vào key để chia một key nóng thành N key con:

```java
public final class SaltedKeys {
    private static final int SALT_BUCKETS = 8;
    private static final Set<String> HOT_SYMBOLS = Set.of("HOT1", "HOT2"); // nạp từ config

    /** Key nóng được chia thành 8 key con theo accountId; key thường giữ nguyên. */
    public static String keyFor(String symbol, String accountId) {
        if (!HOT_SYMBOLS.contains(symbol)) {
            return symbol;
        }
        int bucket = Math.floorMod(accountId.hashCode(), SALT_BUCKETS);
        return symbol + "#" + bucket;   // "HOT1#0" ... "HOT1#7"
    }
}
```

Hiểu rõ cái giá: bạn **đánh đổi thứ tự toàn cục của symbol lấy thứ tự theo (symbol, bucket)**. Các lệnh của cùng một tài khoản trên mã nóng vẫn đúng thứ tự (vì cùng bucket), nhưng hai tài khoản khác nhau thì không. Nếu phía sau cần kết quả tổng hợp theo symbol, bạn cần một bước gộp (aggregate) đọc từ N bucket. Salting chỉ đúng khi nghiệp vụ chấp nhận thứ tự hẹp hơn.

**Giải pháp 2: tách topic cho key nóng.** Các mã đặc biệt lớn đi vào topic riêng có consumer riêng (thậm chí máy riêng), không làm nghẽn phần còn lại. Đây là kiểu "làn ưu tiên" ở siêu thị.

**Giải pháp 3: làm cho consumer của partition nóng nhanh hơn.** Nếu không thể chia key, hãy tối ưu xử lý cho một key: batch theo key, giữ state trong bộ nhớ thay vì đọc DB mỗi message.

**Giải pháp 4: custom partitioner** khi bạn biết trước phân bố (ví dụ dành riêng partition 0–3 cho bốn mã lớn nhất). Mạnh nhưng dễ sai và khó bảo trì, chỉ dùng khi đã đo đạc kỹ.

### 3.5. Tăng số partition phá thứ tự như thế nào

Đây là câu hỏi phỏng vấn kinh điển. Kafka cho phép tăng (không cho giảm) số partition của topic. Nhưng công thức `murmur2(key) % numPartitions` đổi mẫu số, nên phần lớn các key chuyển sang partition khác:

```
key "ACC-42": murmur2 = 1_000_003 (giả sử)

Trước: 1_000_003 % 12 = 7   → partition 7
Sau:   1_000_003 % 16 = 3   → partition 3

Thời điểm t0: tăng partition từ 12 lên 16
  partition 7 còn 2.000 message cũ của ACC-42 chưa được đọc (đang có lag)
  message MỚI của ACC-42 đi vào partition 3
  consumer của partition 3 rảnh → xử lý message mới TRƯỚC message cũ
  => thứ tự theo key bị vỡ
```

Cách xử lý khi buộc phải tăng:

1. **Drain trước**: tạm dừng producer (hoặc chấp nhận dừng ngắn), chờ consumer đọc hết lag, rồi mới tăng partition và cho producer chạy lại. Đơn giản và an toàn nhất nếu nghiệp vụ chịu được vài phút dừng.
2. **Topic mới**: tạo `orders-v2` với số partition mới, producer chuyển sang ghi v2, consumer đọc hết v1 rồi mới đọc v2 (cho từng key). Phức tạp hơn nhưng không vỡ thứ tự.
3. **Consumer chịu được đảo thứ tự**: mỗi event mang version hoặc sequence theo entity, consumer bỏ qua event cũ hơn version đã áp dụng. Đây là lớp phòng thủ tốt trong mọi trường hợp.

Lưu ý thêm: topic là **compacted** (Phần 8) thì tăng partition càng nguy hiểm, vì bản ghi mới nhất của một key có thể nằm ở partition khác với các bản cũ và compaction không gộp được.

### 3.6. Lên kế hoạch số partition ban đầu

Vì tăng sau rất đau, hãy ước lượng dư ngay từ đầu. Công thức gợi ý trong bài của Jun Rao (Confluent) "How to choose the number of topics/partitions in a Kafka cluster?":

```
Số partition ≥ max( T / P , T / C )

T = throughput mục tiêu (MB/s) — tính cho tải đỉnh vài năm tới, không phải tải hôm nay
P = throughput một partition đạt được phía producer (đo thực tế)
C = throughput một consumer thread xử lý được trên một partition (đo thực tế)
```

Ví dụ: đỉnh dự kiến 60 MB/s, producer đạt 10 MB/s mỗi partition, nhưng consumer (có ghi DB) chỉ 2 MB/s mỗi thread. Thì số partition ≥ max(6, 30) = 30. Thường làm tròn lên một số chia hết cho nhiều số (ví dụ 36 hoặc 48) để dễ chia đều cho số consumer khác nhau.

Đừng quá tay: mỗi partition tốn file handle, bộ nhớ trên broker, thời gian bầu leader khi broker hỏng, và với client thì tốn buffer. Hàng nghìn partition cho một topic vài MB/s là lãng phí.

### 3.7. Ai đang dùng

- **Cloudflare** kể trong bài viết 2022 rằng thư viện client nội bộ của họ từng che giấu cấu hình Kafka kỹ tới mức một thay đổi cấu hình nhỏ gây **partition skew**, và họ phải sửa thư viện để giảm rủi ro này; họ cũng có dashboard riêng cho độ lệch partition.
- Kỹ thuật salting key là kỹ thuật chung của hệ phân tán (dùng cả trong Spark, HBase, Cassandra để xử lý key nóng), không gắn với riêng một công ty.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Partition được chọn bằng hash của key modulo số partition, nên hàm băm chia đều key chứ không chia đều tải; một key chiếm 40% message sẽ làm một partition nóng mà thêm consumer hay thêm partition đều không giúp. Tôi bắt đầu bằng câu hỏi nghiệp vụ cần thứ tự ở mức nào, rồi chọn key hẹp nhất có thể, salting key nóng nếu chấp nhận thứ tự hẹp hơn, hoặc tách topic cho key nóng. Tăng số partition làm đổi mapping key→partition nên phá thứ tự trong lúc còn lag; tôi drain trước hoặc chuyển sang topic mới, và cho consumer kiểm tra version. Số partition ban đầu tôi tính theo max(T/P, T/C) với tải đỉnh dự kiến."

---

## Phần 4: Poison pill và retry làm mất thứ tự

### 4.1. Bài toán: một message hỏng làm tắc cả luồng

Topic `account-events` (key = `accountId`) chứa các sự kiện số dư của tài khoản: `Deposited`, `Withdrawn`, `Frozen`. Service `ledger` đọc và cập nhật sổ cái. Thứ tự theo tài khoản là bắt buộc: không thể áp dụng `Withdrawn` trước `Deposited`.

Một ngày, một producer phiên bản lỗi gửi một event có trường `amount` là `"1,000.50"` (chuỗi có dấu phẩy) thay vì số. Consumer ném exception khi parse. Đây là **poison pill** (viên thuốc độc): một message mà xử lý bao nhiêu lần cũng thất bại.

Cần phân biệt hai loại lỗi ngay từ đầu:

- Lỗi **vĩnh viễn** (dữ liệu sai, vi phạm ràng buộc nghiệp vụ, bug): retry vô ích.
- Lỗi **tạm thời** (DB đang failover, API phía sau trả 503): retry sau một lúc sẽ thành công.

Bài [09.2](../09-microservices/02-messaging-distributed-transaction.md) đã giới thiệu `DefaultErrorHandler` và `@RetryableTopic`. Phần này đào sâu vào điều mà tài liệu cơ bản thường lướt qua: **mỗi chiến lược retry có một cái giá về thứ tự**.

### 4.2. Blocking retry: đúng thứ tự nhưng chặn cả partition

Với `DefaultErrorHandler`, khi listener ném exception, container seek lại về record lỗi và thử lại theo backoff. Trong thời gian đó *không record nào phía sau trong partition được xử lý*.

```
Partition 4 (các key khác nhau xen kẽ):
  [A:Deposited] [B:Deposited] [C:poison] [D:Deposited] [A:Withdrawn] ...
                                 ^
                    retry 1s, 2s, 4s, 8s ...
  D và A:Withdrawn phải chờ, dù chúng không liên quan gì tới C
```

Đây là **head-of-line blocking** (tắc đầu hàng). Nếu retry vô hạn với lỗi vĩnh viễn, partition bị chặn mãi mãi và lag tăng không giới hạn. Chi tiết về hiện tượng này và các mô hình consumer tránh nó nằm ở [15.4](04-work-queue-va-head-of-line-blocking.md).

Cấu hình đúng cho blocking retry phải có **giới hạn số lần** và **phân loại exception**:

```java
@Bean
DefaultErrorHandler errorHandler(KafkaTemplate<Object, Object> template) {
    // Hết retry thì gửi sang <topic>.DLT, cùng số partition với record gốc
    var recoverer = new DeadLetterPublishingRecoverer(template);

    // Retry tối đa 4 lần: 1s, 2s, 4s, 8s → chặn partition tối đa khoảng 15 giây
    var backOff = new ExponentialBackOffWithMaxRetries(4);
    backOff.setInitialInterval(1_000);
    backOff.setMultiplier(2.0);
    backOff.setMaxInterval(8_000);

    var handler = new DefaultErrorHandler(recoverer, backOff);

    // Lỗi vĩnh viễn: không retry, đi thẳng DLT
    handler.addNotRetryableExceptions(
            DeserializationException.class,
            MessageConversionException.class,
            InvalidLedgerEventException.class);   // exception nghiệp vụ của bạn
    return handler;
}
```

Spring Boot tự gắn bean `CommonErrorHandler` này vào listener container factory mặc định. Tổng thời gian backoff nên nhỏ hơn nhiều so với `max.poll.interval.ms`; đừng dùng blocking retry để chờ một hệ thống phía sau hồi phục trong hàng chục phút.

### 4.3. Non-blocking retry topics: không chặn, nhưng đảo thứ tự theo key

`@RetryableTopic` (hay thiết kế retry topic nói chung) chuyển record lỗi sang một topic retry, commit offset, rồi xử lý tiếp record kế. Partition chính không bị chặn. Nhưng hãy xem chuyện gì xảy ra với *cùng một key*:

```
t=0   account-events: [A:Deposited +100]  → lỗi tạm thời (DB failover) → sang account-events-retry-0 (delay 5s)
t=1   account-events: [A:Withdrawn -80]   → DB đã ổn lại → xử lý
      Số dư A lúc này = 0, lệnh rút 80 bị từ chối SAI (đáng lẽ số dư đã là 100)
t=5   retry-0: [A:Deposited +100] → thành công, số dư = 100
      Nhưng lệnh rút đã bị từ chối ở t=1
```

Retry topic biến "xử lý theo thứ tự" thành "xử lý theo thứ tự, trừ những message từng lỗi". Với nhiều luồng (gửi email, ghi log, cập nhật analytics), điều này chấp nhận được. Với sổ cái, trạng thái đơn hàng, khớp lệnh, thì không.

Bài viết của Uber năm 2018 "Building Reliable Reprocessing and Dead Letter Queues with Apache Kafka" (đội Insurance Engineering) là nguồn phổ biến nhất về thiết kế retry topic: mỗi cấp retry là một topic riêng với nhóm consumer riêng, độ trễ tăng dần qua các cấp, cuối cùng là DLQ; message trong DLQ có thể được liệt kê, xóa, hoặc "merge" trở lại topic retry đầu tiên để tách khỏi traffic thật; lỗi do bug (ví dụ NullPointerException) nên đi thẳng DLQ thay vì retry. Bài viết cũng nói rõ tiền đề: vì Kafka chỉ đảm bảo thứ tự trong partition, ứng dụng phải chấp nhận xử lý sự kiện không đúng thứ tự chúng xảy ra, và consumer phải idempotent. Nói cách khác, **thiết kế retry topic của Uber chủ động chấp nhận đánh đổi thứ tự**. Bạn cần biết điều này để không trích dẫn sai trong phỏng vấn.

### 4.4. Giữ thứ tự khi retry: "park" các message cùng key phía sau message lỗi

Nếu nghiệp vụ cần cả hai, không chặn các key khác *và* không đảo thứ tự trong một key, giải pháp là: **khi một key đang có message trong đường retry, mọi message mới của key đó cũng phải đi vào đường retry, xếp hàng phía sau.** Các key khác vẫn chạy bình thường.

Confluent mô tả pattern này trong bài "Error Handling Patterns for Apache Kafka Applications" với tên "Maintain order of redirected events":

```
                     ┌─────────────────────────────────────────────┐
account-events ────► │ Main consumer                               │
                     │  parkedKeys (in-memory, theo key)           │
                     │  - key đang bị park?   → gửi sang retry     │
                     │  - lỗi tạm thời        → park key, gửi retry│
                     │  - ngược lại           → xử lý bình thường  │
                     └──────┬───────────────────────┬──────────────┘
                            │ record + header id    │ (key, id)
                            ▼                       ▼
                  account-events-retry      account-events-redirect (compacted)
                            │                       ▲
                            ▼                       │ tombstone khi retry thành công
                     ┌───────────────┐              │
                     │ Retry app     │──────────────┘
                     │ xử lý TUẦN TỰ │
                     └───────────────┘
```

Từng bước:

1. Main consumer gặp lỗi tạm thời với record của key A. Nó gán cho record một id, gửi record (kèm id trong header) sang topic retry, và ghi `(A, id)` vào topic redirect. Nó thêm id vào `parkedKeys[A]`.
2. Record mới của A tới. Main consumer thấy `parkedKeys[A]` không rỗng, nên không xử lý mà cũng gửi sang retry phía sau, và ghi thêm vào redirect.
3. Record của B, C vẫn được xử lý ngay.
4. Retry app đọc topic retry theo đúng thứ tự (cùng key thì cùng partition) và xử lý tuần tự. Mỗi record thành công, nó gửi một **tombstone** (message có value null) cho id đó lên topic redirect.
5. Main consumer theo dõi topic redirect, gỡ id khỏi `parkedKeys[A]`. Khi danh sách rỗng, A được đi đường thường trở lại.
6. Nếu main consumer khởi động lại, nó dựng lại `parkedKeys` bằng cách đọc topic redirect từ đầu (compacted, nên về lâu dài chỉ còn các id chưa có tombstone).

Phác thảo phía main consumer:

```java
@Component
@RequiredArgsConstructor
public class OrderedLedgerConsumer {

    private final LedgerService ledger;
    private final KafkaTemplate<String, Object> kafka;
    // key -> các id đang nằm trong đường retry (dựng lại từ topic redirect khi khởi động)
    private final Map<String, Set<String>> parkedKeys = new ConcurrentHashMap<>();

    @KafkaListener(topics = "account-events", groupId = "ledger")
    public void onEvent(ConsumerRecord<String, AccountEvent> rec) {
        String key = rec.key();

        if (!parkedKeys.getOrDefault(key, Set.of()).isEmpty()) {
            park(rec);                      // xếp hàng sau message lỗi trước đó của cùng key
            return;
        }
        try {
            ledger.apply(rec.value());
        } catch (TransientException e) {   // lỗi tạm thời: park để retry sau, không chặn key khác
            park(rec);
        }
        // Lỗi vĩnh viễn ném ra ngoài → DefaultErrorHandler đưa thẳng DLT
    }

    private void park(ConsumerRecord<String, AccountEvent> rec) {
        String id = UUID.randomUUID().toString();
        parkedKeys.computeIfAbsent(rec.key(), k -> ConcurrentHashMap.newKeySet()).add(id);

        var retry = new ProducerRecord<String, Object>("account-events-retry", rec.key(), rec.value());
        retry.headers().add("x-park-id", id.getBytes(StandardCharsets.UTF_8));
        // Hai lệnh send này nên nằm trong một Kafka transaction (Phần 5) để không lệch nhau
        kafka.send(retry);
        kafka.send("account-events-redirect", rec.key() + ":" + id, rec.key());
    }

    // Mọi instance đọc toàn bộ topic redirect (group riêng theo instance).
    // Tombstone (value null) => gỡ id khỏi parkedKeys
    @KafkaListener(topics = "account-events-redirect", groupId = "ledger-redirect-${HOSTNAME}")
    public void onRedirect(ConsumerRecord<String, String> rec) {
        String[] parts = rec.key().split(":", 2);
        if (rec.value() == null) {
            parkedKeys.computeIfPresent(parts[0], (k, ids) -> {
                ids.remove(parts[1]);
                return ids.isEmpty() ? null : ids;   // trả null => xóa entry khỏi map
            });
        } else {
            parkedKeys.computeIfAbsent(parts[0], k -> ConcurrentHashMap.newKeySet()).add(parts[1]);
        }
    }
}
```

Những chi tiết khiến pattern này khó hơn vẻ ngoài:

- `parkedKeys` là state trong bộ nhớ, phải **nhất quán với việc phân công partition**: khi rebalance, instance mới nhận partition phải biết các key đang park. Vì vậy topic redirect được đọc đầy đủ bởi mọi instance (như trên), hoặc dùng Kafka Streams state store gắn theo partition.
- Instance mới khởi động phải đọc hết topic redirect *trước* khi bắt đầu xử lý topic chính (kỹ thuật "đọc tới end offset rồi mới sẵn sàng" ở Phần 8), nếu không nó có thể xử lý một message của key đang bị park.
- Retry app phải xử lý tuần tự theo key và có chính sách khi retry hết hạn: đưa *cả chuỗi* các message của key đó vào DLQ, không thể chỉ đưa một cái rồi cho các cái sau chạy tiếp.

Phương án đơn giản hơn, đáng cân nhắc trước khi tự xây: **Confluent Parallel Consumer** với chế độ ordering theo `KEY`. Nó xử lý song song theo key trong một partition, nên khi một key bị retry chỉ key đó chờ, các key khác vẫn chạy, thứ tự trong key được giữ. Xem [15.4](04-work-queue-va-head-of-line-blocking.md).

### 4.5. DLQ không phải thùng rác: công cụ replay

Một DLQ không có quy trình xử lý chỉ là nơi dữ liệu nghiệp vụ chết dần. Cần ba thứ:

1. **Cảnh báo**: DLQ có message mới là phải có người biết (đếm số message vào DLT mỗi phút, cảnh báo khi > 0).
2. **Ngữ cảnh**: `DeadLetterPublishingRecoverer` của Spring Kafka tự thêm các header như `kafka_dlt-original-topic`, `kafka_dlt-original-partition`, `kafka_dlt-original-offset`, `kafka_dlt-exception-fqcn`, `kafka_dlt-exception-message`. Nhờ đó biết message đến từ đâu và vì sao hỏng.
3. **Replay có kiểm soát**: sau khi sửa bug, gửi lại các message (có thể lọc theo loại lỗi, theo khoảng offset) về topic gốc hoặc topic retry.

```java
@Service
@RequiredArgsConstructor
public class DltReplayer {

    private final ConsumerFactory<String, byte[]> consumerFactory;
    private final KafkaTemplate<String, byte[]> template;

    /** Replay các record trong [fromOffset, toOffset) của một partition DLT về topic gốc. */
    public int replay(String dltTopic, int partition, long fromOffset, long toOffset,
                      Predicate<ConsumerRecord<String, byte[]>> filter) {
        var tp = new TopicPartition(dltTopic, partition);
        int count = 0;
        try (Consumer<String, byte[]> consumer = consumerFactory.createConsumer("dlt-replayer", null)) {
            consumer.assign(List.of(tp));       // assign tay: không tham gia group, không commit
            consumer.seek(tp, fromOffset);
            while (consumer.position(tp) < toOffset) {
                var records = consumer.poll(Duration.ofSeconds(1));
                if (records.isEmpty()) break;   // hết dữ liệu
                for (var rec : records) {
                    if (rec.offset() >= toOffset) break;
                    if (!filter.test(rec)) continue;
                    String originalTopic = new String(
                            rec.headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_TOPIC).value(),
                            StandardCharsets.UTF_8);
                    var out = new ProducerRecord<>(originalTopic, rec.key(), rec.value());
                    out.headers().add("x-replayed-from",
                            (dltTopic + "@" + rec.offset()).getBytes(StandardCharsets.UTF_8));
                    template.send(out).join();  // chờ ack từng record để biết chắc đã gửi
                    count++;
                }
            }
        }
        return count;
    }
}
```

Lưu ý: replay về topic gốc nghĩa là message cũ chen vào giữa các message mới của cùng key. Consumer vẫn cần kiểm tra version hoặc idempotency để không áp dụng một sự kiện đã lỗi thời.

### 4.6. Tóm tắt các chiến lược

| Chiến lược | Chặn key khác? | Giữ thứ tự cùng key? | Độ phức tạp |
|---|---|---|---|
| Blocking retry (`DefaultErrorHandler`) | Có, cả partition | Có | Thấp |
| Retry topic (`@RetryableTopic`, thiết kế của Uber) | Không | Không | Trung bình |
| Park theo key + retry tuần tự (pattern của Confluent) | Không | Có | Cao |
| Parallel Consumer (KEY ordering) | Không | Có | Trung bình (thêm thư viện) |

### 4.7. Ai đang dùng

- **Uber**: thiết kế retry topic nhiều cấp + DLQ (2018), sau đó là **Consumer Proxy**, một proxy đọc Kafka rồi đẩy message tới service qua gRPC, hỗ trợ xử lý song song vượt số partition, commit không theo thứ tự và DLQ tích hợp (bài "Enabling Seamless Kafka Async Queuing with Consumer Proxy").
- **Confluent** công bố pattern giữ thứ tự cho sự kiện bị chuyển hướng như trên, và duy trì Parallel Consumer.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Blocking retry giữ thứ tự nhưng chặn cả partition, nên tôi luôn giới hạn số lần, đưa lỗi vĩnh viễn thẳng vào DLT và giữ tổng backoff ngắn. Retry topic không chặn nhưng làm message lỗi bị vượt mặt bởi message sau của cùng key; thiết kế của Uber chủ động chấp nhận điều này. Khi cần cả hai, tôi park theo key: key nào đang có message trong đường retry thì mọi message mới của key đó cũng đi vào retry phía sau, retry xử lý tuần tự và báo hoàn tất bằng tombstone; hoặc dùng Parallel Consumer với key ordering. DLQ phải có cảnh báo, header ngữ cảnh và công cụ replay, và consumer phải idempotent để replay an toàn."

---

## Phần 5: Exactly-once read-process-write

### 5.1. Bài toán: pipeline làm giàu dữ liệu bị nhân đôi

Service `trade-enricher` đọc `raw-trades`, tra thông tin khách hàng, ghi kết quả ra `enriched-trades`. Hạ nguồn tính phí giao dịch dựa trên `enriched-trades`. Code at-least-once thông thường:

```java
@KafkaListener(topics = "raw-trades")
public void enrich(RawTrade trade) {
    kafkaTemplate.send("enriched-trades", trade.id(), enricher.enrich(trade));
    // container commit offset SAU khi method return
}
```

Kịch bản lỗi: gửi xong 300 record ra `enriched-trades`, pod bị OOM kill trước khi commit offset. Pod mới đọc lại 300 record đó và gửi lại. Hạ nguồn thấy 300 trade xuất hiện hai lần và tính phí hai lần.

Vấn đề cốt lõi: có **hai hành động ghi** (ghi output và ghi offset), và chúng không nguyên tử với nhau.

### 5.2. Ý tưởng: offset cũng chỉ là một message

Kafka lưu committed offset của consumer group trong một topic nội bộ, `__consumer_offsets`. Tức là "commit offset" thực chất là "ghi một message vào một topic". Vậy nếu Kafka có transaction trải trên nhiều topic, ta có thể cho **ghi output và ghi offset vào cùng một transaction**: hoặc cả hai cùng hiện ra, hoặc không cái nào.

Đó là cơ chế exactly-once của Kafka (KIP-98, Kafka 0.11; cải tiến ở KIP-447, Kafka 2.5). Các mảnh ghép:

**`transactional.id`**: một tên cố định mà bạn đặt cho producer. Nó cho Kafka biết "producer này là hóa thân mới của producer kia", để Kafka hoàn tất hoặc hủy transaction dang dở của hóa thân cũ.

**Transaction coordinator**: một broker phụ trách các transaction của một `transactional.id`, ghi trạng thái vào topic nội bộ `__transaction_state`.

**Producer epoch và zombie fencing**: khi producer gọi `initTransactions()`, coordinator tăng **epoch** (số thế hệ) gắn với `transactional.id`. Nếu một producer cũ cùng `transactional.id` (một "zombie": process tưởng đã chết nhưng thật ra chỉ bị GC pause hay mất mạng tạm thời) tỉnh lại và cố ghi, broker thấy epoch của nó cũ hơn và từ chối bằng `ProducerFencedException`. Giống như đổi khóa cửa: chìa của người thuê cũ không còn mở được.

Với EOS phiên bản 2 (KIP-447), có thêm một lớp fencing thông qua consumer group: `sendOffsetsToTransaction` gửi kèm `ConsumerGroupMetadata` (bao gồm generation của group). Nếu một consumer đã bị đá khỏi group sau rebalance mà vẫn cố commit offset trong transaction, generation của nó đã cũ nên commit bị từ chối và transaction của nó không thể hoàn tất. Nhờ vậy mỗi instance không cần một `transactional.id` riêng cho từng partition đầu vào như thiết kế cũ, giúp mô hình mở rộng tốt hơn.

**`sendOffsetsToTransaction`**: API để đưa offset của consumer vào transaction của producer.

**Control marker, `read_committed` và LSO**: khi commit hoặc abort, coordinator ghi một **marker** đặc biệt vào mọi partition tham gia. Consumer đặt `isolation.level=read_committed` sẽ chỉ trả về message của transaction đã commit, bỏ qua message của transaction đã abort. Để làm được điều đó, nó chỉ đọc tới **LSO (Last Stable Offset)**: offset của message đầu tiên thuộc transaction còn đang mở sớm nhất. Mọi thứ từ LSO trở đi bị giữ lại cho tới khi transaction đó kết thúc.

```
Partition enriched-trades-2:

offset: 100  101  102  103  104  105
        c    c    T1   T1   c    T1      (c = đã commit / không transaction; T1 đang mở)
                  ^
                 LSO = 102
read_uncommitted: đọc tới 105
read_committed:   chỉ đọc tới 101, chờ T1 commit hoặc abort
                  (offset 104 dù đã commit cũng phải chờ, vì nằm sau LSO)
```

### 5.3. Luồng read-process-write với client thuần

Viết bằng client thuần để thấy rõ từng bước (Spring sẽ làm thay bạn ở mục sau):

```java
producer.initTransactions();   // đăng ký transactional.id, tăng epoch, fence zombie

while (running) {
    ConsumerRecords<String, RawTrade> records = consumer.poll(Duration.ofMillis(200));
    if (records.isEmpty()) continue;

    producer.beginTransaction();
    try {
        Map<TopicPartition, OffsetAndMetadata> offsets = new HashMap<>();
        for (var rec : records) {
            producer.send(new ProducerRecord<>("enriched-trades", rec.key(), enrich(rec.value())));
            offsets.put(new TopicPartition(rec.topic(), rec.partition()),
                        new OffsetAndMetadata(rec.offset() + 1));   // offset TIẾP THEO cần đọc
        }
        // Offset đi vào CÙNG transaction với output
        producer.sendOffsetsToTransaction(offsets, consumer.groupMetadata());
        producer.commitTransaction();   // output + offset hiện ra cùng lúc
    } catch (ProducerFencedException e) {
        producer.close();               // mình là zombie: dừng hẳn, không retry
        throw e;
    } catch (KafkaException e) {
        producer.abortTransaction();    // output bị đánh dấu abort, offset không tiến
        rewindToLastCommitted(consumer); // seek về committed offset để xử lý lại lô này
    }
}
```

Consumer ở đây phải đặt `enable.auto.commit=false`, và hạ nguồn phải đọc với `read_committed`, nếu không nó vẫn thấy message của transaction bị abort.

### 5.4. Spring Kafka: cấu hình tương ứng

```yaml
spring:
  kafka:
    producer:
      transaction-id-prefix: enricher-tx-   # bật transaction; Boot tạo KafkaTransactionManager
      acks: all
    consumer:
      group-id: trade-enricher
      enable-auto-commit: false
      isolation-level: read_committed       # đọc input cũng chỉ lấy dữ liệu đã commit
```

```java
@KafkaListener(topics = "raw-trades")
public void enrich(ConsumerRecord<String, RawTrade> rec) {
    // Container đã beginTransaction() trước khi gọi method này.
    // send() dùng producer transactional của chính transaction đó.
    kafkaTemplate.send("enriched-trades", rec.key(), enricher.enrich(rec.value()));
    // Method return: container gọi sendOffsetsToTransaction(...) rồi commitTransaction().
    // Method ném exception: abortTransaction(), error handler quyết định retry hay DLT.
}
```

Khi `transaction-id-prefix` được đặt, Spring Boot tạo `KafkaTransactionManager` và gắn vào listener container, nên container tự mở transaction cho mỗi lần giao record (hoặc lô) và gửi offset vào đó. Spring Kafka 3.x chỉ còn chế độ EOS V2 (tương ứng KIP-447). Hai lưu ý thực tế:

- Khi producer factory là transactional, gọi `kafkaTemplate.send()` *ngoài* transaction (ví dụ từ một REST controller) sẽ ném lỗi, trừ khi bạn dùng `executeInTransaction(...)` hoặc cho template phép gửi non-transactional.
- Tiền tố `transaction-id-prefix` phải khác nhau giữa các ứng dụng khác nhau.

Với **Kafka Streams**, toàn bộ chuyện này gói trong một dòng `processing.guarantee=exactly_once_v2`.

### 5.5. Giới hạn: exactly-once chỉ trong biên giới Kafka

Đây là điểm interviewer muốn nghe nhất. Transaction của Kafka chỉ bao được **những gì ghi vào Kafka**. Nếu listener làm thêm:

```java
@KafkaListener(topics = "raw-trades")
public void enrich(ConsumerRecord<String, RawTrade> rec) {
    feeRepository.save(...);             // DB: KHÔNG thuộc Kafka transaction
    httpClient.post("/notify", ...);     // HTTP: KHÔNG thuộc Kafka transaction
    kafkaTemplate.send("enriched-trades", ...);
}
```

thì khi transaction Kafka abort và record được xử lý lại, DB đã ghi và HTTP đã gửi ở lần đầu. Đối với side effect bên ngoài, bạn quay về at-least-once + idempotency (bảng `processed_message`, upsert theo business key), hoặc lưu offset trong chính DB cùng transaction với dữ liệu, như đã trình bày ở 09.2. Spring cho phép đồng bộ transaction DB và Kafka (commit cái này rồi commit cái kia), nhưng đó là "best effort 1PC", không nguyên tử: vẫn có khe hở giữa hai lần commit.

Các giới hạn vận hành khác:

- **Transaction dài làm tăng lag của consumer `read_committed`**: LSO bị giữ lại tới khi transaction đóng. Một producer bỏ dở transaction có thể làm mọi consumer `read_committed` của partition đó "đứng hình" tới khi transaction bị timeout (`transaction.timeout.ms`, mặc định 60 giây).
- **Chi phí**: mỗi transaction thêm vài round-trip tới coordinator và ghi marker vào mọi partition tham gia. Lô càng nhỏ, overhead tương đối càng lớn.
- **Không chống được trùng từ phía nghiệp vụ gốc**: nếu service đặt lệnh gửi cùng một lệnh hai lần như hai message khác nhau, EOS coi đó là hai message hợp lệ.

### 5.6. Ai đang dùng

- **Kafka Streams** (và các sản phẩm dựng trên nó như ksqlDB) dùng chính cơ chế này cho `exactly_once_v2`.
- **Apache Flink** với Kafka sink dùng transaction của Kafka (kết hợp checkpoint của Flink, theo kiểu two-phase commit) để đạt exactly-once khi đích là Kafka.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Read-process-write exactly-once dựa trên việc commit offset thực chất là ghi vào `__consumer_offsets`, nên có thể đưa offset vào cùng transaction với output bằng `sendOffsetsToTransaction`. `transactional.id` cùng producer epoch fence các producer zombie, và với EOS v2 thì generation của consumer group fence thêm consumer đã bị đá khỏi group. Phía đọc phải dùng `read_committed` và chỉ thấy dữ liệu tới LSO. Trong Spring chỉ cần `transaction-id-prefix` là container tự quản transaction. Giới hạn là nó chỉ áp dụng trong Kafka: ghi DB hay gọi HTTP vẫn cần idempotency, và transaction dài sẽ giữ LSO làm consumer `read_committed` bị lag."

---

## Phần 6: Request-reply qua Kafka

### 6.1. Bài toán: API đồng bộ nhưng xử lý ở service khác qua Kafka

Một hệ thống đặt lệnh có API `POST /orders` phải trả về kết quả kiểm tra rủi ro (đủ tiền, đủ hạn mức) cho người dùng. Phần kiểm tra rủi ro nằm ở `risk-service`, và kiến trúc quy định giao tiếp giữa hai service đi qua Kafka. Vậy là `order-api` gửi `RiskCheckRequest` vào topic `risk-requests`, rồi phải **chờ** `RiskCheckResult` từ topic reply để trả cho client HTTP.

Đây là **request-reply qua Kafka**: dùng một hệ thống bất đồng bộ để giả lập một lời gọi đồng bộ.

### 6.2. Cách làm ngây thơ và vì sao hỏng

Code thường gặp ở lần viết đầu:

```java
// ĐỪNG LÀM THẾ NÀY
@Service
public class RiskClient {
    private final Map<String, RiskCheckResult> responses = new HashMap<>();   // (1)

    public RiskCheckResult check(RiskCheckRequest req) throws Exception {
        String correlationId = UUID.randomUUID().toString();
        kafkaTemplate.send("risk-requests", correlationId, req);

        for (int i = 0; i < 50; i++) {                // (2) chờ tối đa 5 giây
            RiskCheckResult r = responses.get(correlationId);
            if (r != null) return r;                  // (3) quên remove khi thành công
            Thread.sleep(100);
        }
        throw new TimeoutException("risk check timeout");   // (4) không remove khi timeout
    }

    @KafkaListener(topics = "risk-replies", groupId = "order-api")   // (5)
    public void onReply(ConsumerRecord<String, RiskCheckResult> rec) {
        responses.put(rec.key(), rec.value());
    }
}
```

Năm lỗi, mỗi lỗi đủ gây sự cố:

1. **`HashMap` không thread-safe**: thread listener ghi, các thread HTTP đọc đồng thời. Có thể đọc không thấy giá trị vừa ghi, thậm chí hỏng cấu trúc map.
2. **Busy-wait bằng `sleep`**: mỗi request giữ một thread Tomcat ngủ tới 5 giây. 200 request đồng thời là hết thread pool mặc định, API đứng hình dù CPU gần như rảnh. Thêm vào đó độ trễ bị làm tròn lên bội số 100 ms.
3. **Không xóa entry khi thành công**: map phình mãi.
4. **Không xóa entry khi timeout**: reply tới muộn (sau 5 giây) vẫn được `put` vào map và không bao giờ được lấy ra. Đây là **rò bộ nhớ** chậm nhưng chắc chắn: vài tuần sau service OOM, và thường là đúng lúc tải cao, vì đó là lúc reply hay đến muộn.
5. **Nhiều instance dùng chung `groupId` trên topic reply**: `order-api` có 4 instance trong cùng group, nên reply cho request do instance 1 gửi có thể rơi vào partition mà instance 3 đang đọc. Instance 3 không có ai chờ correlation id đó, còn instance 1 thì timeout. Với 4 instance, khoảng 3/4 số request sẽ timeout.

### 6.3. Giải pháp và cơ chế

**Correlation id**: mỗi request mang một id duy nhất (thường trong header), phía xử lý copy id đó vào reply. Bên gửi dùng id để ghép reply với request đang chờ.

**Định tuyến reply về đúng instance**, các cách phổ biến:

- **Reply topic theo instance**: mỗi instance có topic riêng (`risk-replies.order-api-0`), request mang header "reply-to" chỉ tên topic đó. Logic đơn giản, nhưng sinh nhiều topic và phải dọn khi scale down.
- **Topic reply dùng chung, mỗi instance một consumer group riêng**: mỗi instance đọc *tất cả* reply và bỏ qua những id nó không chờ. Dễ vận hành nhưng mỗi instance tốn công đọc reply của người khác.
- **Topic reply dùng chung, mỗi instance được cấp một partition riêng**: request mang header chỉ partition reply. Hiệu quả nhưng phải quản lý việc cấp partition.

**Chờ không chặn thread**: dùng `CompletableFuture` thay vì vòng `sleep`. Nếu controller Spring MVC trả về `CompletableFuture` (hoặc dùng WebFlux), thread HTTP được trả về pool trong lúc chờ.

**Dọn dẹp ở mọi đường ra**: thành công, lỗi gửi, hay timeout, entry đều phải bị xóa.

```java
@Service
@RequiredArgsConstructor
public class RiskClient {

    private final KafkaTemplate<String, RiskCheckRequest> kafka;
    private final ConcurrentHashMap<String, CompletableFuture<RiskCheckResult>> pending =
            new ConcurrentHashMap<>();

    @Value("${app.instance-id}")          // ví dụ lấy từ HOSTNAME của StatefulSet
    private String instanceId;

    public CompletableFuture<RiskCheckResult> check(RiskCheckRequest req) {
        String correlationId = UUID.randomUUID().toString();
        CompletableFuture<RiskCheckResult> future = new CompletableFuture<>();
        pending.put(correlationId, future);

        // Dọn map ở MỌI kết cục: có reply, lỗi gửi, hay timeout
        CompletableFuture<RiskCheckResult> result = future
                .orTimeout(3, TimeUnit.SECONDS)
                .whenComplete((r, ex) -> pending.remove(correlationId));

        var record = new ProducerRecord<String, RiskCheckRequest>("risk-requests", req.accountId(), req);
        record.headers().add(KafkaHeaders.CORRELATION_ID, correlationId.getBytes(StandardCharsets.UTF_8));
        record.headers().add(KafkaHeaders.REPLY_TOPIC,
                ("risk-replies." + instanceId).getBytes(StandardCharsets.UTF_8));

        kafka.send(record).whenComplete((ok, ex) -> {
            if (ex != null) future.completeExceptionally(ex);   // gửi thất bại: báo lỗi ngay
        });
        return result;
    }

    // Mỗi instance đọc topic reply của riêng nó
    @KafkaListener(topics = "risk-replies.${app.instance-id}", groupId = "order-api-${app.instance-id}")
    public void onReply(ConsumerRecord<String, RiskCheckResult> rec) {
        Header h = rec.headers().lastHeader(KafkaHeaders.CORRELATION_ID);
        if (h == null) return;
        CompletableFuture<RiskCheckResult> f = pending.get(new String(h.value(), StandardCharsets.UTF_8));
        if (f != null) {
            f.complete(rec.value());   // whenComplete phía trên sẽ remove entry
        }
        // f == null: reply tới muộn sau timeout → bỏ qua, tăng metric "late reply"
    }
}

@RestController
@RequiredArgsConstructor
class OrderController {
    private final RiskClient riskClient;

    @PostMapping("/orders")
    CompletableFuture<ResponseEntity<?>> place(@RequestBody PlaceOrder cmd) {
        // Spring MVC xử lý CompletableFuture bất đồng bộ: thread Tomcat không bị giữ khi chờ
        return riskClient.check(RiskCheckRequest.from(cmd))
                .<ResponseEntity<?>>thenApply(ResponseEntity::ok)
                .exceptionally(ex -> ResponseEntity.status(504).body("Risk check timeout"));
    }
}
```

Ví dụ trên dùng tên topic `risk-replies.<instance>` nên mỗi topic này cần được tạo trước (hoặc bật auto-create); trong thực tế nhiều đội chọn phương án topic chung + partition riêng để số topic không tăng theo số pod.

### 6.4. `ReplyingKafkaTemplate`: Spring làm sẵn những việc trên

Spring Kafka có `ReplyingKafkaTemplate` đóng gói đúng cơ chế correlation id + map các future đang chờ + timeout + dọn dẹp:

```java
@Configuration
class ReplyingConfig {

    @Bean
    ConcurrentMessageListenerContainer<String, RiskCheckResult> riskReplyContainer(
            ConcurrentKafkaListenerContainerFactory<String, RiskCheckResult> factory,
            @Value("${app.instance-id}") String instanceId) {
        var container = factory.createContainer("risk-replies." + instanceId);
        container.getContainerProperties().setGroupId("order-api-" + instanceId);
        container.setAutoStartup(false);   // template sẽ tự start container
        return container;
    }

    @Bean
    ReplyingKafkaTemplate<String, RiskCheckRequest, RiskCheckResult> replyingTemplate(
            ProducerFactory<String, RiskCheckRequest> pf,
            ConcurrentMessageListenerContainer<String, RiskCheckResult> riskReplyContainer) {
        var template = new ReplyingKafkaTemplate<>(pf, riskReplyContainer);
        template.setDefaultReplyTimeout(Duration.ofSeconds(3));   // mặc định là 5 giây
        return template;
    }
}

// Sử dụng
RequestReplyFuture<String, RiskCheckRequest, RiskCheckResult> f =
        replyingTemplate.sendAndReceive(new ProducerRecord<>("risk-requests", req.accountId(), req));
ConsumerRecord<String, RiskCheckResult> reply = f.get(3, TimeUnit.SECONDS);
```

Template tự sinh correlation id, tự đặt header `KafkaHeaders.REPLY_TOPIC` theo topic mà reply container đang nghe (nếu bạn chưa đặt), và khi hết hạn thì future kết thúc với `KafkaReplyTimeoutException` và entry được xóa. Nếu nhiều instance cùng nghe một reply topic dùng chung, gọi `setSharedReplyTopic(true)` để template không log cảnh báo cho các reply không phải của mình.

Phía `risk-service` chỉ cần:

```java
@KafkaListener(topics = "risk-requests", groupId = "risk-service")
@SendTo   // gửi giá trị trả về tới topic trong header REPLY_TOPIC, copy CORRELATION_ID sang reply
public RiskCheckResult handle(RiskCheckRequest req) {
    return riskEngine.check(req);
}
```

Listener container factory cần có reply template; Spring Boot gắn `KafkaTemplate` có sẵn làm reply template cho factory mà nó tự cấu hình.

### 6.5. Vấn đề không thể tránh: "client timeout nhưng phía kia đã xử lý xong"

Giả sử `risk-service` chậm, xử lý mất 4 giây. `order-api` timeout ở giây thứ 3 và trả 504 cho người dùng. Nhưng ở giây thứ 4, `risk-service` đã **giữ tiền** (block 50 triệu trong tài khoản) và gửi reply. Reply tới `order-api` thì không còn ai chờ. Người dùng thấy "lỗi", bấm đặt lại, và bị giữ tiền lần hai.

Đây không phải lỗi riêng của Kafka mà là bản chất của mọi lời gọi phân tán có timeout (HTTP cũng vậy): **timeout không có nghĩa là thất bại, chỉ có nghĩa là không biết**. Cách xử lý:

1. **Idempotency key**: request mang một id nghiệp vụ ổn định (ví dụ `clientOrderId` do client sinh). Request lặp lại với cùng id sẽ nhận lại kết quả cũ thay vì giữ tiền lần nữa.
2. **Trạng thái truy vấn được**: thay vì 504 trống trơn, trả `202 Accepted` kèm id để client hỏi lại trạng thái sau.
3. **Đối soát (reconciliation)**: job định kỳ tìm các lần giữ tiền không gắn với lệnh thành công nào và nhả ra.
4. **Phía xử lý bỏ request quá hạn**: request mang `deadline` trong header; `risk-service` thấy đã quá hạn thì không làm gì, vì client chắc chắn đã bỏ cuộc. Cách này giảm (không triệt tiêu) số ca "xử lý mồ côi".

### 6.6. Khi nào không nên làm request-reply qua Kafka

- **Đường đi tương tác của người dùng cần độ trễ thấp**: mỗi chiều qua Kafka thêm độ trễ produce (batching theo `linger.ms`), replicate, fetch. HTTP/gRPC trực tiếp đơn giản và nhanh hơn, có sẵn load balancing, timeout, retry, tracing.
- **Không có lý do gì để "đệm"**: lợi thế của Kafka là tách rời về thời gian (producer và consumer không cần cùng sống). Request-reply đồng bộ bỏ phí lợi thế đó mà vẫn phải trả giá phức tạp.

Request-reply qua Kafka hợp lý khi: phía xử lý vốn đã là consumer Kafka và bạn muốn tận dụng thứ tự theo key (mọi request của cùng một tài khoản vào cùng partition, xử lý tuần tự, không cần lock), hoặc khi Kafka là kênh duy nhất được phép giữa hai vùng mạng.

### 6.7. Ai đang dùng

Spring Kafka (`ReplyingKafkaTemplate`, `AggregatingReplyingKafkaTemplate` cho mô hình scatter-gather) và Spring Cloud Stream đều hỗ trợ mẫu này, cho thấy đây là nhu cầu có thật. Tuy vậy, nó nên là ngoại lệ có lý do rõ ràng, không phải mặc định cho mọi giao tiếp giữa service.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Request-reply qua Kafka cần correlation id trong header, reply được định tuyến về đúng instance bằng topic hoặc partition riêng, và phía chờ dùng `ConcurrentHashMap<String, CompletableFuture>` với `orTimeout` và remove ở mọi kết cục; `ReplyingKafkaTemplate` làm sẵn những việc này. Lỗi hay gặp là busy-wait bằng `sleep` làm cạn thread pool, map không dọn khi timeout gây rò bộ nhớ, và nhiều instance chung group trên topic reply nên reply rơi nhầm instance. Timeout không có nghĩa là phía kia chưa xử lý, nên request phải có idempotency key và có đối soát. Nếu là đường đi tương tác cần độ trễ thấp, tôi dùng HTTP hoặc gRPC thay vì Kafka."

---

## Phần 7: Schema evolution và Schema Registry

### 7.1. Bài toán: thêm một field, vỡ ba consumer

Topic `orders` có 5 service tiêu thụ do 3 đội quản lý. Đội producer thêm field `channel` (WEB, MOBILE, API) vào event `OrderPlaced` và deploy vào chiều thứ Sáu. Một consumer dùng Jackson với `FAIL_ON_UNKNOWN_PROPERTIES=true` bắt đầu ném exception cho *mọi* message mới. Một consumer khác dùng serializer nhị phân thì không ném exception gì, nhưng bắt đầu đọc ra **giá sai**.

Đó là bài toán **schema evolution**: cấu trúc dữ liệu thay đổi theo thời gian, trong khi producer và consumer được deploy độc lập, và topic còn chứa message cũ được viết bằng schema cũ (có thể được đọc lại nhiều ngày sau).

### 7.2. Câu chuyện "giá sai": serializer phụ thuộc thứ tự field

Trường hợp thứ hai nguy hiểm hơn vì nó **im lặng**. Một số serializer nhị phân không ghi tên field vào dữ liệu mà ghi theo **số hiệu** của field. Ví dụ **Protostuff** (thư viện Java tuần tự hóa theo định dạng Protobuf mà không cần file `.proto`) ở chế độ runtime schema: nếu bạn không đánh `@Tag` cho field, số hiệu field được gán theo **thứ tự khai báo trong class**.

```java
// Phiên bản 1 (producer và consumer đều dùng)
public class OrderPlaced {
    String orderId;   // field 1
    String symbol;    // field 2
    long   quantity;  // field 3
    long   price;     // field 4
}

// Phiên bản 2: producer chèn field mới vào GIỮA
public class OrderPlaced {
    String orderId;   // field 1
    String symbol;    // field 2
    String channel;   // field 3  <-- mới
    long   quantity;  // field 4  (trước đây là 3)
    long   price;     // field 5  (trước đây là 4)
}
```

Consumer còn dùng phiên bản 1 đọc message phiên bản 2: field 3 là một chuỗi nhưng nó mong một số (`quantity`), field 4 thực chất là quantity nhưng nó gán vào `price`. Tùy kiểu dữ liệu, kết quả là exception khó hiểu, hoặc tệ nhất là **dữ liệu sai nhưng hợp lệ về kiểu**: số lượng bị đọc thành giá. Xóa một field ở giữa, hoặc đơn giản là ai đó sắp xếp lại field trong class, cũng gây hậu quả tương tự.

Cách sửa với Protostuff: luôn đánh `@Tag` cố định cho từng field và không bao giờ tái sử dụng số đã dùng:

```java
import io.protostuff.Tag;

public class OrderPlaced {
    @Tag(1) String orderId;
    @Tag(2) String symbol;
    @Tag(3) long   quantity;
    @Tag(4) long   price;
    @Tag(5) String channel;   // field mới luôn lấy số mới, vị trí khai báo không còn quan trọng
}
```

Bài học tổng quát: **định dạng dữ liệu trao đổi giữa các service là một hợp đồng (contract)**, phải có định danh field ổn định và quy tắc tương thích được kiểm tra tự động, không thể dựa vào "mọi người nhớ deploy cùng lúc".

### 7.3. Schema Registry: kiểm tra hợp đồng tự động

**Schema Registry** (phổ biến nhất là Confluent Schema Registry; ngoài ra có Apicurio Registry, AWS Glue Schema Registry, Azure Schema Registry trong Event Hubs) là một service lưu các phiên bản schema theo **subject** (mặc định mỗi topic có subject `<topic>-value` và `<topic>-key`).

Luồng hoạt động:

```
Producer                         Schema Registry                    Consumer
   │ 1. serialize: schema này          │                                │
   │    đã đăng ký chưa? tương thích?  │                                │
   │──────────────────────────────────►│                                │
   │ 2. schema id = 42                 │                                │
   │◄──────────────────────────────────│                                │
   │ 3. ghi message: [magic byte][id=42][payload nhị phân]              │
   │──────────────────────────── Kafka ────────────────────────────────►│
   │                                   │ 4. id 42 là schema nào?        │
   │                                   │◄───────────────────────────────│
   │                                   │ 5. trả schema (consumer cache) │
   │                                   │───────────────────────────────►│
   │                                   │ 6. đọc payload bằng schema ghi,│
   │                                   │    chiếu sang schema đọc       │
```

Điểm mấu chốt: mỗi message mang **id của schema đã dùng để ghi nó**. Consumer luôn biết chính xác dữ liệu được viết bằng schema nào, và thư viện Avro/Protobuf sẽ "chiếu" (resolve) từ schema ghi sang schema mà code consumer đang dùng. Còn registry, trước khi nhận một schema mới, kiểm tra nó có tương thích với các phiên bản trước theo quy tắc đã cấu hình hay không, và **từ chối** nếu không. Lỗi được chặn ở lúc build/deploy producer, không phải lúc 2 giờ sáng ở consumer.

### 7.4. Các mức compatibility và thứ tự deploy

Đây là phần hay bị hỏi và hay bị nhầm chiều. Hãy định nghĩa theo câu hỏi "ai đọc được dữ liệu của ai":

- **BACKWARD** (mặc định của Confluent Schema Registry): consumer dùng **schema mới** đọc được dữ liệu ghi bằng **schema cũ**. Được phép: xóa field, thêm field *có giá trị mặc định*. Thứ tự deploy: **nâng cấp consumer trước**, rồi mới tới producer. Lý do: consumer mới đọc được cả dữ liệu cũ (đang có trong topic) lẫn dữ liệu mới sắp tới.
- **FORWARD**: consumer dùng **schema cũ** đọc được dữ liệu ghi bằng **schema mới**. Được phép: thêm field, xóa field *có giá trị mặc định*. Thứ tự deploy: **nâng cấp producer trước**, consumer cũ vẫn đọc được dữ liệu mới (bỏ qua field lạ).
- **FULL**: vừa BACKWARD vừa FORWARD. Chỉ được thêm/xóa field có giá trị mặc định. Deploy theo thứ tự nào cũng được. Đây là lựa chọn an toàn nhất khi nhiều đội deploy độc lập.
- Biến thể **`_TRANSITIVE`** (BACKWARD_TRANSITIVE...): kiểm tra với *mọi* phiên bản trước, không chỉ phiên bản liền trước. Quan trọng khi topic có retention dài và consumer có thể đọc lại dữ liệu từ nhiều phiên bản trước.
- **NONE**: không kiểm tra. Chỉ dùng khi biết chắc mình đang làm gì.

Ví dụ đời thường: BACKWARD giống phần mềm Word mới mở được file cũ (nâng cấp người đọc trước). FORWARD giống file mới vẫn mở được trên Word cũ, chỉ mất định dạng mới (người viết nâng cấp trước được).

Còn đổi kiểu dữ liệu của field (string sang long) hay đổi tên field (với Avro) thì gần như luôn là thay đổi phá vỡ; cách làm là thêm field mới, cho cả hai cùng tồn tại một thời gian, rồi mới bỏ field cũ. Nếu cần thay đổi hoàn toàn, tạo topic mới (`orders.v2`) và chạy song song.

### 7.5. Avro và Protobuf: định danh field theo cách khác nhau

- **Avro** dựa vào **tên field** và **schema ghi đi kèm** (qua schema id). Field mới phải có `default` để tương thích. Không cần số hiệu field.
- **Protobuf** dựa vào **số hiệu field** (`= 1`, `= 2`) trong file `.proto`. Quy tắc vàng: không bao giờ đổi số của field đã dùng, không tái sử dụng số đã xóa (đánh dấu `reserved`).

```protobuf
message OrderPlaced {
  string order_id = 1;
  string symbol   = 2;
  int64  quantity = 3;
  int64  price    = 4;
  reserved 5;              // field cũ đã xóa: không ai được dùng lại số 5
  string channel  = 6;     // field mới
}
```

### 7.6. Cấu hình Spring Boot với Avro và Schema Registry

```yaml
spring:
  kafka:
    producer:
      key-serializer: org.apache.kafka.common.serialization.StringSerializer
      value-serializer: io.confluent.kafka.serializers.KafkaAvroSerializer
      properties:
        schema.registry.url: http://schema-registry:8081
        auto.register.schemas: false   # production: schema được đăng ký qua CI, không phải lúc runtime
        use.latest.version: true
    consumer:
      key-deserializer: org.apache.kafka.common.serialization.StringDeserializer
      # Bọc deserializer để message hỏng không làm listener kẹt vòng lặp (đi DLT)
      value-deserializer: org.springframework.kafka.support.serializer.ErrorHandlingDeserializer
      properties:
        spring.deserializer.value.delegate.class: io.confluent.kafka.serializers.KafkaAvroDeserializer
        schema.registry.url: http://schema-registry:8081
        specific.avro.reader: true     # đọc ra class sinh từ .avsc thay vì GenericRecord
```

Quy trình nên có trong CI: khi file `.avsc`/`.proto` thay đổi, chạy kiểm tra tương thích với registry (Confluent có Maven plugin `kafka-schema-registry-maven-plugin` với goal `test-compatibility`) trước khi merge. Đặt `auto.register.schemas=false` ở production để producer không vô tình đăng ký một schema chưa được review.

`ErrorHandlingDeserializer` quan trọng: nếu deserializer ném exception bên trong `poll()`, consumer không bao giờ vượt qua được record đó (poison pill ở tầng deserialize). Bọc lại thì lỗi được chuyển thành exception ở listener để `DefaultErrorHandler` đưa vào DLT.

### 7.7. Trade-off

- Schema Registry là thêm một thành phần phải vận hành, và là phụ thuộc lúc chạy (client cache schema nên registry tạm chết không làm dừng luồng đang chạy, nhưng schema id mới sẽ không giải được).
- JSON + JSON Schema dễ đọc, dễ debug, nhưng tốn dung lượng hơn và quy tắc tương thích của JSON Schema phức tạp hơn Avro/Protobuf.
- Kỷ luật quan trọng hơn công cụ: không có registry, ít nhất phải có quy ước "chỉ thêm field optional, không đổi nghĩa, không xóa ngay" và test hợp đồng (consumer-driven contract test).

### 7.8. Ai đang dùng

- **Cloudflare** (bài viết 2022) dùng protobuf cho message trên message bus nội bộ, có một repo schema trung tâm, dùng công cụ để phát hiện thay đổi phá vỡ, và client của họ ép mỗi topic chỉ chứa một loại message protobuf.
- Confluent Schema Registry là thành phần chuẩn trong Confluent Platform và Confluent Cloud.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Message trên Kafka là hợp đồng giữa các đội deploy độc lập và dữ liệu cũ còn nằm trong topic, nên tôi dùng Avro hoặc Protobuf với Schema Registry: mỗi message mang schema id, registry từ chối schema không tương thích ngay từ CI. BACKWARD nghĩa là consumer mới đọc được dữ liệu cũ nên nâng cấp consumer trước; FORWARD nghĩa là consumer cũ đọc được dữ liệu mới nên nâng cấp producer trước; FULL thì thứ tự nào cũng được. Tôi tránh serializer nhị phân dựa vào thứ tự khai báo field, ví dụ Protostuff không có `@Tag`, vì chèn hay xóa một field sẽ làm consumer đọc sai dữ liệu một cách im lặng. Thay đổi phá vỡ thì làm bằng field mới chạy song song hoặc topic mới."

---

## Phần 8: Log compaction — Kafka như kho state

### 8.1. Bài toán: cache khởi động lạnh

Service `order-validator` cần bảng tham chiếu của khoảng 2.000 mã chứng khoán: giá trần, giá sàn, lô tối thiểu, trạng thái (đang giao dịch / tạm ngừng). Dữ liệu thay đổi vài lần mỗi ngày, mỗi lần kiểm tra lệnh phải tra bảng này rất nhanh, nên nó nằm trong bộ nhớ.

Cách hiện tại: khi khởi động, service gọi REST API của `reference-data-service` để tải toàn bộ, rồi nghe topic `instrument-updates` để cập nhật. Vấn đề:

- Khi `reference-data-service` chậm hoặc đang deploy, 20 instance `order-validator` khởi động cùng lúc (ví dụ sau sự cố) đều kẹt.
- Có khe hở: thay đổi xảy ra *giữa* lúc gọi REST và lúc bắt đầu nghe topic bị mất.

Nếu topic chứa **giá trị mới nhất của mọi mã**, service chỉ cần đọc topic từ đầu là dựng lại được toàn bộ state, không cần REST, không có khe hở. Nhưng topic thường có retention 7 ngày; mã không đổi trong 7 ngày sẽ biến mất khỏi topic. Đây là việc của **log compaction**.

### 8.2. Compaction là gì

Topic bình thường có `cleanup.policy=delete`: xóa segment cũ theo thời gian hoặc dung lượng. Topic **compacted** (`cleanup.policy=compact`) xóa theo cách khác: **với mỗi key, giữ lại ít nhất bản ghi mới nhất**, các bản ghi cũ hơn của cùng key sẽ dần bị dọn.

```
Trước compaction:
offset: 0        1        2        3          4        5
key:    VNM      FPT      VNM      HPG        FPT      VNM
value:  {..v1}   {..v1}   {..v2}   {..v1}     {..v2}   null   <- tombstone

Sau compaction (log cleaner đã chạy):
offset: 3        4        5
key:    HPG      FPT      VNM
value:  {..v1}   {..v2}   null   (tombstone giữ thêm delete.retention.ms rồi mới bị xóa)
```

Ba điều cần nhớ:

1. **Offset không thay đổi**: compaction chỉ xóa bớt record, không đánh số lại. Consumer có thể thấy offset "nhảy cóc".
2. **Tombstone**: record có value `null` nghĩa là "key này đã bị xóa". Tombstone được giữ thêm một khoảng `delete.retention.ms` (mặc định 24 giờ) để consumer đang đọc kịp thấy nó, sau đó bị dọn hẳn.
3. **Compaction không tức thì**: log cleaner chỉ dọn các segment đã đóng (segment đang ghi, "active segment", không bao giờ bị compact), và chỉ khi tỉ lệ dữ liệu "bẩn" vượt `min.cleanable.dirty.ratio` (mặc định 0,5). Vì vậy trong topic luôn có thể còn nhiều phiên bản của một key; consumer phải luôn áp dụng "bản sau đè bản trước".

Các cấu hình topic hay chỉnh:

```bash
# min.cleanable.dirty.ratio=0.1 : dọn sớm hơn mặc định 0.5 (đổi lại tốn IO hơn)
# segment.ms=3600000            : đóng segment mỗi giờ để log cleaner có việc làm
# delete.retention.ms=86400000  : giữ tombstone 24 giờ
kafka-topics.sh --bootstrap-server kafka:9092 --create --topic instrument-state \
  --partitions 6 --replication-factor 3 \
  --config cleanup.policy=compact \
  --config min.cleanable.dirty.ratio=0.1 \
  --config segment.ms=3600000 \
  --config delete.retention.ms=86400000
```

Có thể kết hợp `cleanup.policy=compact,delete` để vừa giữ bản mới nhất theo key, vừa xóa hẳn những gì quá cũ.

### 8.3. Dựng lại state khi khởi động bằng Spring Kafka

Mẫu chuẩn: **mỗi instance đọc toàn bộ topic** (không chia partition theo group), đọc từ đầu tới end offset tại thời điểm khởi động, rồi mới báo "sẵn sàng" (readiness probe), sau đó tiếp tục nghe thay đổi.

```java
@Component
public class InstrumentCache implements ConsumerSeekAware {

    private final Map<String, Instrument> cache = new ConcurrentHashMap<>();
    private final Map<TopicPartition, Long> endOffsetsAtStartup = new ConcurrentHashMap<>();
    private final Set<TopicPartition> caughtUp = ConcurrentHashMap.newKeySet();
    private volatile boolean ready = false;
    private final AdminClient admin;

    public InstrumentCache(AdminClient admin) { this.admin = admin; }

    // Mỗi instance một group riêng => nhận TẤT CẢ partition; không cần commit offset
    @KafkaListener(topics = "instrument-state",
                   groupId = "instrument-cache-${random.uuid}",
                   properties = {"auto.offset.reset=earliest", "enable.auto.commit=false"})
    public void onUpdate(ConsumerRecord<String, Instrument> rec) {
        if (rec.value() == null) {
            cache.remove(rec.key());           // tombstone => xóa
        } else {
            cache.put(rec.key(), rec.value()); // bản sau đè bản trước
        }
        markProgress(new TopicPartition(rec.topic(), rec.partition()), rec.offset());
    }

    @Override
    public void onPartitionsAssigned(Map<TopicPartition, Long> assignments, ConsumerSeekCallback callback) {
        callback.seekToBeginning(assignments.keySet());   // luôn đọc lại từ đầu
        try {
            var spec = assignments.keySet().stream()
                    .collect(Collectors.toMap(tp -> tp, tp -> OffsetSpec.latest()));
            admin.listOffsets(spec).all().get().forEach((tp, info) -> {
                endOffsetsAtStartup.put(tp, info.offset());
                if (info.offset() == 0) caughtUp.add(tp);  // partition rỗng
            });
        } catch (Exception e) {
            throw new IllegalStateException("Cannot read end offsets", e);
        }
        checkReady();
    }

    private void markProgress(TopicPartition tp, long offset) {
        Long end = endOffsetsAtStartup.get(tp);
        if (!ready && end != null && offset >= end - 1) {
            caughtUp.add(tp);
            checkReady();
        }
    }

    private void checkReady() {
        if (!ready && caughtUp.containsAll(endOffsetsAtStartup.keySet())) {
            ready = true;   // expose qua HealthIndicator để readiness probe chuyển sang UP
        }
    }

    public boolean isReady() { return ready; }
    public Optional<Instrument> get(String symbol) { return Optional.ofNullable(cache.get(symbol)); }
}
```

Ghi chú: compaction (hoặc transaction marker) có thể làm offset cuối cùng đọc được nhỏ hơn `end - 1`; code production nên so vị trí của consumer (`consumer.position(tp) >= end`) thay vì so offset của record. Ví dụ ở đây giữ đơn giản để thấy ý tưởng. Gửi tombstone từ phía producer chỉ cần gửi value `null`: `kafkaTemplate.send("instrument-state", symbol, null)`.

Phía producer phải ghi **trạng thái đầy đủ** của entity (state), không phải sự kiện chênh lệch ("giá trần tăng 5%"). Compaction giữ bản cuối cùng, nên bản cuối cùng phải tự đủ nghĩa.

### 8.4. KTable và GlobalKTable: Kafka Streams làm sẵn

Kafka Streams có hai khái niệm đúng cho bài toán này:

- **KTable**: một bảng dựng từ topic (thường compacted), mỗi key một giá trị mới nhất, được chia theo partition giống topic. Mỗi instance chỉ giữ phần của partition mình được giao, lưu trong state store cục bộ (mặc định RocksDB) và có changelog topic để khôi phục.
- **GlobalKTable**: mỗi instance giữ **toàn bộ** bảng. Hợp với dữ liệu tham chiếu nhỏ như danh sách mã chứng khoán, để join với luồng lệnh mà không cần cùng partition key.

```java
@Bean
KStream<String, Order> validateOrders(StreamsBuilder builder) {
    GlobalKTable<String, Instrument> instruments = builder.globalTable("instrument-state");
    KStream<String, Order> orders = builder.stream("orders");

    orders.join(instruments,
                (orderKey, order) -> order.symbol(),            // tra bảng theo symbol
                (order, instrument) -> order.validateAgainst(instrument))
          .to("validated-orders");
    return orders;
}
```

### 8.5. Trade-off và giới hạn

- **Thời gian khởi động tăng theo kích thước state**: 2.000 key thì vài giây; hàng chục triệu key thì có thể rất lâu. Khi đó cần snapshot cục bộ (state store trên đĩa, như Kafka Streams làm) để không phải đọc lại từ đầu mỗi lần.
- **Chỉ tra theo key**: không có truy vấn theo field khác, không có index phụ. Đây không phải cơ sở dữ liệu.
- **Không tăng partition tùy tiện** cho topic compacted: key đổi partition thì bản cũ ở partition cũ và bản mới ở partition mới, consumer có thể ghi đè bản mới bằng bản cũ.
- **Key phải là định danh thật** của entity; key sai (ví dụ UUID ngẫu nhiên mỗi lần) thì compaction không giữ lại được gì có ích.

### 8.6. Ai đang dùng

- Chính Kafka dùng compacted topic cho `__consumer_offsets` (offset mới nhất của mỗi group/partition) và `__transaction_state`.
- Kafka Connect lưu cấu hình, offset và trạng thái của connector trong các compacted topic.
- Kafka Streams dùng compacted changelog topic để khôi phục state store.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Topic compacted giữ ít nhất bản ghi mới nhất cho mỗi key thay vì xóa theo thời gian, nên đọc từ đầu là dựng lại được toàn bộ state; tombstone là value null để xóa key và được giữ thêm `delete.retention.ms`. Compaction không tức thì vì active segment không bị dọn, nên consumer luôn phải áp dụng bản sau đè bản trước. Tôi dùng nó để dựng cache dữ liệu tham chiếu lúc khởi động: mỗi instance đọc từ đầu tới end offset lúc start rồi mới báo ready, hoặc dùng KTable/GlobalKTable của Kafka Streams. Producer phải ghi state đầy đủ chứ không ghi delta, và không tăng partition tùy tiện vì sẽ làm bản cũ và bản mới của cùng key nằm ở hai partition."

---

## Phần 9: Vận hành và capacity planning

### 9.1. Bài toán: "đĩa broker đầy lúc 3 giờ sáng"

Một hệ thống thanh toán ghi trung bình 20 MB/s vào Kafka, đỉnh 50 MB/s. Topic để retention mặc định 7 ngày, replication factor 3. Đội hạ tầng cấp 6 broker, mỗi broker 4 TB, "chắc là thừa". Ba tháng sau, khi lưu lượng tăng gấp rưỡi và có thêm vài topic mới, một broker đầy đĩa, chết, các partition chuyển sang broker khác, làm broker đó cũng đầy... Kafka không tự cứu được khi hết đĩa.

### 9.2. Tính dung lượng: một phép nhân không được bỏ qua

```
Dung lượng thô = throughput ghi × retention × replication factor

20 MB/s × 604_800 s (7 ngày) = 12_096_000 MB ≈ 12,1 TB  (một bản)
× RF 3                                         ≈ 36,3 TB
÷ 6 broker                                     ≈ 6 TB / broker   > 4 TB  → thiếu ngay từ đầu
```

Và đó mới là trung bình. Cần cộng thêm:

- **Headroom** cho tăng trưởng và cho việc một broker chết (dữ liệu của nó phải được re-replicate sang các broker còn lại). Nhiều đội giữ mức sử dụng đĩa dưới 60–70%; Netflix từng chia sẻ trong các bài nói về Keystone rằng họ để trống khoảng 40% đĩa trên mỗi broker.
- **Tỉ lệ nén**: nếu producer bật `compression.type=lz4` hoặc `zstd`, dữ liệu trên đĩa nhỏ hơn throughput thô, cần đo tỉ lệ thực tế.
- **Retention theo dung lượng** (`retention.bytes`, tính *cho mỗi partition*) như một lưới an toàn bên cạnh `retention.ms`.

Cấu hình retention quan trọng:

| Cấu hình (topic) | Mặc định | Ý nghĩa |
|---|---|---|
| `retention.ms` | 604800000 (7 ngày) | Xóa segment cũ hơn khoảng này |
| `retention.bytes` | -1 (không giới hạn) | Giới hạn dung lượng **mỗi partition** |
| `segment.bytes` | 1 GB | Kích thước một segment; chỉ segment đã đóng mới bị xóa/compact |

### 9.3. Tiered storage (KIP-405): tách "dữ liệu nóng" và "dữ liệu lạnh"

Vấn đề gốc: muốn giữ dữ liệu 30 ngày để replay khi có sự cố, nhưng 90% thời gian chỉ ai đọc dữ liệu vài giờ gần nhất. Giữ 30 ngày trên SSD của broker là trả tiền đắt cho dữ liệu lạnh, và broker càng nhiều dữ liệu thì thay thế hay cân bằng lại càng chậm (phải copy hàng TB).

**Tiered storage** cho phép broker đẩy các segment đã đóng lên một kho bên ngoài rẻ hơn (object storage như S3), chỉ giữ phần gần nhất trên đĩa cục bộ. Consumer đọc dữ liệu cũ vẫn dùng API bình thường; broker tự lấy từ kho ngoài.

Mốc thời gian: tính năng có bản early access từ Kafka 3.6 và được công bố production-ready trong **Kafka 3.9** (11/2024).

```properties
# broker
remote.log.storage.system.enable=true
# Apache Kafka định nghĩa interface RemoteStorageManager; bạn cần một plugin hiện thực cho S3/GCS/...
remote.log.storage.manager.class.name=<lớp RemoteStorageManager của plugin>

# topic
remote.storage.enable=true
local.retention.ms=86400000      # giữ 1 ngày trên đĩa broker
retention.ms=2592000000          # tổng cộng 30 ngày (phần còn lại ở kho ngoài)
```

Giới hạn cần biết: tiered storage không áp dụng cho compacted topic; đọc dữ liệu cũ có độ trễ cao hơn; cần chọn và vận hành plugin cho kho lưu trữ.

### 9.4. KRaft thay ZooKeeper

Trước đây Kafka cần một cụm **ZooKeeper** riêng để lưu metadata (danh sách broker, topic, leader của partition) và bầu controller. Đây là một hệ thống phân tán thứ hai phải vận hành, và là nút cổ chai khi số partition lớn (controller mới phải nạp toàn bộ metadata từ ZooKeeper khi failover).

**KRaft** (KIP-500, "Kafka Raft") đưa metadata vào chính Kafka: một nhóm **controller** (thường 3 hoặc 5 node) chạy giao thức đồng thuận Raft, metadata là một log nội bộ (`__cluster_metadata`). Failover controller nhanh hơn vì các controller dự phòng đã có sẵn metadata trong bộ nhớ.

Mốc thời gian: KRaft được đánh dấu production-ready cho cụm mới từ Kafka 3.3; **Kafka 3.9 là bản cuối hỗ trợ ZooKeeper** (đóng vai trò bản "cầu nối" để migrate), và **Kafka 4.0 bỏ hẳn ZooKeeper**. Cụm còn chạy ZooKeeper phải migrate sang KRaft trên dòng 3.x trước khi lên 4.0.

### 9.5. Độ bền: RF=3 + `min.insync.replicas=2` + `acks=all`

Đây là cấu hình "chuẩn mực" cho dữ liệu quan trọng. Hiểu bằng phép đếm:

```
RF = 3: mỗi partition có 3 bản (1 leader + 2 follower)
min.insync.replicas = 2: một lần ghi acks=all chỉ được xác nhận khi ít nhất 2 bản (tính cả leader) đã có dữ liệu

Cả 3 broker sống  → ghi bình thường, dữ liệu xác nhận nằm trên ≥ 2 bản
1 broker chết     → ISR còn 2 ≥ 2 → vẫn ghi được; dữ liệu đã xác nhận vẫn còn ít nhất 1 bản
2 broker chết     → ISR còn 1 < 2 → producer nhận NotEnoughReplicasException
                    (Kafka chọn từ chối ghi thay vì nhận dữ liệu chỉ có một bản)
```

Vì sao không phải `min.insync.replicas=3`? Vì khi đó chỉ cần một broker restart (deploy, vá OS) là mọi lần ghi thất bại. Vì sao không phải 1? Vì khi đó dữ liệu được xác nhận có thể chỉ nằm trên leader, leader chết là mất.

Thêm vào đó: giữ `unclean.leader.election.enable=false` (mặc định), để Kafka không bầu một replica bị tụt hậu làm leader (sẽ làm mất dữ liệu đã xác nhận). Từ Kafka 3.0, producer mặc định `acks=all` và `enable.idempotence=true`.

### 9.6. Rack awareness: replica phải nằm ở các vùng lỗi khác nhau

RF=3 vô nghĩa nếu cả 3 replica nằm trên 3 broker cùng một rack (hay cùng một availability zone): mất điện rack là mất cả 3. Đặt `broker.rack` cho mỗi broker (ví dụ tên AZ), Kafka sẽ rải replica của một partition qua các rack khác nhau khi tạo topic.

Bonus về chi phí: trên cloud, traffic giữa các AZ bị tính tiền. **KIP-392** (Kafka 2.4) cho phép consumer đọc từ follower cùng AZ thay vì luôn đọc từ leader:

```properties
# broker
broker.rack=ap-southeast-1a
replica.selector.class=org.apache.kafka.common.replica.RackAwareReplicaSelector

# consumer (Spring: spring.kafka.consumer.properties.client.rack)
client.rack=ap-southeast-1a
```

### 9.7. Nhân bản giữa datacenter: MirrorMaker 2 và uReplicator

Khi cần disaster recovery (DR) hoặc gom dữ liệu từ nhiều vùng về một cụm trung tâm, ta nhân bản (mirror) topic giữa các cụm Kafka.

**MirrorMaker 2** (KIP-382, Kafka 2.4) dựng trên Kafka Connect:

- `MirrorSourceConnector` sao chép dữ liệu topic. Mặc định đổi tên topic theo alias cụm nguồn (topic `orders` từ cụm `dc1` thành `dc1.orders` ở cụm đích) để tránh vòng lặp khi mirror hai chiều; có `IdentityReplicationPolicy` nếu muốn giữ tên.
- `MirrorCheckpointConnector` ghi lại ánh xạ offset giữa hai cụm cho các consumer group, vì **offset ở cụm đích không trùng offset ở cụm nguồn**. Có tùy chọn đồng bộ offset của group sang cụm đích để consumer chuyển cụm khi failover mà không phải đọc lại từ đầu.
- `MirrorHeartbeatConnector` phát heartbeat để đo độ trễ nhân bản.

Điều phải nói rõ khi phỏng vấn: mirror là **bất đồng bộ**. Khi cụm chính sập, những gì chưa kịp mirror sẽ mất hoặc phải lấy lại sau (RPO > 0), và consumer chuyển sang cụm DR có thể xử lý trùng một đoạn (vì offset được dịch theo checkpoint định kỳ), nên consumer vẫn phải idempotent. Nếu cần RPO = 0 giữa các datacenter, phải dùng cụm "stretched" trải nhiều DC với replication đồng bộ (đổi lại độ trễ ghi cao hơn), hoặc giải pháp thương mại.

**Uber uReplicator** (bài viết 2016, mã nguồn mở tại `github.com/uber/uReplicator`): Uber viết công cụ này vì MirrorMaker thời đó (Kafka 0.8.2) có rebalance tốn kém và dễ hỏng toàn bộ khi các worker không thống nhất danh sách topic. uReplicator dùng một controller (dựa trên Apache Helix) quyết định worker nào sở hữu partition nào, thay cho cơ chế rebalance của consumer group. Bài viết năm 2020 của Uber về Kafka đa vùng mô tả uReplicator định kỳ checkpoint ánh xạ offset nguồn–đích, phục vụ failover consumer giữa các vùng.

### 9.8. Những metric vận hành tối thiểu

- **Under-replicated partitions** (`UnderReplicatedPartitions`) > 0 kéo dài: một broker tụt hậu hoặc chết.
- **Offline partitions** > 0: có partition không có leader, mất khả năng đọc/ghi. Báo động đỏ.
- **Under min ISR partitions**: partition đang từ chối ghi `acks=all`.
- Dung lượng đĩa, network, request latency (produce/fetch) theo percentile.
- Lag của các consumer group quan trọng (Phần 1).

Khi cần cân bằng lại dữ liệu giữa các broker (thêm broker mới), dùng `kafka-reassign-partitions.sh` với `--throttle` để việc copy dữ liệu không làm nghẽn traffic thật, hoặc công cụ tự động như **Cruise Control** (LinkedIn mở mã nguồn).

### 9.9. Ai đang dùng

- **LinkedIn**: Cruise Control, Burrow.
- **Uber**: uReplicator, kiến trúc Kafka đa vùng.
- **Netflix** (Keystone, khoảng 2016 theo InfoQ): 36 cụm Kafka, hơn 700 tỉ message mỗi ngày; các slide của họ nêu nguyên tắc giới hạn kích thước mỗi cụm (dưới khoảng 10.000 partition và 200 broker) và chừa khoảng 40% đĩa trống.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Dung lượng thô bằng throughput nhân retention nhân replication factor, cộng headroom cho tăng trưởng và cho việc re-replicate khi một broker chết. Với dữ liệu quan trọng tôi dùng RF=3, `min.insync.replicas=2`, `acks=all`, tắt unclean leader election, và rải replica qua các AZ bằng `broker.rack`; như vậy chịu được mất một broker mà không mất dữ liệu hay ngừng ghi. Tiered storage, production-ready từ Kafka 3.9, cho giữ dữ liệu lâu trên object storage rẻ hơn. KRaft thay ZooKeeper và Kafka 4.0 đã bỏ hẳn ZooKeeper. Giữa datacenter tôi dùng MirrorMaker 2, nhưng nhớ rằng nó bất đồng bộ nên RPO lớn hơn 0 và consumer sau failover phải idempotent vì offset được dịch theo checkpoint."

---

## Phần 10: Case study từ các công ty thật

Phần này gom lại các ví dụ thật đã nhắc ở trên, kèm bài học. Chỉ nêu những gì có trong nguồn công khai; khi phỏng vấn, trích dẫn đúng quan trọng hơn trích dẫn nhiều.

### 10.1. LinkedIn: nơi Kafka ra đời

Kafka được phát triển tại LinkedIn (Jay Kreps, Neha Narkhede, Jun Rao là những người tạo ra chính) để làm đường ống trung tâm cho dữ liệu hoạt động và log, được mở mã nguồn năm 2011 và trở thành dự án Apache. Ba người này sau đó thành lập Confluent. LinkedIn tiếp tục mở mã nguồn các công cụ vận hành sinh ra từ nhu cầu thật:

- **Burrow**: giám sát consumer lag bằng cách đánh giá xu hướng commit qua một cửa sổ, thay vì ngưỡng cố định (Phần 1).
- **Cruise Control**: tự động cân bằng tải và dữ liệu giữa các broker, xử lý broker hỏng.

**Bài học**: ở quy mô lớn, công cụ vận hành (giám sát lag, cân bằng cụm) quan trọng ngang với bản thân broker.

### 10.2. Uber: retry, DLQ, nhân bản và consumer proxy

- **"Building Reliable Reprocessing and Dead Letter Queues with Apache Kafka"** (2018): retry topic nhiều cấp với độ trễ tăng dần, DLQ cuối chuỗi, công cụ để liệt kê/xóa/merge DLQ; chấp nhận xử lý không đúng thứ tự và yêu cầu consumer idempotent (Phần 4).
- **uReplicator** (2016): thay MirrorMaker bằng thiết kế có controller để tránh rebalance tốn kém (Phần 9).
- **Consumer Proxy** (bài "Enabling Seamless Kafka Async Queuing with Consumer Proxy"): một lớp proxy đọc Kafka và đẩy message tới service qua gRPC, cho phép xử lý song song vượt số partition, commit không theo thứ tự và DLQ tích hợp. Ý tưởng tương tự Parallel Consumer và share groups ([15.4](04-work-queue-va-head-of-line-blocking.md)).

**Bài học**: mô hình "một partition một consumer xử lý tuần tự" không đủ cho mọi workload; các công ty lớn đều xây thêm một lớp để tách song song khỏi số partition.

### 10.3. Netflix: Keystone pipeline

Keystone là đường ống dữ liệu sự kiện của Netflix, theo InfoQ (2016) khởi đầu từ một pipeline dựa trên Apache Chukwa rồi tiến hóa thành pipeline có Kafka đứng phía trước ("Kafka-fronted"): các ứng dụng gửi sự kiện vào các cụm Kafka phía trước, sau đó dữ liệu được định tuyến tới các đích như S3, Elasticsearch và các cụm Kafka phía sau cho xử lý thời gian thực. Ở thời điểm đó họ có khoảng 36 cụm Kafka, xử lý hơn 700 tỉ message mỗi ngày.

**Bài học**: chia nhiều cụm vừa phải thay vì một cụm khổng lồ, đặt giới hạn kích thước cụm, và chừa headroom đĩa lớn để tồn tại khi có sự cố.

### 10.4. Cloudflare: một nền tảng message bus nội bộ

Bài "Using Apache Kafka to process 1 trillion inter-service messages" (2022) kể rằng Cloudflare chạy Kafka trong production từ 2014, với 14 cụm và khoảng 330 node ở nhiều datacenter, đã xử lý hơn một nghìn tỉ message giữa các service. Những điểm đáng học:

- Một thư viện client nội bộ (Go, bọc Sarama) với cấu hình có chủ kiến, và bài học rằng che giấu cấu hình quá kỹ có thể gây partition skew.
- **Protobuf bắt buộc**, repo schema trung tâm, kiểm tra thay đổi phá vỡ tự động, mỗi topic một loại message (Phần 7).
- Cảnh báo lag tự động cho mọi topic, đo theo thời gian; dashboard tốc độ produce/consume và độ lệch partition (Phần 1).
- Một framework "connector" theo kiểu Kafka Connect để chuyển dữ liệu giữa hệ thống.

**Bài học**: biến Kafka thành một **nền tảng** với mặc định an toàn (schema, cảnh báo lag, client chuẩn) thay vì để mỗi đội tự cấu hình.

### 10.5. Bảng tóm tắt

| Công ty | Vấn đề | Giải pháp đã công bố |
|---|---|---|
| LinkedIn | Giám sát lag, cân bằng cụm | Burrow, Cruise Control |
| Uber | Retry không chặn, DLQ | Retry topic nhiều cấp + DLQ (chấp nhận mất thứ tự) |
| Uber | Mirror giữa cụm/vùng | uReplicator |
| Uber | Song song vượt số partition | Consumer Proxy |
| Netflix | Pipeline sự kiện quy mô lớn | Keystone, nhiều cụm Kafka-fronted |
| Cloudflare | Message bus cho hàng trăm service | Client chuẩn, protobuf + schema repo, cảnh báo lag theo thời gian |

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Tôi hay dẫn ba ví dụ. LinkedIn, nơi Kafka ra đời, mở mã nguồn Burrow để giám sát lag theo xu hướng commit. Uber công bố thiết kế retry topic nhiều cấp và DLQ, chấp nhận đánh đổi thứ tự và yêu cầu consumer idempotent, sau đó xây Consumer Proxy để xử lý song song vượt số partition, và uReplicator để nhân bản giữa cụm. Cloudflare biến Kafka thành nền tảng nội bộ với protobuf bắt buộc, schema repo và cảnh báo lag theo thời gian cho mọi topic."

---

## Góc nhìn từ .NET

Nếu bạn đến từ .NET, phần lớn khái niệm trong file này ánh xạ trực tiếp sang **Confluent.Kafka** (client .NET chính thức, bọc thư viện C `librdkafka`):

| Khái niệm | Java / Spring Kafka | .NET (Confluent.Kafka) |
|---|---|---|
| Giới hạn thời gian giữa hai lần poll | `max.poll.interval.ms` | `ConsumerConfig.MaxPollIntervalMs` (tính giữa hai lần `Consume()`) |
| Số record mỗi lần poll | `max.poll.records` | Không có: `Consume()` trả từng message; librdkafka tự prefetch ở nền |
| Cooperative rebalance | `CooperativeStickyAssignor` | `PartitionAssignmentStrategy = CooperativeSticky` |
| Static membership | `group.instance.id` | `GroupInstanceId` |
| Transaction / EOS | `transaction-id-prefix`, container tự quản | Tự viết: `InitTransactions`, `BeginTransaction`, `SendOffsetsToTransaction(offsets, consumer.ConsumerGroupMetadata, timeout)`, `CommitTransaction` |
| Đọc dữ liệu đã commit | `isolation.level=read_committed` | `IsolationLevel = IsolationLevel.ReadCommitted` |
| Schema Registry | `KafkaAvroSerializer` | `Confluent.SchemaRegistry.Serdes.Avro` / `.Protobuf` |
| Request-reply | `ReplyingKafkaTemplate` | Không có sẵn: tự làm với `ConcurrentDictionary<string, TaskCompletionSource<T>>` + `CancellationTokenSource(timeout)` |
| Error handler / DLT | `DefaultErrorHandler` + `DeadLetterPublishingRecoverer` | Không có sẵn: tự viết vòng retry và produce sang topic DLT |

Một vài khác biệt đáng chú ý:

- **Spring làm nhiều hơn**: với Confluent.Kafka bạn tự viết vòng `while (!ct.IsCancellationRequested) { var cr = consumer.Consume(ct); ... }`, tự commit, tự retry. Spring Kafka cho bạn container, error handler, transaction, DLT. Ngược lại, code .NET thô thì "thấy rõ" hơn và ít ma thuật.
- **Request-reply** trong .NET: mẫu `ConcurrentDictionary<string, TaskCompletionSource<T>>` tương đương `ConcurrentHashMap<String, CompletableFuture<T>>`. Nhớ tạo `TaskCompletionSource` với `TaskCreationOptions.RunContinuationsAsynchronously` để continuation không chạy trên thread consumer, và nhớ `TryRemove` ở mọi kết cục, đúng bài học rò bộ nhớ ở Phần 6.
- **Azure Event Hubs** có endpoint tương thích giao thức Kafka, nên client Kafka (Java hay .NET) có thể kết nối. Nhưng Event Hubs không phải Kafka: số partition, retention, cách tính lag (Event Hubs SDK gốc dùng checkpoint lưu ở Blob Storage), và mức hỗ trợ các tính năng như transaction hay compaction phụ thuộc tier và thời điểm; hãy kiểm tra bảng tính năng hỗ trợ của Event Hubs trước khi thiết kế dựa vào chúng. Event Hubs cũng có Schema Registry riêng (Azure Schema Registry).
- **Kafka Streams** không có bản .NET chính thức; cộng đồng có Streamiz (thư viện .NET mô phỏng Kafka Streams). Phía .NET thường dùng Azure Stream Analytics hoặc tự viết consumer.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Consumer lag là gì và bạn đo nó thế nào?**
<details><summary>Đáp án</summary>

Lag của một partition là log-end offset trừ committed offset của consumer group; lag của group là tổng các partition.

Đo tại chỗ bằng `kafka-consumer-groups.sh --describe --group <g>`, xem cột `LAG` theo từng partition. Trong ứng dụng, metric `records-lag-max` của consumer (Micrometer expose sẵn với Spring Boot). Cho cảnh báo production, dùng công cụ đứng ngoài như Burrow hoặc một lag exporter, vì metric phía client biến mất khi consumer chết. Nên cảnh báo theo lag thời gian (độ tuổi của message đang xử lý) thay vì số message.

Điểm cộng: nói được vì sao metric phía client không đủ, và vì sao lag theo thời gian có ý nghĩa hơn với SLA.

</details>

**Q2. `max.poll.interval.ms` và `session.timeout.ms` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`session.timeout.ms` gắn với heartbeat thread chạy nền: coordinator không nhận heartbeat trong khoảng này thì coi process đã chết. `max.poll.interval.ms` kiểm tra vòng xử lý: nếu thời gian giữa hai lần `poll()` vượt giới hạn, consumer tự rời group.

Hai cơ chế bắt hai loại lỗi khác nhau: process chết / mất mạng / GC rất dài, so với thread xử lý bị kẹt hoặc xử lý quá chậm. Xử lý lâu chỉ vi phạm `max.poll.interval.ms`, nên tăng `session.timeout.ms` không giải quyết được.

Điểm cộng: nhắc giá trị mặc định (45 giây từ Kafka 3.0 và 5 phút), và nói rằng với giao thức KIP-848 thì session timeout do broker quản lý.

</details>

**Q3. Compacted topic và tombstone là gì? Dùng vào việc gì?**
<details><summary>Đáp án</summary>

Compacted topic (`cleanup.policy=compact`) giữ ít nhất bản ghi mới nhất cho mỗi key thay vì xóa theo thời gian. Tombstone là record có value null, nghĩa là xóa key; nó được giữ thêm `delete.retention.ms` rồi mới bị dọn.

Dùng để lưu state mới nhất theo key: dựng lại cache khi khởi động, KTable/GlobalKTable trong Kafka Streams, và chính Kafka dùng cho `__consumer_offsets`. Compaction không tức thì (active segment không bị dọn), nên consumer luôn phải áp dụng bản sau đè bản trước.

Điểm cộng: nhắc producer phải ghi state đầy đủ chứ không ghi delta.

</details>

**Q4. Vì sao tăng số partition có thể phá thứ tự theo key?**
<details><summary>Đáp án</summary>

Partition mặc định được chọn bằng `murmur2(key) % numPartitions`. Đổi số partition thì mapping đổi, key có thể chuyển sang partition khác. Message cũ của key còn nằm (chưa đọc) ở partition cũ, message mới vào partition mới, và consumer của partition mới có thể xử lý message mới trước message cũ.

Cách làm: drain hết lag trước khi tăng, hoặc chuyển sang topic mới, và cho consumer kiểm tra version theo entity như một lớp phòng thủ.

Điểm cộng: nhắc topic compacted càng nguy hiểm vì bản cũ và mới của một key nằm ở hai partition.

</details>

### Trung cấp

**Q5. So sánh eager và cooperative rebalance. Static membership giúp gì?**
<details><summary>Đáp án</summary>

Eager: mọi consumer thu hồi toàn bộ partition khi rebalance bắt đầu, cả group ngừng đọc tới khi phân công xong. Cooperative (`CooperativeStickyAssignor`, KIP-429): consumer giữ các partition không phải di chuyển và tiếp tục đọc, chỉ partition cần chuyển chủ mới bị thu hồi qua hai vòng rebalance ngắn.

Static membership (`group.instance.id`, KIP-345): consumer có danh tính cố định, khi dừng không gửi LeaveGroup; nếu quay lại trong `session.timeout.ms` với cùng id thì nhận lại partition cũ, không rebalance. Trên Kubernetes cần tên pod ổn định (StatefulSet), và session timeout lớn hơn thời gian restart pod.

Điểm cộng: nói rằng static membership với pod của Deployment (tên ngẫu nhiên) là vô ích, và nhắc giao thức KIP-848 của Kafka 4.0.

</details>

**Q6. BACKWARD và FORWARD compatibility khác nhau thế nào, và ảnh hưởng thứ tự deploy ra sao?**
<details><summary>Đáp án</summary>

BACKWARD: schema mới đọc được dữ liệu ghi bằng schema cũ, nên nâng cấp consumer trước rồi tới producer. Được thêm field có default, được xóa field. FORWARD: schema cũ đọc được dữ liệu ghi bằng schema mới, nên nâng cấp producer trước. FULL là cả hai, deploy thứ tự nào cũng được.

Biến thể `_TRANSITIVE` kiểm tra với mọi phiên bản trước, cần khi topic giữ dữ liệu lâu. Confluent Schema Registry mặc định BACKWARD.

Điểm cộng: nói được mẹo nhớ "BACKWARD = consumer mới đọc dữ liệu cũ", và cách làm thay đổi phá vỡ bằng field mới song song hoặc topic mới.

</details>

**Q7. Exactly-once read-process-write của Kafka hoạt động thế nào?**
<details><summary>Đáp án</summary>

Producer có `transactional.id`; `initTransactions()` tăng epoch để fence producer zombie cùng id. Trong một transaction, producer ghi output và gọi `sendOffsetsToTransaction(offsets, consumer.groupMetadata())` để offset (vốn là message trong `__consumer_offsets`) nằm cùng transaction. Commit thì coordinator ghi marker vào các partition; consumer `read_committed` chỉ đọc tới LSO và bỏ qua dữ liệu đã abort.

Với EOS v2 (KIP-447), generation của consumer group trong `groupMetadata` giúp fence consumer đã bị đá khỏi group. Spring: `spring.kafka.producer.transaction-id-prefix`, container tự quản transaction.

Điểm cộng: chủ động nói giới hạn: side effect ra DB/HTTP không nằm trong transaction, cần idempotency.

</details>

**Q8. Blocking retry và retry topic ảnh hưởng thứ tự message như thế nào?**
<details><summary>Đáp án</summary>

Blocking retry (seek lại record lỗi và chờ backoff) giữ thứ tự nhưng chặn cả partition, kể cả các key không liên quan. Retry topic không chặn, nhưng message lỗi bị chuyển đi nên các message sau cùng key được xử lý trước nó, tức là đảo thứ tự theo key.

Giữ được cả hai bằng cách park theo key: key đang có message trong đường retry thì mọi message mới của key đó cũng phải vào retry phía sau, retry xử lý tuần tự; hoặc dùng Parallel Consumer với ordering theo key.

Điểm cộng: biết thiết kế retry topic của Uber chủ động chấp nhận đánh đổi thứ tự, và biết đưa lỗi vĩnh viễn thẳng vào DLT.

</details>

**Q9. Bạn thiết kế request-reply qua Kafka như thế nào?**
<details><summary>Đáp án</summary>

Request mang correlation id và reply-to (topic hoặc partition riêng cho instance). Phía gửi lưu `CompletableFuture` trong `ConcurrentHashMap` theo correlation id, `orTimeout`, và remove trong `whenComplete` để dọn ở mọi kết cục. Listener reply tra map và `complete`. Controller trả về `CompletableFuture` để không giữ thread. Hoặc dùng `ReplyingKafkaTemplate` + `@SendTo`.

Vì timeout không có nghĩa là bên kia chưa xử lý, request cần idempotency key, có endpoint tra trạng thái và có đối soát.

Điểm cộng: nói khi nào không nên dùng (đường đi tương tác cần độ trễ thấp thì dùng HTTP/gRPC).

</details>

### Senior

**Q10. 9 giờ sáng, cảnh báo lag của topic `orders` bắn. Bảng `kafka-consumer-groups` cho thấy lag chỉ tăng ở partition 5, các partition khác gần 0. Bạn làm gì?**
<details><summary>Đáp án</summary>

Lag dồn vào một partition loại trừ nguyên nhân "consumer nói chung chậm" hay "tải chung tăng". Còn ba giả thuyết chính:

1. **Hot partition**: một key chiếm phần lớn traffic (mã chứng khoán nóng lúc mở cửa). Kiểm tra tốc độ tăng LEO của partition 5 so với các partition khác, và lấy mẫu key trong partition đó.
2. **Poison pill / blocking retry**: log consumer có lặp lại cùng một exception cho cùng offset không? Offset có đứng yên không (Burrow sẽ báo STALL)?
3. **Instance cụ thể bị ốm**: consumer đang giữ partition 5 (cột CONSUMER-ID, HOST) có GC dài, CPU throttling, node xấu không?

Xử lý tương ứng: với poison pill thì đưa vào DLT (sửa cấu hình phân loại exception để lỗi vĩnh viễn không retry), replay sau. Với instance ốm thì restart hoặc dời pod. Với hot partition: ngắn hạn tối ưu xử lý cho key đó, dài hạn tách topic cho key nóng hoặc salting nếu nghiệp vụ chấp nhận thứ tự hẹp hơn. Thêm consumer không giúp, tăng partition cũng không giúp cho một key duy nhất.

Điểm cộng: trình bày như quy trình loại trừ có dữ liệu, không nhảy ngay tới "scale thêm pod".

</details>

**Q11. Mỗi lần rolling deploy service consumer trên Kubernetes (8 pod), lag tăng vọt khoảng 10 phút và có message bị xử lý trùng. Phân tích và đề xuất.**
<details><summary>Đáp án</summary>

Mỗi pod dừng gửi LeaveGroup và mỗi pod mới JoinGroup, tức khoảng 16 rebalance. Với eager assignor, mỗi lần cả group dừng đọc. Message trùng do consumer đang xử lý dở lô thì partition bị thu hồi, offset chưa commit, consumer mới đọc lại.

Đề xuất:
- Chuyển sang `CooperativeStickyAssignor` (rolling hai bước nếu đang dùng eager) để rebalance không dừng cả group.
- Static membership: StatefulSet + `group.instance.id=${HOSTNAME}`, `session.timeout.ms` lớn hơn thời gian restart pod.
- Graceful shutdown: để container dừng sạch, commit offset trước khi pod bị kill (`terminationGracePeriodSeconds` đủ dài, Spring Kafka dừng container khi context đóng).
- Giảm `max.poll.records` để lô dở dang khi rebalance nhỏ.
- Nếu lên Kafka 4.0: cân nhắc `group.protocol=consumer` (KIP-848).
- Và dù sao consumer vẫn phải idempotent.

Điểm cộng: chỉ ra rằng static membership không có tác dụng với Deployment vì tên pod thay đổi.

</details>

**Q12. Service gọi request-reply qua Kafka bị OOM sau khoảng 3 tuần chạy, heap dump cho thấy một `HashMap` khổng lồ chứa response. Nguyên nhân và cách sửa?**
<details><summary>Đáp án</summary>

Nguyên nhân gần như chắc chắn: entry trong map không được xóa khi timeout (và có thể cả khi thành công). Reply đến muộn sau timeout vẫn được put vào map mà không ai lấy ra. Lượng rò tăng mạnh khi hệ thống chậm (nhiều timeout), nên OOM hay xảy ra đúng lúc tải cao. `HashMap` còn không thread-safe.

Sửa: `ConcurrentHashMap<String, CompletableFuture<Reply>>`, đăng ký future trước khi gửi, `orTimeout(...)` và `whenComplete(... remove ...)`; listener reply chỉ `complete` future nếu còn tồn tại, reply muộn thì bỏ qua và đếm metric. Bỏ busy-wait `sleep`. Hoặc chuyển sang `ReplyingKafkaTemplate`. Kiểm tra thêm: các instance có dùng chung group trên topic reply không (nguyên nhân gây timeout hàng loạt).

Điểm cộng: nói tới vấn đề nghiệp vụ "timeout nhưng đã xử lý" và idempotency key.

</details>

**Q13. Một consumer dùng `isolation.level=read_committed` báo lag tăng, nhưng CPU gần như 0 và không có lỗi. Consumer `read_uncommitted` trên cùng topic thì không lag. Vì sao?**
<details><summary>Đáp án</summary>

Consumer `read_committed` chỉ đọc tới LSO, tức offset của message đầu tiên thuộc transaction còn mở sớm nhất. Nếu một producer transactional mở transaction rồi treo (bị pause, bị kẹt khi xử lý, bị kill mà không abort), LSO đứng yên, mọi dữ liệu sau đó (kể cả từ producer khác) bị giữ lại. Consumer không có gì để đọc nên CPU 0, trong khi lag tính theo LEO vẫn tăng.

Xác minh: so LSO và LEO của partition (công cụ admin, hoặc `kafka-transactions.sh` để liệt kê transaction đang mở và có thể abort transaction treo). Transaction sẽ tự abort khi hết `transaction.timeout.ms`.

Phòng tránh: transaction ngắn (không gọi I/O chậm bên trong), `transaction.timeout.ms` hợp lý, giám sát khoảng cách LEO−LSO.

Điểm cộng: giải thích được vì sao chính dữ liệu không transactional cũng bị giữ lại.

</details>

**Q14. Sau khi đội khác deploy producer mới, consumer của bạn không có exception nào nhưng bắt đầu ghi giá và khối lượng sai vào DB. Bạn nghi gì?**
<details><summary>Đáp án</summary>

Nghi ngay serializer nhị phân định danh field theo vị trí (ví dụ Protostuff runtime không có `@Tag`, hoặc định dạng tự chế ghi field theo thứ tự): producer chèn hoặc xóa một field ở giữa class, các field phía sau bị dịch số hiệu, consumer cũ gán giá trị vào nhầm field cùng kiểu nên không ném exception.

Xử lý tức thời: dừng consumer (hoặc rollback producer), xác định khoảng offset bị ảnh hưởng, sửa dữ liệu bằng cách replay sau khi đồng bộ class. Lâu dài: chuyển sang Avro hoặc Protobuf có số hiệu field cố định, quản lý bằng Schema Registry với compatibility FULL hoặc BACKWARD và kiểm tra trong CI; nếu buộc giữ Protostuff thì bắt buộc `@Tag` cho mọi field và không tái sử dụng số.

Điểm cộng: nhấn mạnh lỗi im lặng nguy hiểm hơn lỗi ồn ào, và nêu được cách xác định phạm vi dữ liệu bị hỏng.

</details>

**Q15. Thiết kế Kafka cho một hệ thống thanh toán yêu cầu không mất giao dịch đã xác nhận, chịu được mất một AZ, và có DR sang vùng khác.**
<details><summary>Đáp án</summary>

Trong vùng chính: cụm trải 3 AZ, `broker.rack` theo AZ, RF=3, `min.insync.replicas=2`, producer `acks=all` + idempotence, `unclean.leader.election.enable=false`. Mất một AZ: mỗi partition còn 2 replica, vẫn ghi được và không mất dữ liệu đã xác nhận. KRaft controller 3 node ở 3 AZ. Consumer dùng `client.rack` để đọc follower cùng AZ giảm chi phí.

DR sang vùng khác: MirrorMaker 2 (bất đồng bộ) với checkpoint và đồng bộ offset của group. Nói rõ RPO > 0: giao dịch đã xác nhận ở vùng chính nhưng chưa mirror sẽ chưa có ở DR. Để không "mất" về mặt nghiệp vụ, nguồn sự thật của giao dịch là database (với outbox), có thể phát lại sau; consumer ở DR phải idempotent vì offset dịch theo checkpoint có thể làm xử lý trùng. Có runbook failover/failback và diễn tập định kỳ.

Capacity: tính throughput × retention × RF cộng headroom; cân nhắc tiered storage cho retention dài.

Điểm cộng: phân biệt rõ đảm bảo trong vùng (đồng bộ) và giữa vùng (bất đồng bộ), và không hứa RPO = 0 với MirrorMaker.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **"Lag tăng thì thêm consumer."**
   - (a) Sai: scale consumer lên 30 pod cho topic 12 partition.
   - (b) Vì sao sai: mỗi partition chỉ có một consumer trong group; consumer thứ 13 trở đi ngồi không, và lag do hot partition hay poison pill thì thêm consumer không giải quyết gì.
   - (c) Đúng: chẩn đoán trước (lag ở mọi partition hay vài partition, produce rate, downstream, rebalance, GC), rồi chọn cách xử lý tương ứng.

2. **"Consumer bị đá khỏi group thì tăng `session.timeout.ms`."**
   - (a) Sai: tăng session timeout lên 10 phút để hết rebalance.
   - (b) Vì sao sai: xử lý lâu vi phạm `max.poll.interval.ms`, không phải session timeout; heartbeat thread vẫn chạy đều. Tăng session timeout chỉ làm phát hiện consumer chết chậm đi.
   - (c) Đúng: giảm `max.poll.records`, đặt timeout cho lời gọi ra ngoài, chỉ tăng `max.poll.interval.ms` khi đã hiểu thời gian xử lý tệ nhất.

3. **Static membership với Deployment.**
   - (a) Sai: đặt `group.instance.id=${HOSTNAME}` trên pod của Deployment.
   - (b) Vì sao sai: tên pod mới khác tên pod cũ, nên không ai "quay lại" với id cũ; id cũ chiếm chỗ tới hết session timeout, partition của nó đứng yên.
   - (c) Đúng: dùng StatefulSet hoặc cơ chế gán id ổn định, và đặt session timeout lớn hơn thời gian restart.

4. **"Dùng `@RetryableTopic` là an toàn cho mọi luồng."**
   - (a) Sai: dùng retry topic cho sự kiện sổ cái cần đúng thứ tự.
   - (b) Vì sao sai: message lỗi bị chuyển đi, message sau cùng key được xử lý trước, gây sai trạng thái.
   - (c) Đúng: dùng retry topic cho luồng chịu được đảo thứ tự; luồng cần thứ tự thì blocking retry có giới hạn, park theo key, hoặc Parallel Consumer.

5. **"Uber giữ thứ tự khi retry."**
   - (a) Sai: trích dẫn bài retry/DLQ của Uber như một giải pháp giữ thứ tự.
   - (b) Vì sao sai: bài viết nói rõ ứng dụng phải chấp nhận xử lý sự kiện không đúng thứ tự.
   - (c) Đúng: trích Uber cho retry nhiều cấp + DLQ, và trích pattern "Maintain order of redirected events" của Confluent (hoặc Parallel Consumer) cho bài toán giữ thứ tự.

6. **"Bật exactly-once rồi thì ghi DB cũng exactly-once."**
   - (a) Sai: listener ghi DB rồi gửi Kafka trong transaction Kafka và coi như xong.
   - (b) Vì sao sai: transaction Kafka chỉ bao dữ liệu ghi vào Kafka; abort rồi xử lý lại thì DB đã ghi lần một.
   - (c) Đúng: idempotent consumer cho side effect ngoài Kafka, hoặc lưu offset trong DB cùng transaction.

7. **Busy-wait và map không dọn trong request-reply.**
   - (a) Sai: vòng `Thread.sleep(100)` chờ response trong `HashMap`.
   - (b) Vì sao sai: cạn thread pool, map không thread-safe, reply muộn sau timeout nằm mãi trong map gây rò bộ nhớ.
   - (c) Đúng: `ConcurrentHashMap<String, CompletableFuture>` + `orTimeout` + remove ở mọi kết cục, hoặc `ReplyingKafkaTemplate`.

8. **"Timeout nghĩa là request thất bại, cho người dùng thử lại."**
   - (a) Sai: trả lỗi và để người dùng bấm lại mà không có idempotency.
   - (b) Vì sao sai: phía xử lý có thể đã làm xong (giữ tiền, đặt lệnh); thử lại sẽ làm hai lần.
   - (c) Đúng: idempotency key, endpoint tra trạng thái, đối soát định kỳ, và phía xử lý bỏ request quá deadline.

9. **Nhầm chiều BACKWARD/FORWARD.**
   - (a) Sai: "BACKWARD nghĩa là producer mới vẫn tương thích với consumer cũ, nên deploy producer trước."
   - (b) Vì sao sai: BACKWARD là consumer (schema) mới đọc được dữ liệu cũ; deploy producer trước có thể làm consumer cũ không đọc được dữ liệu mới.
   - (c) Đúng: BACKWARD thì consumer trước, FORWARD thì producer trước, FULL thì thứ tự nào cũng được.

10. **Ghi delta vào compacted topic.**
    - (a) Sai: ghi event "giá trần +5%" vào topic compacted dùng để dựng cache.
    - (b) Vì sao sai: compaction chỉ giữ bản cuối của key, các delta trước đó bị xóa, cache dựng lại sẽ sai.
    - (c) Đúng: ghi state đầy đủ của entity vào compacted topic; event delta để ở topic khác (retention theo thời gian).

11. **`min.insync.replicas=1` với `acks=all`.**
    - (a) Sai: "acks=all là đủ an toàn."
    - (b) Vì sao sai: nếu ISR co lại chỉ còn leader, `acks=all` chỉ chờ một bản; leader chết là mất dữ liệu đã xác nhận.
    - (c) Đúng: RF=3, `min.insync.replicas=2`, `acks=all`, unclean leader election tắt.

12. **Follow-up: "MirrorMaker 2 có đảm bảo không mất dữ liệu khi failover không?"**
    - (a) Sai: "Có, vì dữ liệu được nhân bản sang DC khác."
    - (b) Vì sao sai: nhân bản bất đồng bộ; dữ liệu chưa kịp mirror sẽ không có ở cụm DR, và offset được dịch theo checkpoint định kỳ nên có thể xử lý trùng.
    - (c) Đúng: RPO > 0, consumer idempotent, nguồn sự thật có thể phát lại (DB + outbox), runbook failover và diễn tập.

13. **Follow-up: "Sao không đặt `max.poll.interval.ms` thật lớn cho chắc?"**
    - (a) Sai: đặt 1 giờ để không bao giờ bị đá.
    - (b) Vì sao sai: consumer treo thật (deadlock, socket không timeout) sẽ giữ partition 1 giờ mà không ai thay.
    - (c) Đúng: giữ giới hạn hợp lý, làm vòng poll ngắn bằng `max.poll.records` và timeout; việc dài vài phút thì dùng work queue thay vì consumer group.

---

## Bài tập thực hành

1. **Đo và cảnh báo lag**: chạy Kafka (KRaft) bằng Docker Compose, tạo topic 6 partition. Viết producer 2.000 msg/s và consumer cố tình chậm (`Thread.sleep(5)` mỗi record). Quan sát lag bằng `kafka-consumer-groups.sh`, viết `LagInspector` bằng `AdminClient`, expose thành metric, và thêm metric "tuổi message" từ `record.timestamp()`. So sánh hai cách cảnh báo.

2. **Tái hiện rebalance storm**: đặt `max.poll.records=500`, `max.poll.interval.ms=30000`, listener sleep 100 ms mỗi record. Quan sát log `CommitFailedException` và rebalance lặp lại, đếm số lần một record được xử lý. Sửa bằng cách giảm `max.poll.records`, so sánh.

3. **Cooperative + static membership**: chạy 3 instance, đo thời gian không có consumer đọc partition khi restart một instance, lần lượt với `RangeAssignor`, `CooperativeStickyAssignor`, và cooperative + `group.instance.id` cố định. Nếu có Kafka 4.x, thử thêm `group.protocol=consumer`.

4. **Thứ tự khi retry**: topic `account-events` với các sự kiện Deposited/Withdrawn, giả lập lỗi tạm thời ngẫu nhiên 5%. Chạy với `@RetryableTopic` và kiểm chứng có số dư sai do đảo thứ tự. Sau đó cài đặt pattern park theo key (Phần 4.4) và kiểm chứng số dư cuối đúng.

5. **Exactly-once**: pipeline `raw-trades` → `enriched-trades` với `transaction-id-prefix`. Kill -9 process giữa chừng nhiều lần; đếm trùng ở consumer `read_uncommitted` và `read_committed` phía hạ nguồn. Thêm một lệnh ghi DB trong listener và chứng minh DB vẫn bị ghi trùng.

6. **Request-reply và schema**: viết `RiskClient` theo cách ngây thơ, chạy load test với phía xử lý chậm ngẫu nhiên, theo dõi kích thước map và thread pool; sửa bằng `CompletableFuture` và `ReplyingKafkaTemplate`. Phần thêm: dựng Schema Registry, đăng ký schema Avro v1, thử đăng ký v2 thêm field không có default dưới chế độ BACKWARD và xem registry từ chối.

---

## Tài liệu tham khảo

- Bài nền tảng của bộ tài liệu này: [09.2. Messaging & Distributed Transaction](../09-microservices/02-messaging-distributed-transaction.md)
- Bài liên quan: [15.4. Work queue và head-of-line blocking](04-work-queue-va-head-of-line-blocking.md)
- Apache Kafka documentation: https://kafka.apache.org/documentation/
- Apache Kafka — Consumer Rebalance Protocol (KIP-848): https://kafka.apache.org/40/operations/consumer-rebalance-protocol/
- Apache Kafka 4.0.0 Release Announcement: https://kafka.apache.org/blog/2025/03/18/apache-kafka-4.0.0-release-announcement/
- Apache Kafka 3.9.0 Release Announcement (tiered storage production-ready): https://kafka.apache.org/blog/2024/11/06/apache-kafka-3.9.0-release-announcement/
- Kafka Improvement Proposals (KIP-345, KIP-392, KIP-405, KIP-429, KIP-447, KIP-500, KIP-848...): https://cwiki.apache.org/confluence/display/KAFKA/Kafka+Improvement+Proposals
- Spring for Apache Kafka reference (error handling, transactions, `ReplyingKafkaTemplate`): https://docs.spring.io/spring-kafka/reference/
- LinkedIn Burrow: https://github.com/linkedin/Burrow
- LinkedIn Cruise Control: https://github.com/linkedin/cruise-control
- Uber — Building Reliable Reprocessing and Dead Letter Queues with Apache Kafka: https://www.uber.com/US/en/blog/reliable-reprocessing/
- Uber — uReplicator: https://www.uber.com/blog/ureplicator-apache-kafka-replicator/ và https://github.com/uber/uReplicator
- Uber — Enabling Seamless Kafka Async Queuing with Consumer Proxy: https://eng.uber.com/kafka-async-queuing-with-consumer-proxy
- Uber — Kafka đa vùng (disaster recovery): https://www.uber.com/blog/kafka/
- Confluent — Error Handling Patterns for Apache Kafka Applications: https://www.confluent.io/blog/error-handling-patterns-in-kafka/
- Confluent — How to choose the number of topics/partitions in a Kafka cluster: https://www.confluent.io/blog/how-choose-number-topics-partitions-kafka-cluster/
- Confluent Schema Registry — Schema evolution and compatibility: https://docs.confluent.io/platform/current/schema-registry/fundamentals/schema-evolution.html
- Confluent Parallel Consumer: https://github.com/confluentinc/parallel-consumer
- Cloudflare — Using Apache Kafka to process 1 trillion inter-service messages: https://blog.cloudflare.com/using-apache-kafka-to-process-1-trillion-messages/
- InfoQ — Netflix Keystone data pipeline: https://www.infoq.com/news/2016/03/netflix-keystone-data-pipeline
- Protostuff: https://protostuff.github.io/
- Confluent.Kafka (.NET client): https://github.com/confluentinc/confluent-kafka-dotnet
