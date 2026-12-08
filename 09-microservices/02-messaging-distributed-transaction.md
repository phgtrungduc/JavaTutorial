# 09.2. Messaging & Distributed Transaction

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi, đặc biệt Kafka, Saga, Outbox) — Thời gian ôn đề xuất: 8–10 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Vì sao dùng message broker](#phần-1-vì-sao-dùng-message-broker)
- [Phần 2: Kafka chuyên sâu](#phần-2-kafka-chuyên-sâu)
- [Phần 3: Delivery semantics](#phần-3-delivery-semantics)
- [Phần 4: RabbitMQ và so sánh với Kafka](#phần-4-rabbitmq-và-so-sánh-với-kafka)
- [Phần 5: Spring Kafka](#phần-5-spring-kafka)
- [Phần 6: Idempotent consumer & Inbox pattern](#phần-6-idempotent-consumer--inbox-pattern)
- [Phần 7: Distributed transaction — vì sao tránh 2PC](#phần-7-distributed-transaction--vì-sao-tránh-2pc)
- [Phần 8: Saga pattern](#phần-8-saga-pattern)
- [Phần 9: Transactional Outbox & CDC (Debezium)](#phần-9-transactional-outbox--cdc-debezium)
- [Phần 10: Eventual consistency, CQRS & Event Sourcing](#phần-10-eventual-consistency-cqrs--event-sourcing)
- [Phần 11: Distributed lock — Redis/Redisson, ShedLock](#phần-11-distributed-lock--redisredisson-shedlock)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Giải thích được topic, partition, offset, segment, retention, log compaction của Kafka bằng ví dụ cụ thể.
- [ ] Giải thích được consumer group, quan hệ giữa số partition và số consumer, rebalancing (eager và cooperative) và static membership.
- [ ] Hiểu vì sao Kafka chỉ đảm bảo thứ tự trong một partition, và biết cách chọn partition key đúng.
- [ ] Giải thích được replication factor, leader/follower, ISR, `min.insync.replicas`, `acks=0/1/all` và unclean leader election.
- [ ] Giải thích được idempotent producer (PID + sequence number), transactional producer và `isolation.level=read_committed`.
- [ ] Phân biệt được at-most-once, at-least-once, exactly-once, và nói được giới hạn thực tế của exactly-once.
- [ ] Biết các cách commit offset: auto commit, manual commit, và các `AckMode` trong Spring Kafka.
- [ ] Giải thích được mô hình RabbitMQ: exchange (direct, topic, fanout, headers), queue, binding, ack, DLX; và biết khi nào chọn RabbitMQ thay vì Kafka.
- [ ] Dùng được `@KafkaListener`, `DefaultErrorHandler`, `DeadLetterPublishingRecoverer`, `@RetryableTopic`, và biết đánh đổi giữa retry blocking và non-blocking.
- [ ] Thiết kế được một idempotent consumer, và hiểu Inbox pattern.
- [ ] Giải thích được vì sao tránh 2PC/XA trong microservices.
- [ ] Phân biệt được Saga choreography và orchestration; giải thích compensating transaction, semantic lock, pivot transaction.
- [ ] Giải thích được dual-write problem và cách Transactional Outbox giải quyết nó; so sánh polling publisher với CDC (Debezium).
- [ ] Hiểu eventual consistency và các cách xử lý trải nghiệm người dùng khi dữ liệu chưa kịp đồng bộ.
- [ ] Giải thích được CQRS, Event Sourcing, snapshot, projection; và khi nào không nên dùng chúng.
- [ ] Giải thích được distributed lock bằng Redis `SET NX PX`, Redisson (watchdog), fencing token, và ShedLock cho `@Scheduled`.

---

## Phần 1: Vì sao dùng message broker

### 1.1. Bài toán: gọi trực tiếp làm các service dính chặt vào nhau

Xét luồng đặt hàng. Sau khi lưu đơn, `order-service` cần: gửi email xác nhận, cập nhật chỉ mục tìm kiếm, ghi dữ liệu cho bộ phận phân tích, báo cho kho chuẩn bị hàng. Nếu gọi HTTP trực tiếp:

```java
public Order placeOrder(PlaceOrderCommand cmd) {
    Order order = orderRepository.save(Order.create(cmd));
    emailClient.sendConfirmation(order);      // email-service chết → đặt hàng lỗi?
    searchClient.index(order);                // search chậm 5 giây → khách chờ 5 giây
    analyticsClient.track(order);             // thêm team mới → phải sửa order-service
    warehouseClient.prepare(order);
    return order;
}
```

Ba vấn đề hiện ra ngay:
1. `order-service` phải **biết** tất cả những ai quan tâm tới đơn hàng. Mỗi khi có thêm một team muốn nghe sự kiện "có đơn mới", team order phải sửa code.
2. Nếu bất kỳ service nào chết hoặc chậm, việc đặt hàng bị ảnh hưởng theo.
3. Ngày khuyến mãi, lượng đơn tăng 20 lần, và tất cả các service phía sau phải chịu đỉnh tải đó cùng lúc.

### 1.2. Ý tưởng: gửi thông điệp qua một "bưu điện" trung gian

**Message broker** (Kafka, RabbitMQ...) là một hệ thống trung gian nhận và giữ thông điệp. `order-service` chỉ cần phát một thông điệp "đơn 123 đã được đặt" lên broker rồi trả lời khách ngay. Ai quan tâm thì tự đăng ký nhận.

> 💡 **Hình dung đời thường**: broker giống **bảng tin của một tòa chung cư** kết hợp với bưu điện. Ban quản lý (producer) dán thông báo lên bảng, không cần biết ai sẽ đọc. Cư dân (consumer) đi qua thì đọc, người đi vắng về sau vẫn đọc được vì thông báo vẫn còn đó.

Những lợi ích cụ thể, đối chiếu với ba vấn đề ở trên:
- **Decoupling** (tách rời): producer không cần biết consumer là ai, có bao nhiêu. Thêm `analytics-service` chỉ cần nó tự đăng ký nhận, không sửa `order-service`.
- **Temporal decoupling** (tách rời về thời gian): consumer chết thì message vẫn được broker giữ lại; consumer sống lại sẽ xử lý tiếp.
- **Load leveling / buffering** (san tải): broker hấp thụ đỉnh tải; consumer xử lý theo tốc độ của mình thay vì bị dội cùng lúc.
- **Fan-out**: một event có nhiều consumer cùng nhận (gửi email, cập nhật search index, analytics).
- **Async processing** (xử lý bất đồng bộ): trả response nhanh cho người dùng, phần xử lý nặng chạy nền.

### 1.3. Các loại thông điệp

Không phải message nào cũng giống nhau. Phân biệt rõ giúp bạn thiết kế đúng:

- **Command** (lệnh): yêu cầu một service cụ thể **làm** việc gì đó. Có đúng một người nhận, đặt tên ở thể mệnh lệnh, ví dụ `ReserveInventory`. Người gửi mong đợi việc đó được thực hiện.
- **Event** (sự kiện): thông báo một việc **đã xảy ra**, đặt tên ở thì quá khứ, ví dụ `OrderPlaced`. Có thể có nhiều người nghe, hoặc không ai nghe; người phát không quan tâm.
- **Document/Query**: thông điệp chủ yếu mang dữ liệu.

Event lại có hai kiểu thiết kế:
- **Event notification** (sự kiện thông báo): chỉ mang id, ví dụ `{"orderId": 123}`. Consumer muốn chi tiết phải gọi lại `order-service`. Message nhỏ, nhưng tạo lại coupling đồng bộ.
- **Event-carried state transfer** (sự kiện mang trạng thái): mang đủ dữ liệu cần thiết (khách hàng, sản phẩm, tổng tiền). Consumer không cần gọi lại, có thể tự lưu bản sao dữ liệu. Message lớn hơn, và schema của event trở thành contract cần quản lý.

**Khi phỏng vấn, trả lời gọn như sau:** *"Message broker giúp tách rời producer và consumer cả về danh tính lẫn thời gian: producer không cần biết ai nghe, consumer chết thì message vẫn được giữ. Nó còn san đỉnh tải và cho phép fan-out một event tới nhiều consumer. Tôi phân biệt command, là yêu cầu một service làm việc gì, với event, là thông báo điều đã xảy ra. Với event, tôi chọn giữa chỉ gửi id hoặc gửi kèm đủ trạng thái tùy việc có muốn consumer gọi ngược lại hay không."*

---

## Phần 2: Kafka chuyên sâu

> Kafka là chủ đề được hỏi sâu nhất trong file này. Hãy nắm chắc partition, consumer group, acks và ISR, vì gần như mọi câu hỏi Kafka đều quay về mấy khái niệm đó.

### 2.1. Mô hình dữ liệu: Kafka là một "cuốn sổ ghi chép" chỉ ghi thêm

**Bài toán.** Với hàng đợi truyền thống, message bị xóa ngay khi có người đọc. Điều đó gây khó khăn khi: (a) có nhiều hệ thống cùng muốn đọc một luồng sự kiện, (b) muốn đọc lại sự kiện cũ sau khi sửa lỗi, (c) cần throughput cực cao.

**Ý tưởng.** Kafka được mô tả là một **distributed, partitioned, replicated commit log**, nghĩa là một **log** (cuốn sổ ghi tuần tự, chỉ được ghi thêm vào cuối) được **chia nhỏ** (partitioned) và **sao chép** (replicated) trên nhiều máy. Đọc không làm mất dữ liệu; mỗi người đọc tự nhớ mình đã đọc tới dòng nào.

```
Topic "orders" (3 partitions, replication factor 3)

Partition 0: [0][1][2][3][4][5] ──▶ ghi nối tiếp (append-only)
Partition 1: [0][1][2][3]
Partition 2: [0][1][2][3][4]
                         ▲
                     offset: vị trí của record trong partition
```

Giải thích từng khái niệm theo sơ đồ:
- **Topic**: tên của một luồng message logic, ví dụ `orders`. Giống như tên một cuốn sổ.
- **Partition**: topic được chia thành nhiều partition, ở đây là 3. Mỗi partition là một log riêng, chỉ ghi thêm vào cuối. Partition là **đơn vị song song** (mỗi partition có thể được đọc bởi một consumer khác nhau) và là **đơn vị đảm bảo thứ tự**. Trên đĩa, mỗi partition được lưu thành nhiều file **segment** (`.log`, `.index`, `.timeindex`), giúp xóa dữ liệu cũ bằng cách xóa cả file segment.
- **Offset**: số thứ tự tăng dần của một record **bên trong một partition**. Offset 3 của partition 0 và offset 3 của partition 1 là hai record hoàn toàn khác nhau; offset không có ý nghĩa xuyên partition.
- **Record**: một message, gồm key (không bắt buộc), value, headers và timestamp.

**Retention** (thời gian lưu giữ): message **không bị xóa khi được đọc**. Kafka xóa theo thời gian (`retention.ms`, mặc định 7 ngày) hoặc theo dung lượng (`retention.bytes`). Đây là khác biệt cốt lõi so với hàng đợi truyền thống: một consumer mới có thể đọc lại dữ liệu 7 ngày qua.

**Log compaction** (`cleanup.policy=compact`): thay vì xóa theo thời gian, Kafka giữ lại **record mới nhất cho mỗi key**. Gửi một record có value `null` (gọi là **tombstone**, "bia mộ") để đánh dấu xóa một key. Dùng cho những topic lưu "trạng thái mới nhất", ví dụ topic nội bộ `__consumer_offsets` của Kafka chỉ cần offset mới nhất của mỗi consumer group.

Vì sao Kafka nhanh? Nhờ **ghi tuần tự** lên đĩa (nhanh hơn ghi ngẫu nhiên rất nhiều), tận dụng **page cache** của hệ điều hành, **zero-copy** (dùng `sendfile` để chuyển dữ liệu từ đĩa ra network mà không copy qua bộ nhớ ứng dụng), gom **batch** và **nén**.

**Metadata của cluster**: Kafka truyền thống dùng ZooKeeper để lưu metadata (broker nào sống, ai là leader). **KRaft** (Kafka Raft) thay thế ZooKeeper bằng cơ chế đồng thuận tích hợp sẵn, production-ready từ Kafka 3.3, và **Kafka 4.0 loại bỏ hoàn toàn ZooKeeper**.

### 2.2. Producer và partitioning: message vào partition nào?

Khi producer gửi một record, Kafka phải quyết định ghi vào partition nào:
1. **Có key**: partition = `hash(key) % numPartitions` (hàm băm murmur2). Vì cùng key luôn cho cùng giá trị băm, **cùng key luôn vào cùng partition**, và do đó **giữ được thứ tự theo key**. Ví dụ dùng `orderId` làm key thì mọi event của đơn 123 (`OrderPlaced`, `OrderPaid`, `OrderShipped`) nằm cùng một partition, đúng thứ tự.
2. **Không có key**: từ Kafka 2.4 dùng **sticky partitioner** (gắn cả một batch vào một partition rồi mới đổi sang partition khác, để batch to hơn và hiệu quả hơn); Kafka 3.3 cải tiến thành uniform sticky. Không còn chia round-robin từng record như các bản rất cũ.

> ⚠️ **Tăng số partition sẽ thay đổi mapping key → partition**, vì công thức chia lấy dư thay đổi. Đơn 123 trước nằm ở partition 1, sau khi tăng từ 3 lên 6 partition có thể sang partition 4. Trong giai đoạn chuyển, event cũ ở partition 1 và event mới ở partition 4 có thể được xử lý lệch thứ tự. Vì vậy nên ước lượng số partition dư ra ngay từ đầu.

**Batching** ảnh hưởng lớn tới throughput:
- `linger.ms`: thời gian producer chờ để gom thêm record vào batch. Kafka 4.0 đổi mặc định từ 0 lên 5 ms.
- `batch.size`: dung lượng tối đa của một batch.
- `compression.type`: nén batch bằng lz4, zstd, snappy...

### 2.3. Consumer group: chia việc giữa nhiều consumer

**Bài toán.** Topic `orders` nhận 10.000 message mỗi giây, một consumer xử lý không kịp. Làm sao chia việc cho nhiều consumer mà không ai xử lý trùng, và vẫn giữ thứ tự?

**Consumer group** là một nhóm consumer cùng `group.id`, cùng nhau đọc một topic. Quy tắc vàng: **trong một group, mỗi partition chỉ được gán cho đúng một consumer**.

```
Topic orders: P0  P1  P2  P3

Group "billing" (2 consumer):     C1 ← P0,P1    C2 ← P2,P3
Group "shipping" (4 consumer):    C1←P0 C2←P1 C3←P2 C4←P3
Group "audit" (5 consumer):       4 consumer có partition, 1 consumer NGỒI KHÔNG
```

Đọc sơ đồ:
1. Group `billing` có 2 consumer cho 4 partition, nên mỗi consumer nhận 2 partition.
2. Group `shipping` có 4 consumer, mỗi consumer một partition, song song tối đa.
3. Group `audit` có 5 consumer nhưng chỉ có 4 partition. Vì một partition không thể chia cho hai consumer trong cùng group, consumer thứ 5 **ngồi không**. Do đó **số consumer hữu ích tối đa bằng số partition**.
4. Ba group trên đọc **độc lập** với nhau: mỗi group có offset riêng, cùng một message được cả `billing`, `shipping` và `audit` nhận. Đây là cách Kafka làm pub/sub.

Vì một partition chỉ có một consumer trong group, các record trong partition đó được xử lý tuần tự, nên thứ tự được giữ. Đó là lý do quy tắc vàng tồn tại.

Các chi tiết khác:
- Offset mà group đã xử lý xong (**committed offset**) được lưu trong topic nội bộ `__consumer_offsets`.
- `auto.offset.reset` có giá trị `earliest` (đọc từ đầu) hoặc `latest` (mặc định, chỉ đọc message mới). Nó **chỉ áp dụng khi group chưa có offset đã commit**, hoặc offset đã commit không còn hợp lệ (dữ liệu đã bị xóa theo retention). Nhiều người tưởng đặt `earliest` thì mỗi lần restart đọc lại từ đầu; không phải vậy.

**Consumer lag** = log end offset (offset mới nhất trong partition) − committed offset. Đây là **metric quan trọng nhất** để giám sát consumer: lag tăng liên tục nghĩa là consumer xử lý không kịp tốc độ ghi.

> 💡 **Hình dung đời thường**: một topic có 4 partition giống **4 băng chuyền** trong nhà máy. Một nhóm công nhân (consumer group) chia nhau đứng các băng chuyền, mỗi băng chuyền chỉ một người đứng để hàng không bị lấy trùng. Nhóm có 5 người thì một người không có băng chuyền nào. Một nhóm khác (group khác) có bản sao riêng của 4 băng chuyền đó và làm việc riêng.

### 2.4. Rebalancing: khi thành viên trong group thay đổi

**Rebalance** là quá trình **phân chia lại partition** giữa các consumer trong group. Nó xảy ra khi: một consumer tham gia hoặc rời group, một consumer bị coi là đã chết, hoặc số partition của topic thay đổi.

Kafka phát hiện consumer "chết" theo hai cơ chế:
1. **`session.timeout.ms`**: consumer có một thread nền gửi heartbeat định kỳ. Không nhận được heartbeat trong khoảng này (mặc định 45 giây từ Kafka 3.0) thì consumer bị coi là chết.
2. **`max.poll.interval.ms`** (mặc định 300 giây): khoảng thời gian tối đa giữa hai lần gọi `poll()`. Nếu bạn xử lý một lô message quá lâu, chưa kịp quay lại `poll()`, consumer bị **đá khỏi group** dù vẫn đang sống.

Cơ chế thứ hai gây ra một lỗi production rất hay gặp. Đi từng bước:
1. Consumer `poll()` được 500 record, mỗi record gọi một API mất 1 giây, tổng cộng 500 giây.
2. Ở giây thứ 300, vượt `max.poll.interval.ms`, consumer bị đá khỏi group.
3. Rebalance xảy ra, partition được giao cho consumer khác.
4. Vì offset của lô đó **chưa được commit**, consumer mới đọc lại từ offset cũ và **xử lý lại** các record đã xử lý.
5. Consumer cũ xử lý xong, cố commit thì bị từ chối vì không còn giữ partition. Lặp lại vòng này, hệ thống xử lý trùng liên tục mà không tiến lên.

Cách khắc phục: giảm `max.poll.records` (mỗi lần lấy ít record hơn), xử lý nhanh hơn, hoặc tăng `max.poll.interval.ms`.

**Các giao thức rebalance:**
- **Eager** (kiểu cũ, dùng `RangeAssignor`, `RoundRobinAssignor`): mọi consumer phải **thu hồi toàn bộ** partition rồi mới được gán lại. Trong lúc đó cả group ngừng xử lý ("stop the world").
- **Cooperative / incremental** (`CooperativeStickyAssignor`, Kafka 2.4+): chỉ di chuyển những partition thật sự cần chuyển; các consumer khác vẫn tiếp tục xử lý.
- **Static membership** (đặt `group.instance.id`): mỗi consumer có một danh tính cố định. Nếu consumer restart và quay lại trong thời gian session timeout, Kafka không rebalance mà giao lại đúng partition cũ. Rất hữu ích khi rolling deploy trên Kubernetes.
- **KIP-848** (giao thức consumer group thế hệ mới, việc rebalance do broker điều phối thay vì client): GA ở Kafka 4.0, bật bằng `group.protocol=consumer`.

### 2.5. Ordering guarantee: thứ tự được đảm bảo tới đâu?

1. Kafka chỉ đảm bảo thứ tự **trong một partition**. Hai record ở hai partition khác nhau không có quan hệ thứ tự nào.
2. Muốn mọi event của một đơn hàng theo đúng thứ tự: dùng `orderId` làm key.
3. Muốn thứ tự toàn cục cho cả topic thì chỉ còn cách dùng 1 partition, đồng nghĩa với không thể song song. Hiếm khi chấp nhận được.
4. Phía producer, retry có thể đảo thứ tự: batch 1 lỗi, batch 2 thành công, batch 1 retry thành công sau, nên batch 2 đứng trước batch 1. Điều này xảy ra khi `max.in.flight.requests.per.connection > 1` (cho phép nhiều request đang bay cùng lúc) **và** không bật idempotence. Với **idempotent producer**, Kafka giữ được thứ tự với tối đa 5 request in-flight.
5. Phía consumer, nếu bạn tự đẩy các record của cùng partition sang nhiều thread xử lý song song, bạn tự phá thứ tự. Nếu cần song song nhiều hơn số partition mà vẫn giữ thứ tự theo key, dùng **Confluent Parallel Consumer** (song song theo key).

### 2.6. Replication, ISR, acks: dữ liệu bền tới mức nào?

**Bài toán.** Một broker chết. Dữ liệu trên đó có mất không? Producer có biết message của mình đã được lưu an toàn chưa?

Mỗi partition có nhiều bản sao (**replica**) nằm trên các broker khác nhau. Một bản là **leader**, các bản còn lại là **follower**:

```
Partition 0: Leader trên broker 1, Follower trên broker 2, 3
Producer ──▶ Leader (broker 1) ──fetch──▶ Follower 2, Follower 3
```

Giải thích:
1. Producer ghi vào **leader**. Mặc định mọi đọc/ghi đều đi qua leader (từ Kafka 2.4, consumer có thể đọc từ follower gần nhất về mặt vị trí, gọi là rack awareness).
2. Follower liên tục kéo (fetch) dữ liệu mới từ leader để bắt kịp.
3. **ISR (In-Sync Replicas)** là tập các replica đang **bắt kịp** leader, tức là không bị tụt quá `replica.lag.time.max.ms` (mặc định 30 giây). Follower bị tụt lại sẽ bị loại khỏi ISR.
4. **High watermark**: offset lớn nhất đã được sao chép tới mọi replica trong ISR. Consumer chỉ đọc được tới high watermark, để không đọc phải dữ liệu có thể bị mất khi leader chết.

**`acks`** là cấu hình producer quyết định khi nào coi một lần ghi là thành công:
- **`acks=0`**: không chờ xác nhận gì. Nhanh nhất, nhưng có thể mất dữ liệu mà producer không hề biết.
- **`acks=1`**: leader ghi xong là xác nhận. Nếu leader chết ngay sau đó, trước khi follower kịp sao chép, dữ liệu bị mất dù producer đã nhận "thành công".
- **`acks=all`** (hoặc `-1`): chờ **mọi replica trong ISR** ghi xong. Bền nhất. **Là mặc định từ Kafka 3.0** (cùng với `enable.idempotence=true`).

**`min.insync.replicas`** (cấu hình ở broker hoặc topic): khi dùng `acks=all`, nếu ISR còn ít hơn giá trị này, producer nhận lỗi `NotEnoughReplicas` thay vì ghi vào quá ít replica. Không có nó, `acks=all` có thể bị "lừa": nếu ISR chỉ còn mỗi leader, "mọi replica trong ISR" chính là một replica.

**Cấu hình bền vững điển hình**: `replication.factor=3`, `min.insync.replicas=2`, `acks=all`. Kết quả: chịu được 1 broker chết mà vẫn ghi được, và không mất dữ liệu đã được xác nhận. Nếu 2 broker chết, producer bị từ chối ghi (ưu tiên an toàn hơn sẵn sàng).

**`unclean.leader.election.enable=false`** (mặc định): không cho một replica nằm ngoài ISR (tức là đang thiếu dữ liệu) lên làm leader. Kafka ưu tiên **consistency hơn availability**: thà partition tạm không dùng được, còn hơn bầu một leader thiếu dữ liệu làm mất message đã xác nhận.

### 2.7. Idempotent producer và transaction

**Idempotent producer** (`enable.idempotence=true`) giải quyết bài toán: producer gửi batch, broker ghi xong nhưng xác nhận bị mất trên đường về, producer retry và broker ghi thêm lần nữa, tạo bản trùng. Cơ chế:
1. Khi khởi động, broker cấp cho producer một **Producer ID (PID)**.
2. Producer gắn **sequence number** tăng dần cho mỗi batch, riêng theo từng partition.
3. Broker nhớ sequence number cuối cùng của mỗi PID trên mỗi partition. Gặp batch có sequence đã thấy, broker bỏ qua.

Kết quả: không trùng **trong một phiên producer, trên một partition**. Lưu ý giới hạn: nó **không** chống được trùng do chính ứng dụng gửi lại. Ví dụ ứng dụng restart (nhận PID mới) rồi gửi lại cùng một nghiệp vụ, Kafka coi đó là message mới.

**Transactional producer** (đặt `transactional.id`) cho phép:
1. Ghi nguyên tử vào nhiều partition, nhiều topic: hoặc tất cả hiện ra, hoặc không cái nào.
2. **Commit offset của consumer trong cùng transaction** (`sendOffsetsToTransaction`).

Hai khả năng này là nền tảng của exactly-once cho luồng **consume-transform-produce** từ Kafka sang Kafka: đọc từ topic A, biến đổi, ghi sang topic B, và commit offset của A, tất cả trong một transaction. Consumer phía sau phải đặt `isolation.level=read_committed` để không nhìn thấy message thuộc transaction đã bị hủy (abort).

**Khi phỏng vấn, trả lời gọn như sau:** *"Kafka là một commit log được chia partition và sao chép; message không bị xóa khi đọc mà theo retention, mỗi consumer group tự giữ offset. Trong một group mỗi partition chỉ có một consumer, nên số consumer hữu ích tối đa bằng số partition và thứ tự chỉ được đảm bảo trong partition; tôi dùng key nghiệp vụ như orderId để giữ thứ tự theo đối tượng. Để bền, tôi dùng replication factor 3, `min.insync.replicas=2` và `acks=all`. Idempotent producer chống trùng do retry ở tầng mạng, còn transactional producer cho exactly-once trong luồng Kafka sang Kafka. Lỗi production hay gặp là xử lý quá `max.poll.interval.ms` gây rebalance và xử lý trùng."*

---

## Phần 3: Delivery semantics

### 3.1. Bài toán: crash xảy ra đúng lúc giữa chừng

Một consumer làm hai việc với mỗi message: **xử lý** (ví dụ ghi vào DB) và **commit offset** (báo với Kafka "tôi đã xong message này"). Hai việc này không thể xảy ra cùng một lúc. Vậy nếu consumer crash ở giữa hai việc thì sao? Câu trả lời phụ thuộc vào **thứ tự** bạn làm hai việc đó, và tạo ra ba mức đảm bảo giao nhận (**delivery semantics**).

### 3.2. Ba mức đảm bảo

**At-most-once** (tối đa một lần): **commit offset trước, xử lý sau**.
1. Consumer nhận message, commit offset ngay.
2. Bắt đầu xử lý, nhưng crash giữa chừng.
3. Khi restart, consumer đọc từ offset đã commit, tức là **bỏ qua** message chưa xử lý xong. Message bị **mất**.

Chấp nhận được với dữ liệu không quan trọng, ví dụ metric hay log có thể mất vài dòng.

**At-least-once** (ít nhất một lần): **xử lý trước, commit sau**.

```
At-least-once:  poll → process (ghi DB) → [crash ở đây] → commit
                → restart, poll lại từ offset cũ → process lần 2 → DUPLICATE
```

Đọc sơ đồ: consumer đã ghi DB xong nhưng crash trước khi commit offset. Khi restart, Kafka vẫn nghĩ message đó chưa được xử lý, nên giao lại. Consumer ghi DB lần thứ hai. Không mất message, nhưng có thể **trùng**. Đây là mức phổ biến nhất trong thực tế.

**Exactly-once** (đúng một lần): mỗi message có tác dụng đúng một lần. Đạt được bằng Kafka transaction (cho luồng Kafka sang Kafka), hoặc bằng at-least-once kết hợp với **idempotent consumer** (consumer xử lý trùng mà kết quả vẫn như một lần, xem Phần 6).

| Semantics | Cách đạt được | Rủi ro |
|---|---|---|
| At-most-once | Commit offset **trước** khi xử lý | Mất message nếu crash sau commit mà chưa xử lý xong |
| At-least-once | Xử lý xong **rồi** mới commit | Trùng message nếu crash sau xử lý mà chưa kịp commit |
| Exactly-once | Kafka transaction (Kafka→Kafka) hoặc at-least-once + idempotent consumer | Phức tạp hơn, có chi phí hiệu năng |

### 3.3. Sự thật về exactly-once

Đây là điểm cần nói rõ khi phỏng vấn, vì nhiều người hiểu sai: exactly-once của Kafka chỉ áp dụng **trọn vẹn khi cả đầu vào và đầu ra đều là Kafka**, ví dụ Kafka Streams với `processing.guarantee=exactly_once_v2`. Lý do: Kafka chỉ có thể đưa vào transaction những thứ nằm trong Kafka (message ghi ra và offset).

Khi consumer có **side effect ra bên ngoài** (ghi PostgreSQL, gọi API thanh toán, gửi email), Kafka không thể bao những việc đó trong transaction của nó. Email đã gửi thì không thể "rollback". Vì vậy trong thực tế, công thức là:

**at-least-once + idempotent consumer = effectively-once** (hiệu quả như đúng một lần).

**Khi phỏng vấn, trả lời gọn như sau:** *"Commit offset trước rồi mới xử lý là at-most-once, có thể mất message; xử lý xong rồi mới commit là at-least-once, có thể trùng. Exactly-once của Kafka chỉ trọn vẹn khi cả đầu vào và đầu ra đều là Kafka, nhờ transaction gom message ghi ra và offset. Khi có side effect ra ngoài như ghi DB hay gọi API, tôi dùng at-least-once cộng idempotent consumer, gọi là effectively-once. Vì vậy với tôi, consumer luôn phải được thiết kế để xử lý trùng an toàn."*

---

## Phần 4: RabbitMQ và so sánh với Kafka

### 4.1. Mô hình RabbitMQ (AMQP 0-9-1)

**RabbitMQ** là một message broker "truyền thống" theo giao thức AMQP. Khác với Kafka (một log mà consumer tự đọc theo offset), RabbitMQ là **hàng đợi**: broker chủ động **đẩy** message tới consumer, và message bị **xóa khỏi queue khi consumer xác nhận (ack)**.

Điểm đặc trưng nhất: producer **không gửi thẳng vào queue**. Producer gửi vào một **exchange** (trạm phân loại), và exchange quyết định chuyển message tới queue nào dựa vào loại exchange và các **binding** (quy tắc nối exchange với queue).

```
Producer ──▶ Exchange ──(binding, routing key)──▶ Queue ──▶ Consumer
```

Đi theo sơ đồ:
1. Producer gửi message kèm một **routing key** (một chuỗi như `order.vn.created`) tới exchange.
2. Exchange so routing key với các binding đã khai báo để chọn queue đích (có thể là nhiều queue).
3. Message nằm trong queue cho tới khi một consumer nhận và ack.

> 💡 **Hình dung đời thường**: exchange giống **trung tâm phân loại thư** của bưu điện. Người gửi chỉ ghi địa chỉ (routing key) và bỏ thư vào thùng. Trung tâm phân loại theo quy tắc (binding) để chuyển vào đúng hộp thư (queue) của từng người.

Các loại exchange, giải thích bằng ví dụ:
- **Direct**: routing key phải **khớp chính xác** binding key. Message có key `payment.completed` chỉ vào queue được bind với đúng key `payment.completed`, ví dụ queue `billing`.
- **Topic**: khớp theo **mẫu**. Routing key là các từ ngăn bởi dấu chấm; trong binding, `*` khớp **đúng một từ**, `#` khớp **không hoặc nhiều từ**. Binding `order.*.created` khớp `order.vn.created` nhưng không khớp `order.vn.hn.created`; binding `order.#` khớp mọi key bắt đầu bằng `order`.
- **Fanout**: **phát tới mọi queue** đã bind, bỏ qua routing key. Ví dụ thông báo "cấu hình đã thay đổi" cho mọi instance.
- **Headers**: khớp theo các header của message thay vì routing key, với `x-match=all` (khớp tất cả) hoặc `any` (khớp một).
- **Default exchange**: một exchange kiểu direct không tên, có sẵn; routing key chính là tên queue. Tiện để gửi nhanh tới một queue.

| Exchange type | Định tuyến thế nào | Ví dụ |
|---|---|---|
| **Direct** | Routing key khớp chính xác binding key | `payment.completed` → queue `billing` |
| **Topic** | Khớp mẫu với `*` (đúng 1 từ) và `#` (0 hoặc nhiều từ), các từ ngăn bởi `.` | `order.*.created`, `order.#` |
| **Fanout** | Phát tới mọi queue đã bind, bỏ qua routing key | Thông báo cấu hình mới |
| **Headers** | Khớp theo header (`x-match=all/any`) | Định tuyến theo nhiều thuộc tính |
| Default exchange | Direct không tên, routing key = tên queue | Gửi nhanh tới một queue |

Những khái niệm quan trọng khác:
- **Ack/Nack**: consumer xác nhận thủ công đã xử lý xong (ack) hoặc thất bại (nack). Nack với `requeue=false` sẽ chuyển message tới **Dead Letter Exchange (DLX)** nếu queue có cấu hình DLX, thay vì đưa lại vào queue.
- **Prefetch** (`basic.qos`): số message tối đa đã giao cho một consumer mà chưa được ack. Dùng để điều tiết tải: consumer chậm sẽ không bị dồn quá nhiều message.
- **Publisher confirms**: broker xác nhận với producer rằng đã nhận message, tương tự `acks` của Kafka.
- **Message TTL** (thời gian sống của message), **queue length limit** (giới hạn độ dài queue), **priority queue** (queue có độ ưu tiên).
- **Quorum queues** (dựa trên thuật toán đồng thuận Raft): loại queue có sao chép, được khuyến nghị cho độ bền, thay cho classic mirrored queues. Mirrored queues **bị loại bỏ ở RabbitMQ 4.0**.
- **Streams** (RabbitMQ 3.9+): cấu trúc log chỉ ghi thêm, đọc lại được, tiến gần tới mô hình của Kafka.

> 💡 **Liên hệ .NET**: trong .NET bạn dùng RabbitMQ qua `RabbitMQ.Client` hoặc qua MassTransit/NServiceBus. Phía Spring tương ứng là Spring AMQP (`@RabbitListener`, `RabbitTemplate`).

### 4.2. Kafka vs RabbitMQ: khi nào chọn cái nào

Khác biệt gốc rễ là **mô hình**: Kafka là một **log phân tán**, consumer chủ động kéo (pull) dữ liệu theo offset của mình và có thể đọc lại; RabbitMQ là một **message broker**, đẩy (push) message tới consumer và xóa khi được ack. Từ đó dẫn tới mọi khác biệt khác.

| Tiêu chí | Kafka | RabbitMQ |
|---|---|---|
| Mô hình | Log phân tán, consumer kéo (pull) theo offset | Message broker, đẩy (push) tới consumer |
| Lưu trữ | Giữ theo retention, đọc lại (replay) được | Xóa khi được ack (trừ Streams) |
| Throughput | Rất cao (hàng trăm nghìn tới hàng triệu msg/s mỗi cluster tùy phần cứng) | Cao, nhưng thường thấp hơn Kafka |
| Thứ tự | Theo partition | Theo queue khi có một consumer; nhiều consumer cùng queue thì mất thứ tự |
| Định tuyến | Đơn giản (topic, partition) | Linh hoạt (exchange, binding, headers) |
| Mở rộng consumer | Bị giới hạn bởi số partition | Thêm consumer vào queue tùy ý (competing consumers) |
| Tính năng theo từng message | Ít: không có TTL hay priority cho từng message, retry phải tự làm | TTL, priority, DLX, delayed message (qua plugin) |
| Use case | Event streaming, event sourcing, CDC, gom log, analytics, nhiều consumer đọc lại | Task queue, RPC, workflow định tuyến phức tạp, độ trễ thấp cho từng message |

**Câu trả lời kiểu senior**: chọn **Kafka** khi cần một event log bền vững, có thể đọc lại, nhiều consumer group độc lập, throughput lớn, hoặc stream processing. Chọn **RabbitMQ** khi cần task queue để chia việc với định tuyến linh hoạt, cần ack/TTL/priority cho từng message, cần request-reply, hoặc hệ thống quy mô vừa phải muốn vận hành đơn giản. Nhiều hệ thống dùng cả hai cho hai mục đích khác nhau.

**Khi phỏng vấn, trả lời gọn như sau:** *"RabbitMQ là broker đẩy message tới consumer và xóa khi được ack; producer gửi vào exchange, exchange định tuyến tới queue theo binding với các kiểu direct, topic, fanout, headers. Kafka là log phân tán, consumer tự kéo theo offset và đọc lại được trong thời gian retention. Tôi chọn Kafka cho event streaming, replay, nhiều consumer group và throughput lớn; chọn RabbitMQ cho task queue, định tuyến linh hoạt và các tính năng theo từng message như TTL, priority, DLX."*

---

## Phần 5: Spring Kafka

### 5.1. Cấu hình cơ bản

Dùng Kafka thuần, bạn phải tự viết vòng lặp `poll()`, tự commit offset, tự xử lý lỗi. **Spring Kafka** cung cấp sẵn: `KafkaTemplate` để gửi, `@KafkaListener` để nhận, một **listener container** quản lý vòng lặp poll và commit, cùng các cơ chế xử lý lỗi và retry.

```yaml
spring:
  kafka:
    bootstrap-servers: kafka1:9092,kafka2:9092
    producer:
      key-serializer: org.apache.kafka.common.serialization.StringSerializer
      value-serializer: org.springframework.kafka.support.serializer.JsonSerializer
      acks: all
      properties:
        enable.idempotence: true
        linger.ms: 10
    consumer:
      group-id: billing-service
      auto-offset-reset: earliest
      enable-auto-commit: false            # để Spring container quản lý commit
      key-deserializer: org.apache.kafka.common.serialization.StringDeserializer
      value-deserializer: org.springframework.kafka.support.serializer.ErrorHandlingDeserializer
      properties:
        spring.deserializer.value.delegate.class: org.springframework.kafka.support.serializer.JsonDeserializer
        spring.json.trusted.packages: "com.example.events"
        max.poll.records: 100
    listener:
      ack-mode: record                     # BATCH (mặc định), RECORD, MANUAL, MANUAL_IMMEDIATE...
      concurrency: 3                       # số consumer thread; hiệu quả tối đa = số partition
```

Vài dòng cần giải thích:
- `enable-auto-commit: false`: tắt cơ chế tự commit định kỳ của Kafka client (vốn có thể commit trước khi bạn xử lý xong). Spring container sẽ commit theo `ack-mode`.
- `concurrency: 3`: container tạo 3 consumer trong cùng group. Topic có 6 partition thì mỗi consumer nhận 2; topic có 2 partition thì một consumer ngồi không.
- **`ErrorHandlingDeserializer`** rất quan trọng. Hình dung có một message JSON bị hỏng (gọi là **poison pill**, "viên thuốc độc"). Không có lớp bọc này, lỗi deserialization xảy ra **trước khi** message tới listener của bạn, nên error handler không bắt được; consumer seek lại đúng offset đó, lại lỗi, **lặp vô hạn**, và cả partition bị kẹt. `ErrorHandlingDeserializer` bọc deserializer thật (khai báo ở `delegate.class`), bắt lỗi và chuyển nó thành lỗi mà error handler xử lý được (ví dụ đưa vào DLT).
- `spring.json.trusted.packages`: chỉ cho phép deserialize các class trong package này, vì lý do bảo mật.

### 5.2. Producer

```java
@Service
public class OrderEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(OrderEventPublisher.class);
    private final KafkaTemplate<String, OrderPlacedEvent> kafkaTemplate;

    public OrderEventPublisher(KafkaTemplate<String, OrderPlacedEvent> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    public void publish(OrderPlacedEvent event) {
        // key = orderId để mọi event của một đơn hàng vào cùng partition (giữ thứ tự)
        kafkaTemplate.send("orders.placed", event.orderId(), event)
                // Spring Kafka 3.x: send() trả CompletableFuture (bản 2.x trả ListenableFuture)
                .whenComplete((result, ex) -> {
                    if (ex != null) {
                        // không nuốt lỗi: log + metric; nếu cần đảm bảo không mất, dùng Outbox thay vì gửi trực tiếp
                        log.error("Gửi event thất bại orderId={}", event.orderId(), ex);
                    }
                });
    }
}

public record OrderPlacedEvent(String eventId, String orderId, long amountCents, java.time.Instant occurredAt) {}
```

Lưu ý `send()` là **bất đồng bộ**: nó trả về ngay, việc gửi thật diễn ra sau. Nếu bạn không xử lý kết quả của `CompletableFuture`, lỗi gửi sẽ bị nuốt im lặng. Event có `eventId` riêng để consumer dùng chống trùng (Phần 6).

### 5.3. `@KafkaListener` và commit offset

```java
@Component
public class PaymentListener {

    // concurrency trong annotation ghi đè cấu hình chung
    @KafkaListener(topics = "orders.placed", groupId = "billing-service", concurrency = "3")
    public void onOrderPlaced(OrderPlacedEvent event,
                              @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
                              @Header(KafkaHeaders.OFFSET) long offset) {
        // Ném exception → DefaultErrorHandler xử lý (retry/DLT).
        // Trả về bình thường → container commit offset theo ack-mode.
        process(event);
    }

    // Manual ack: cần ack-mode MANUAL hoặc MANUAL_IMMEDIATE
    @KafkaListener(topics = "payments.refund", groupId = "billing-refund")
    public void onRefund(ConsumerRecord<String, String> record, Acknowledgment ack) {
        process(record.value());
        ack.acknowledge();     // chỉ commit sau khi xử lý xong → at-least-once
    }

    private void process(Object o) { /* ... */ }
}
```

Quy tắc ngầm định của container rất đơn giản: **method trả về bình thường thì coi là thành công**, offset sẽ được commit; **method ném exception thì coi là thất bại**, error handler sẽ quyết định retry hay đẩy sang DLT.

Các `AckMode` thường gặp, quyết định **khi nào** offset được commit:
- **`BATCH`** (mặc định): commit sau khi xử lý hết các record của một lần `poll()`.
- **`RECORD`**: commit sau mỗi record. An toàn hơn (ít bị xử lý lại khi crash) nhưng nhiều lần commit hơn.
- **`MANUAL`**: listener tự gọi `acknowledge()`; các lần ack được gom lại và commit theo batch.
- **`MANUAL_IMMEDIATE`**: commit ngay khi gọi `acknowledge()`.

### 5.4. Xử lý lỗi: `DefaultErrorHandler` + Dead Letter Topic

**Bài toán.** Listener ném exception vì DB tạm thời không kết nối được. Nên làm gì? Thử lại vài lần. Nếu vẫn lỗi, không thể kẹt mãi ở message đó; phải cất nó vào một chỗ riêng để xử lý sau. Chỗ riêng đó là **Dead Letter Topic (DLT)**.

Từ Spring Kafka 2.8, **`DefaultErrorHandler`** thay thế `SeekToCurrentErrorHandler`. Cơ chế **blocking retry** (retry chặn), từng bước:
1. Listener ném exception ở record offset 42.
2. Error handler **seek** consumer quay lại offset 42 (để lần poll sau lấy lại đúng record đó).
3. Chờ theo `BackOff` rồi thử lại, trên cùng consumer.
4. Hết số lần thử, gọi **recoverer**, thường là `DeadLetterPublishingRecoverer` để publish record sang DLT, rồi commit offset 42 và đi tiếp.

```java
@Configuration
public class KafkaErrorConfig {

    @Bean
    public DefaultErrorHandler errorHandler(KafkaTemplate<Object, Object> template) {
        // Gửi record lỗi sang topic "<topic gốc>-dlt" (mặc định cùng partition), kèm header chứa thông tin exception
        var recoverer = new DeadLetterPublishingRecoverer(template);

        // Exponential backoff: chờ 1s, 2s, 4s (tối đa 10s mỗi lần), thử lại tối đa 3 lần
        var backOff = new ExponentialBackOffWithMaxRetries(3);
        backOff.setInitialInterval(1_000);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(10_000);

        var handler = new DefaultErrorHandler(recoverer, backOff);
        // Lỗi không thể khắc phục bằng retry → đưa thẳng vào DLT, không phí thời gian thử lại
        handler.addNotRetryableExceptions(IllegalArgumentException.class,
                org.springframework.kafka.support.serializer.DeserializationException.class);
        return handler;
    }
}
```

Spring Boot tự gắn bean `CommonErrorHandler` duy nhất này vào container factory mặc định, nên bạn không cần cấu hình thêm.

Vì sao `addNotRetryableExceptions`? Một message JSON hỏng hay dữ liệu không hợp lệ sẽ lỗi **mãi mãi**, thử lại bao nhiêu lần cũng vậy. Thử lại chỉ làm chậm cả partition. Đưa thẳng vào DLT là đúng.

**Nhược điểm của blocking retry**: trong lúc retry, **partition đó bị chặn**, các message phía sau phải chờ. Và nếu tổng thời gian retry dài, có thể vượt `max.poll.interval.ms` và gây rebalance (Phần 2.4). Đổi lại, nó **giữ được thứ tự**.

### 5.5. Non-blocking retry: `@RetryableTopic`

**Ý tưởng.** Thay vì đứng chờ tại chỗ, đẩy record lỗi sang một topic "retry" riêng, rồi đi tiếp với các record sau. Record lỗi sẽ được thử lại ở topic retry khi tới hạn.

```java
@Component
public class InventoryListener {
    private static final Logger log = LoggerFactory.getLogger(InventoryListener.class);
    private final InventoryService inventoryService;

    InventoryListener(InventoryService s) { this.inventoryService = s; }

    @RetryableTopic(
            attempts = "4",                                   // 1 lần gốc + 3 lần retry
            backoff = @Backoff(delay = 1000, multiplier = 2.0),
            exclude = {IllegalArgumentException.class},       // lỗi không retry
            topicSuffixingStrategy = TopicSuffixingStrategy.SUFFIX_WITH_INDEX_VALUE)
    @KafkaListener(topics = "inventory.reserve", groupId = "inventory-service")
    public void reserve(ReserveCommand cmd) {
        inventoryService.reserve(cmd);    // ném exception → record chuyển sang topic retry
    }

    @DltHandler
    public void dlt(ReserveCommand cmd, @Header(KafkaHeaders.EXCEPTION_MESSAGE) String error) {
        // Ghi nhận để xử lý thủ công / gửi cảnh báo
        log.error("Đưa vào DLT: {} lỗi: {}", cmd, error);
    }
}
```

Cơ chế, từng bước:
1. Spring tạo các topic `inventory.reserve-retry-0`, `inventory.reserve-retry-1`, `inventory.reserve-retry-2` và `inventory.reserve-dlt`.
2. Record lỗi ở topic gốc được publish sang `retry-0`, kèm header ghi thời điểm sớm nhất được xử lý lại (sau 1 giây). Consumer của topic gốc commit và **đi tiếp** ngay.
3. Consumer của `retry-0` đọc record; nếu chưa tới hạn, nó **tạm dừng partition** đó cho tới khi đến giờ, rồi mới xử lý.
4. Lỗi tiếp thì đẩy sang `retry-1` (chờ 2 giây), rồi `retry-2` (chờ 4 giây), cuối cùng sang DLT, nơi `@DltHandler` được gọi.

Ưu điểm: partition gốc **không bị chặn**. Đánh đổi: **mất thứ tự**. Giả sử `OrderCreated` của đơn 123 lỗi và bị đẩy sang topic retry, trong khi `OrderCancelled` của cùng đơn 123 được xử lý ngay. Kết quả là hủy trước khi tạo. **Không dùng `@RetryableTopic` nếu thứ tự theo key là bắt buộc.**

| | `DefaultErrorHandler` (blocking) | `@RetryableTopic` (non-blocking) |
|---|---|---|
| Thử lại ở đâu | Seek lại trên cùng partition, cùng consumer | Đẩy sang các topic retry riêng |
| Ảnh hưởng tới message phía sau | Bị chặn trong lúc retry | Không bị chặn |
| Thứ tự | Được giữ | Bị mất |
| Kết thúc khi hết lượt | Recoverer, thường là DLT | Topic DLT và `@DltHandler` |

### 5.6. Kafka transaction trong Spring

```yaml
spring:
  kafka:
    producer:
      transaction-id-prefix: billing-tx-      # bật transactional producer
    consumer:
      isolation-level: read_committed
```

Khi có `transaction-id-prefix`, Spring Boot tạo `KafkaTransactionManager`, và listener container chạy mỗi lần xử lý trong một Kafka transaction: các record bạn gửi bên trong listener và offset của record đang xử lý được commit **nguyên tử**.

> ⚠️ Transaction Kafka và transaction DB là **hai transaction riêng biệt**. Spring không làm chúng nguyên tử với nhau, vì ở đây không có XA. Có thể sắp xếp để commit lần lượt, nhưng vẫn tồn tại khoảnh khắc một bên đã commit còn bên kia thì chưa. Muốn "ghi DB và gửi event" một cách nguyên tử, hãy dùng **Outbox** (Phần 9).

### 5.7. Observation và test

- Bật `spring.kafka.template.observation-enabled=true` và `spring.kafka.listener.observation-enabled=true` để có trace và metric (traceId đi theo header của message, xem file `01-microservices-spring-cloud.md`, Phần 9).
- Test: dùng `@EmbeddedKafka` (thư viện spring-kafka-test, chạy Kafka trong JVM, nhanh) hoặc **Testcontainers** Kafka (chạy Kafka thật trong Docker, sát production hơn). Xem file `10-testing/01-testing-junit-mockito-spring.md`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Trong Spring Kafka, listener trả về bình thường thì container commit offset theo ack-mode, ném exception thì error handler xử lý. Tôi luôn bọc deserializer bằng `ErrorHandlingDeserializer` để message hỏng không làm kẹt partition. `DefaultErrorHandler` retry kiểu blocking, giữ thứ tự nhưng chặn partition, hết lượt thì đẩy sang DLT qua `DeadLetterPublishingRecoverer`; còn `@RetryableTopic` retry qua các topic riêng, không chặn nhưng mất thứ tự. Kafka transaction không gộp được với transaction DB, nên ghi DB kèm gửi event thì tôi dùng Outbox."*

---

## Phần 6: Idempotent consumer & Inbox pattern

### 6.1. Bài toán: trùng message là chắc chắn sẽ xảy ra

Với at-least-once (Phần 3), message trùng **không phải là "có thể"**, mà là **chắc chắn sẽ xảy ra**: khi rebalance, khi retry, khi producer gửi lại, khi commit offset lỗi. Nếu consumer `shipping-service` nhận event `OrderPaid` hai lần và tạo hai phiếu giao hàng, khách nhận hai kiện hàng.

Giải pháp là làm cho consumer **idempotent**: xử lý cùng một message nhiều lần cho kết quả giống hệt như xử lý một lần.

### 6.2. Các kỹ thuật làm consumer idempotent

1. **Thao tác tự nhiên idempotent**: đặt giá trị tuyệt đối thay vì tương đối. `UPDATE orders SET status = 'PAID' WHERE id = 123` chạy hai lần vẫn cho kết quả như một lần. Ngược lại, `UPDATE account SET balance = balance + 100` chạy hai lần là cộng 200.
2. **Unique constraint trên business key**: bảng `payment` có ràng buộc unique trên `order_id`. Lần insert thứ hai cho cùng đơn sẽ bị DB từ chối.
3. **Bảng processed messages (Inbox)**: lưu `message_id` của các message đã xử lý, trong **cùng transaction DB** với thay đổi nghiệp vụ. Gặp id đã có thì bỏ qua.
4. **Kiểm tra version/sequence**: mỗi event mang số version của đối tượng. Consumer bỏ qua event có version nhỏ hơn hoặc bằng version hiện tại. Kỹ thuật này còn xử lý được cả trường hợp event đến **sai thứ tự**.

Ví dụ kỹ thuật 3:

```java
@Component
public class OrderPaidConsumer {
    private final ProcessedMessageRepository processed;
    private final ShipmentService shipmentService;

    public OrderPaidConsumer(ProcessedMessageRepository processed, ShipmentService shipmentService) {
        this.processed = processed;
        this.shipmentService = shipmentService;
    }

    @KafkaListener(topics = "orders.paid", groupId = "shipping-service")
    @Transactional          // transaction DB bao cả việc ghi inbox và nghiệp vụ
    public void handle(OrderPaidEvent event) {
        try {
            // Bảng processed_message có PRIMARY KEY (consumer_group, message_id)
            processed.saveAndFlush(new ProcessedMessage("shipping-service", event.eventId()));
        } catch (DataIntegrityViolationException dup) {
            return;          // đã xử lý rồi → bỏ qua (idempotent)
        }
        shipmentService.createShipment(event.orderId());
        // Nếu createShipment lỗi → rollback cả bản ghi inbox → lần retry sẽ xử lý lại
    }
}
```

Đi qua hai kịch bản:
- **Lần đầu nhận event**: insert vào `processed_message` thành công, tạo phiếu giao hàng, transaction commit cả hai.
- **Nhận lại event trùng**: insert vi phạm primary key, ném `DataIntegrityViolationException`, method return, không tạo phiếu thứ hai.
- **Tạo phiếu bị lỗi**: transaction rollback cả bản ghi inbox, nên khi message được giao lại, nó sẽ được xử lý lại từ đầu. Đây là lý do bản ghi inbox phải nằm **cùng transaction** với nghiệp vụ.

> ⚠️ Bắt `DataIntegrityViolationException` bên trong transaction rồi tiếp tục chạy là **không an toàn trên một số DB**. Ví dụ PostgreSQL đánh dấu cả transaction là "aborted" sau bất kỳ lỗi nào; mọi câu lệnh tiếp theo trong transaction đó đều lỗi. (Trong ví dụ trên, ta `return` ngay nên không chạy thêm lệnh nào, nhưng Spring vẫn sẽ cố commit một transaction đã hỏng.) Cách an toàn hơn: dùng `INSERT ... ON CONFLICT DO NOTHING` (native query) và kiểm tra số dòng bị ảnh hưởng, hoặc kiểm tra tồn tại trước và giữ unique constraint làm lưới an toàn.

```java
// PostgreSQL: trả về 1 nếu chèn mới, 0 nếu đã tồn tại. Không ném lỗi, không làm hỏng transaction.
@Modifying
@Query(value = """
    INSERT INTO processed_message(consumer_group, message_id, processed_at)
    VALUES (:group, :id, now()) ON CONFLICT DO NOTHING
    """, nativeQuery = true)
int tryInsert(@Param("group") String group, @Param("id") String id);
```

Khi đó listener viết: `if (processed.tryInsert("shipping-service", event.eventId()) == 0) return;`.

Bảng `processed_message` sẽ lớn dần, nên cần dọn định kỳ theo thời gian (TTL), với điều kiện thời gian giữ lại lớn hơn khoảng thời gian mà message trùng có thể xuất hiện.

### 6.3. Inbox pattern đầy đủ

**Inbox pattern** ở dạng đầy đủ đi xa hơn một bước:
1. Consumer nhận message, **ghi nguyên message vào bảng inbox** (chống trùng bằng message id), rồi ack broker ngay.
2. Một worker riêng đọc bảng inbox và xử lý từng message trong transaction của nó.

Lợi ích: tách việc nhận khỏi việc xử lý (broker không bị giữ lâu), chống trùng chắc chắn, có thể xử lý lại khi cần, và có thể giữ thứ tự theo aggregate. Phiên bản đơn giản hơn và phổ biến hơn chính là bảng processed-message ở trên.

> ⚠️ Event cần có một **eventId duy nhất** (UUID) do **producer sinh ra**. Không dùng offset Kafka làm id chống trùng, vì cùng một nghiệp vụ có thể được publish **hai lần** (ví dụ outbox relay gửi lại) và nằm ở **hai offset khác nhau**. Dùng offset thì consumer sẽ coi đó là hai message khác nhau.

> 💡 **Liên hệ .NET**: MassTransit và NServiceBus có sẵn Inbox/Outbox; trong Java bạn thường tự viết hoặc dùng Spring Modulith (event publication registry) cho phía outbox.

**Khi phỏng vấn, trả lời gọn như sau:** *"Với at-least-once, message trùng chắc chắn xảy ra, nên consumer phải idempotent. Tôi cho producer sinh eventId duy nhất, và trong cùng transaction DB với nghiệp vụ, consumer ghi eventId vào bảng processed_message có khóa unique; trùng thì bỏ qua. Trên PostgreSQL tôi dùng `INSERT ... ON CONFLICT DO NOTHING` để không làm hỏng transaction. Ngoài ra có thể dùng thao tác đặt giá trị tuyệt đối, unique business key hoặc kiểm tra version, kỹ thuật cuối còn xử lý được event đến sai thứ tự. Không dùng offset làm id chống trùng."*

---

## Phần 7: Distributed transaction — vì sao tránh 2PC

### 7.1. Bài toán: hai database, một giao dịch

Trong monolith, đặt hàng và trừ tiền nằm cùng một database, một `@Transactional` là đủ. Khi tách thành `order-service` (DB order) và `payment-service` (DB payment), câu hỏi tự nhiên là: có cách nào giữ một transaction ACID trải trên cả hai database không? Câu trả lời kinh điển là **2PC**, và câu trả lời của microservices là "đừng dùng nó".

### 7.2. Two-Phase Commit (2PC / XA)

**2PC** (Two-Phase Commit, commit hai pha) dùng một **coordinator** (bộ điều phối) để điều khiển các **participant** (các database tham gia). **XA** là chuẩn giao tiếp để database và message broker tham gia vào 2PC.

```
Coordinator                 Participant A (DB order)      Participant B (DB payment)
   │── PREPARE ───────────────▶│                             │
   │── PREPARE ─────────────────────────────────────────────▶│
   │◀── YES (đã khóa tài nguyên)│                             │
   │◀── YES ─────────────────────────────────────────────────│
   │── COMMIT ────────────────▶│                             │
   │── COMMIT ──────────────────────────────────────────────▶│
```

Đi theo sơ đồ:
1. **Pha 1 (prepare)**: coordinator hỏi từng participant "bạn có sẵn sàng commit không?". Mỗi participant ghi dữ liệu tạm, **khóa các bản ghi liên quan**, và trả lời YES (hoặc NO).
2. **Pha 2 (commit)**: nếu tất cả trả lời YES, coordinator gửi COMMIT tới tất cả. Nếu có ai trả lời NO, coordinator gửi ROLLBACK tới tất cả.

Trong Java: chuẩn **JTA** (`jakarta.transaction`), các transaction manager như Atomikos, Narayana; Spring dùng `JtaTransactionManager`.

> 💡 **Liên hệ .NET**: `TransactionScope` trong .NET có thể tự "leo thang" (escalate) thành distributed transaction qua MSDTC khi bạn mở kết nối thứ hai tới một tài nguyên khác. Đó chính là 2PC, và có cùng những nhược điểm dưới đây.

### 7.3. Vì sao tránh 2PC trong microservices

1. **Blocking (chặn)**: participant giữ khóa từ lúc PREPARE cho tới lúc nhận COMMIT. Nếu coordinator chết ngay sau pha 1, participant rơi vào trạng thái **"in-doubt"** (không biết nên commit hay rollback), và **khóa bị giữ vô thời hạn** cho tới khi coordinator hồi phục. Mọi giao dịch khác đụng vào các bản ghi đó đều bị treo.
2. **Availability giảm**: transaction chỉ thành công khi **tất cả** participant cùng sẵn sàng, nên availability tổng là tích của các availability.
3. **Latency cao**: nhiều vòng gọi qua lại, khóa giữ lâu, throughput thấp.
4. **Không được hỗ trợ**: Kafka, RabbitMQ, nhiều NoSQL và REST API **không** tham gia được XA. (Kafka transaction không phải XA.)
5. **Coupling chặt**: các service phải cùng tham gia một transaction manager, mất tính tự chủ, trái với tinh thần microservices.

**Kết luận**: trong microservices, thay 2PC bằng **Saga + Outbox + idempotency**, và chấp nhận eventual consistency. Ba phần tiếp theo giải thích từng mảnh ghép.

**Khi phỏng vấn, trả lời gọn như sau:** *"2PC dùng coordinator chạy hai pha prepare và commit, participant giữ khóa trong suốt khoảng đó. Nếu coordinator chết giữa chừng, participant bị treo ở trạng thái in-doubt và giữ khóa vô thời hạn. Ngoài ra 2PC làm giảm availability, tăng latency, và Kafka, nhiều NoSQL, REST API không hỗ trợ XA. Vì vậy trong microservices tôi dùng Saga cho giao dịch nhiều bước, Outbox để ghi DB và phát event nguyên tử, và consumer idempotent, chấp nhận eventual consistency."*

---

## Phần 8: Saga pattern

### 8.1. Định nghĩa: thay một transaction lớn bằng chuỗi transaction nhỏ

**Ý tưởng.** Không thể có một transaction ACID xuyên ba service. Nhưng mỗi service vẫn có transaction cục bộ của riêng nó. Vậy hãy chia giao dịch lớn thành **chuỗi các local transaction**, mỗi bước chạy trong một service, và nối chúng với nhau bằng event hoặc command.

**Saga** là một chuỗi local transaction. Mỗi bước cập nhật DB của một service rồi phát event/command để kích hoạt bước tiếp theo. Nếu một bước thất bại, saga chạy các **compensating transaction** (giao dịch bù) để **hoàn tác về mặt nghiệp vụ** những bước đã thành công trước đó.

Ví dụ đặt hàng: (1) Order tạo đơn `PENDING`; (2) Inventory giữ hàng; (3) Payment trừ tiền; (4) Order chuyển đơn sang `APPROVED`. Nếu bước 3 thất bại, saga chạy bù: Inventory nhả hàng đã giữ, Order chuyển đơn sang `REJECTED`.

> 💡 **Hình dung đời thường**: saga giống việc **đặt một chuyến du lịch** gồm vé máy bay, khách sạn, thuê xe ở ba công ty khác nhau. Không có "nút commit" chung cho ba công ty. Bạn đặt từng thứ một. Nếu đặt xe thất bại, bạn gọi hủy khách sạn và hủy vé máy bay (giao dịch bù), có thể mất phí hủy. Trong lúc đang đặt dở, khách sạn đã thấy phòng bị giữ dù chuyến đi chưa chắc chắn.

**Saga có ACD nhưng thiếu I (isolation)**. Atomicity được đảm bảo theo nghĩa "hoặc tất cả hoàn thành, hoặc được bù hết", Consistency và Durability do từng local transaction đảm bảo. Nhưng các trạng thái trung gian **hiển thị ra bên ngoài**: trong lúc saga đang chạy, người khác có thể thấy hàng đã bị giữ cho một đơn mà rồi sẽ bị hủy. Mục 8.5 nói về cách đối phó.

Có hai cách điều phối saga: choreography và orchestration.

### 8.2. Choreography: mỗi service tự biết việc của mình

**Choreography** (biên đạo múa) là kiểu không có người điều phối trung tâm. Mỗi service nghe event và tự quyết định làm gì tiếp theo, giống các vũ công đã thuộc bài, nghe nhạc là tự biết bước tiếp.

```
Order Svc ──OrderCreated──▶ Inventory Svc ──InventoryReserved──▶ Payment Svc ──PaymentCompleted──▶ Order Svc (APPROVED)
                                                                     │
                                                              PaymentFailed
                                                                     ▼
                                              Inventory Svc (release) + Order Svc (REJECTED)
```

Đọc sơ đồ:
1. Order Service tạo đơn, phát `OrderCreated`.
2. Inventory Service nghe `OrderCreated`, giữ hàng, phát `InventoryReserved`.
3. Payment Service nghe `InventoryReserved`, trừ tiền. Thành công thì phát `PaymentCompleted`, Order Service nghe được và chuyển đơn sang `APPROVED`.
4. Nếu trừ tiền thất bại, Payment phát `PaymentFailed`. Inventory nghe được thì nhả hàng; Order nghe được thì chuyển đơn sang `REJECTED`.

- **Ưu điểm**: đơn giản khi có ít bước, coupling lỏng (chỉ qua event), không có điểm lỗi tập trung.
- **Nhược điểm**: luồng nghiệp vụ bị **rải rác** trong nhiều service, không ai nhìn thấy bức tranh toàn cảnh; dễ sinh phụ thuộc vòng giữa các event; thêm một bước mới phải sửa nhiều service; và rất khó trả lời câu hỏi "đơn 123 đang ở bước nào?".

### 8.3. Orchestration: một "nhạc trưởng" điều khiển

**Orchestration** (dàn nhạc) có một **orchestrator** (bộ điều phối saga, thường là một state machine) gửi command tới từng service và xử lý phản hồi, giống nhạc trưởng chỉ huy từng nhạc công.

```
                  ┌─────────────── Order Saga Orchestrator ───────────────┐
                  │  state: PENDING → INVENTORY_RESERVED → PAID → APPROVED │
                  └───────────────────────────────────────────────────────┘
                     │ ReserveInventory      │ ProcessPayment     │ ApproveOrder
                     ▼                       ▼                    ▼
               Inventory Svc            Payment Svc           Order Svc
                     │ reply                 │ reply (FAILED)
                     └──────────▶ orchestrator ──▶ ReleaseInventory (compensate) ──▶ RejectOrder
```

Đọc sơ đồ:
1. Orchestrator ở trạng thái `PENDING`, gửi command `ReserveInventory` tới Inventory.
2. Inventory trả lời thành công; orchestrator chuyển sang `INVENTORY_RESERVED`, gửi `ProcessPayment` tới Payment.
3. Nếu Payment trả lời thất bại, orchestrator gửi command bù `ReleaseInventory`, rồi `RejectOrder`.
4. Nếu thành công, orchestrator chuyển sang `PAID` rồi gửi `ApproveOrder`.

- **Ưu điểm**: luồng nằm tập trung ở một chỗ, dễ hiểu và dễ giám sát (trạng thái saga lưu trong DB), dễ thêm bước, tránh phụ thuộc vòng.
- **Nhược điểm**: orchestrator có nguy cơ thành "god service" ôm cả logic của service khác; thêm một thành phần cần chạy với độ sẵn sàng cao.
- **Công cụ**: tự viết state machine (lưu trạng thái saga trong DB), Spring State Machine, **Temporal**, Camunda/Zeebe, Eventuate Tram Saga, AWS Step Functions.

| | Choreography | Orchestration |
|---|---|---|
| Phù hợp | Luồng 2–4 bước, đơn giản | Nhiều bước, có rẽ nhánh, cần theo dõi trạng thái |
| Coupling | Lỏng, chỉ qua event | Orchestrator biết các participant |
| Quan sát trạng thái | Khó, phải ghép từ nhiều service | Dễ, trạng thái nằm tập trung |

Có thể kết hợp: dùng orchestration bên trong một bounded context, và choreography giữa các bounded context.

### 8.4. Compensating transaction

Giao dịch bù **hoàn tác về mặt ngữ nghĩa nghiệp vụ**, không phải rollback vật lý. Dữ liệu của bước trước đã được commit và có thể đã được người khác nhìn thấy; bạn không "xóa lịch sử" mà tạo ra một thao tác ngược lại:
- `ReserveInventory` được bù bằng `ReleaseInventory`.
- `ChargePayment` được bù bằng `Refund`.
- `CreateOrder` được bù bằng `CancelOrder`.

Những điều cần lưu ý:
1. **Không phải việc gì cũng bù được**. Email đã gửi thì không thu hồi được; chỉ có thể gửi email đính chính.
2. Giao dịch bù phải **idempotent** (có thể nhận trùng) và **có thể retry cho tới khi thành công**. Nó không được phép thất bại vĩnh viễn; nếu bù cũng thất bại thì hệ thống rơi vào trạng thái không nhất quán.
3. **Phân loại các bước** (theo Chris Richardson):
   - *Compensatable transactions*: những bước có thể bù được.
   - *Pivot transaction*: **điểm không quay lại**. Nếu bước này thành công, saga chắc chắn sẽ chạy tới cuối.
   - *Retriable transactions*: những bước sau pivot, được đảm bảo thành công bằng cách retry.

   Từ đó suy ra cách sắp xếp: bước nào **dễ thất bại hoặc có thể bù** thì làm **trước** pivot; bước nào **không bù được** thì đặt **sau** pivot. Ví dụ đặt hàng: giữ hàng (bù được) trước, trừ tiền là pivot, giao hàng (retry tới khi thành công) sau cùng.

### 8.5. Xử lý thiếu isolation (countermeasures)

Vì saga thiếu isolation, cần các biện pháp đối phó:
- **Semantic lock** (khóa ngữ nghĩa): đánh dấu trạng thái `PENDING` hoặc `*_PENDING` trên bản ghi để request khác biết bản ghi đang nằm trong một saga dang dở. Ví dụ đơn đang `PENDING` thì không cho khách sửa địa chỉ.
- **Commutative updates** (cập nhật hoán vị được): thiết kế cập nhật sao cho thứ tự không quan trọng, ví dụ cộng/trừ số dư thay vì ghi đè.
- **Pessimistic view**: sắp xếp lại các bước để giảm rủi ro nghiệp vụ khi người khác đọc phải dữ liệu trung gian.
- **Reread value**: đọc lại giá trị trước khi ghi đè để chắc nó chưa bị thay đổi (optimistic locking).
- **Version file**: ghi lại các thao tác để có thể sắp xếp lại khi chúng đến sai thứ tự.

### 8.6. Ví dụ orchestrator tối giản

```java
@Entity
public class OrderSaga {
    @Id private String orderId;
    @Enumerated(EnumType.STRING) private SagaState state;
    @Version private long version;          // optimistic lock: tránh hai reply được xử lý đồng thời
    public String getOrderId() { return orderId; }
    public SagaState getState() { return state; }
    public void setState(SagaState s) { this.state = s; }
}

enum SagaState { STARTED, INVENTORY_RESERVED, PAID, COMPLETED, COMPENSATING, CANCELLED }

@Service
public class OrderSagaOrchestrator {
    private final OrderSagaRepository repo;
    private final CommandPublisher commands;   // ghi vào outbox, KHÔNG gửi Kafka trực tiếp

    public OrderSagaOrchestrator(OrderSagaRepository repo, CommandPublisher commands) {
        this.repo = repo; this.commands = commands;
    }

    @Transactional
    public void onInventoryReserved(String orderId) {
        OrderSaga saga = repo.findById(orderId).orElseThrow();
        if (saga.getState() != SagaState.STARTED) return;   // reply trùng → bỏ qua (idempotent)
        saga.setState(SagaState.INVENTORY_RESERVED);
        commands.send("payment.commands", new ProcessPayment(orderId));
    }

    @Transactional
    public void onPaymentFailed(String orderId, String reason) {
        OrderSaga saga = repo.findById(orderId).orElseThrow();
        if (saga.getState() != SagaState.INVENTORY_RESERVED) return;
        saga.setState(SagaState.COMPENSATING);
        commands.send("inventory.commands", new ReleaseInventory(orderId));  // compensating
    }
}
```

Ba chi tiết đáng chú ý trong code:
1. **Kiểm tra trạng thái trước khi xử lý**: nếu reply `InventoryReserved` đến hai lần, lần thứ hai thấy trạng thái không còn là `STARTED` nên bỏ qua. Đó là cách orchestrator trở nên idempotent.
2. **`@Version`**: nếu hai reply được xử lý đồng thời trên hai thread, một trong hai sẽ thất bại khi commit vì version đã thay đổi, thay vì cả hai cùng ghi đè lên nhau.
3. **Command được ghi vào outbox** trong cùng transaction với việc đổi trạng thái saga, nên không bao giờ có chuyện trạng thái đã đổi mà command không được gửi (xem Phần 9).

Saga còn cần **timeout**: nếu không nhận được phản hồi sau X phút, orchestrator chủ động hỏi trạng thái hoặc chạy bù, để saga không bị treo mãi.

**Khi phỏng vấn, trả lời gọn như sau:** *"Saga thay một transaction phân tán bằng chuỗi local transaction, mỗi bước phát event hoặc command cho bước sau; nếu một bước lỗi thì chạy compensating transaction để hoàn tác về nghiệp vụ. Choreography không có điều phối trung tâm, hợp với luồng ngắn; orchestration có một state machine điều phối, dễ theo dõi và hợp với luồng dài. Saga thiếu isolation nên tôi dùng semantic lock như trạng thái PENDING. Compensation phải idempotent và retry được, và tôi xếp các bước bù được trước pivot, các bước chỉ retry sau pivot."*

---

## Phần 9: Transactional Outbox & CDC (Debezium)

> Outbox là một trong những pattern được hỏi nhiều nhất ở vòng senior. Interviewer thường mở đầu bằng câu "lưu đơn rồi gửi event lên Kafka, code này có vấn đề gì?".

### 9.1. Bài toán: dual-write problem

```java
@Transactional
public void placeOrder(Order o) {
    orderRepo.save(o);                     // (1) ghi DB
    kafkaTemplate.send("orders", event);   // (2) gửi Kafka
}
```

Code trông vô hại, nhưng đang ghi vào **hai hệ thống khác nhau** (DB và Kafka) mà không có cách nào làm chúng nguyên tử. Đây gọi là **dual-write problem** (vấn đề ghi kép). Các kịch bản lỗi:

1. **Event "ma"**: bước (2) gửi Kafka thành công, nhưng sau đó transaction DB bị rollback (ví dụ lỗi khi commit). Các service khác nhận được event về một đơn hàng **không hề tồn tại**.
2. **Mất event**: bước (1) commit thành công, nhưng ứng dụng crash trước bước (2), hoặc Kafka đang lỗi. Đơn đã được lưu nhưng **không service nào biết**: kho không giữ hàng, khách không nhận email.
3. **Gửi sau commit cũng không cứu được**: dùng `@TransactionalEventListener(phase = AFTER_COMMIT)` để chỉ gửi sau khi DB commit tránh được kịch bản 1, nhưng vẫn **mất event nếu crash ngay sau commit**, trước khi kịp gửi.

Không thể làm hai hệ thống nguyên tử nếu không có 2PC (mà ta đã quyết định tránh). Vậy giải pháp là: **chỉ ghi vào một chỗ duy nhất** (DB), rồi chuyển tiếp từ DB sang broker một cách đáng tin cậy.

### 9.2. Transactional Outbox

**Ý tưởng**: thay vì gửi thẳng lên Kafka, ghi event vào một **bảng `outbox`** trong **cùng database và cùng transaction** với dữ liệu nghiệp vụ. Vì chỉ có một database, một transaction ACID bình thường đảm bảo hai bản ghi cùng commit hoặc cùng rollback. Sau đó một tiến trình riêng (**message relay**) đọc bảng outbox và đẩy event lên Kafka.

```
┌────────────── Order Service ──────────────┐
│  @Transactional                            │
│   INSERT INTO orders ...                   │      ┌───────────────┐       ┌───────┐
│   INSERT INTO outbox (id, aggregate_id,    │ ───▶ │ Message Relay │ ───▶  │ Kafka │
│        type, payload, created_at)          │      │ (poller / CDC)│       └───────┘
│  COMMIT (nguyên tử)                        │      └───────────────┘
└────────────────────────────────────────────┘
```

Đi theo sơ đồ:
1. Trong một transaction, Order Service insert vào bảng `orders` và insert một dòng vào bảng `outbox`. Commit nguyên tử.
2. Message relay (một poller hoặc CDC, xem 9.3 và 9.4) phát hiện dòng mới trong `outbox`.
3. Relay gửi event lên Kafka, rồi đánh dấu dòng đó đã gửi (hoặc xóa).

Đối chiếu với các kịch bản lỗi: transaction rollback thì dòng outbox cũng biến mất, không có event ma. Ứng dụng crash sau commit thì dòng outbox vẫn nằm trong DB, relay sẽ gửi sau, không mất event.

```java
@Entity
@Table(name = "outbox")
public class OutboxEvent {
    @Id private UUID id;                 // dùng làm eventId để consumer chống trùng
    private String aggregateType;        // "Order" → dùng để định tuyến topic
    private String aggregateId;          // dùng làm Kafka key → giữ thứ tự theo aggregate
    private String type;                 // "OrderPlaced"
    @Column(columnDefinition = "jsonb") private String payload;
    private Instant createdAt;
    protected OutboxEvent() {}
    public OutboxEvent(String aggregateType, String aggregateId, String type, String payload) {
        this.id = UUID.randomUUID(); this.aggregateType = aggregateType; this.aggregateId = aggregateId;
        this.type = type; this.payload = payload; this.createdAt = Instant.now();
    }
}

@Service
public class OrderService {
    private final OrderRepository orders;
    private final OutboxRepository outbox;
    private final ObjectMapper mapper;

    public OrderService(OrderRepository orders, OutboxRepository outbox, ObjectMapper mapper) {
        this.orders = orders; this.outbox = outbox; this.mapper = mapper;
    }

    @Transactional
    public Order placeOrder(PlaceOrderCommand cmd) throws JsonProcessingException {
        Order order = orders.save(Order.create(cmd));
        var payload = mapper.writeValueAsString(new OrderPlacedPayload(order.getId(), order.getTotal()));
        outbox.save(new OutboxEvent("Order", order.getId().toString(), "OrderPlaced", payload));
        return order;   // cả hai INSERT commit cùng nhau hoặc rollback cùng nhau
    }
}
```

> 💡 **Liên hệ .NET**: MassTransit Transactional Outbox, NServiceBus Outbox và thư viện CAP (DotNetCore.CAP) cài đặt sẵn pattern này. Phía Spring, **Spring Modulith event publication registry** là một dạng outbox trong cùng process.

### 9.3. Relay kiểu 1: Polling publisher

Cách đơn giản nhất: một job định kỳ đọc bảng outbox và gửi lên Kafka.

```java
@Component
public class OutboxPoller {
    private final OutboxRepository outbox;
    private final KafkaTemplate<String, String> kafka;

    public OutboxPoller(OutboxRepository outbox, KafkaTemplate<String, String> kafka) {
        this.outbox = outbox; this.kafka = kafka;
    }

    @Scheduled(fixedDelay = 500)
    @SchedulerLock(name = "outboxPoller")   // ShedLock: chỉ một instance chạy (hoặc dùng SKIP LOCKED để chạy song song)
    @Transactional
    public void publish() {
        // SELECT ... ORDER BY created_at LIMIT 100 FOR UPDATE SKIP LOCKED
        for (OutboxEvent e : outbox.lockNextBatch(100)) {
            // join() để chắc chắn broker đã nhận trước khi xóa; đơn giản nhưng chậm, có thể gom batch
            kafka.send("order-events", e.getAggregateId(), e.getPayload()).join();
            outbox.delete(e);       // hoặc đánh dấu published_at
        }
    }
}
```

Đặc điểm của polling publisher:
- Dễ cài đặt, không cần thêm hạ tầng.
- Có **độ trễ** bằng chu kỳ poll, và tạo **tải đều đặn** lên DB.
- Vẫn chỉ là **at-least-once**: nếu crash sau khi gửi Kafka nhưng trước khi xóa dòng outbox, lần poll sau sẽ gửi lại. Vì vậy **consumer phải idempotent** (Phần 6), và dùng `id` của outbox làm eventId.
- Thứ tự: xử lý tuần tự theo `created_at` cho cùng một aggregate. Nếu chạy nhiều instance song song với `SKIP LOCKED`, các event của cùng aggregate có thể bị gửi lệch thứ tự (xem câu Q21).

### 9.4. Relay kiểu 2: CDC với Debezium

**CDC** (Change Data Capture, bắt thay đổi dữ liệu) là kỹ thuật đọc **transaction log** của database, nơi DB ghi lại mọi thay đổi trước khi áp dụng (PostgreSQL WAL qua logical decoding, MySQL binlog, Oracle LogMiner, SQL Server CDC), và biến mỗi thay đổi thành một event. **Debezium** là công cụ CDC mã nguồn mở phổ biến nhất.

```
PostgreSQL WAL ──▶ Debezium connector (chạy trên Kafka Connect) ──▶ Kafka topic
```

Áp dụng cho outbox:
1. Ứng dụng insert vào bảng outbox như ở 9.2.
2. PostgreSQL ghi thay đổi đó vào WAL.
3. Debezium connector đọc WAL, thấy một dòng mới trong bảng outbox.
4. **Outbox Event Router** (một **SMT**, Single Message Transform, tức bước biến đổi message của Kafka Connect) định tuyến event tới topic theo cột `aggregatetype`, dùng `aggregateid` làm key và `payload` làm value.

Debezium có thể chạy trên Kafka Connect, dạng Debezium Server (đẩy tới Kinesis, Pub/Sub, Redis...), hoặc nhúng vào ứng dụng Java qua Debezium Engine.

Ưu điểm: độ trễ thấp, không phải poll DB, giữ đúng thứ tự commit, không cần sửa code ứng dụng. Thậm chí bảng outbox có thể **xóa dòng ngay sau khi insert** (trong cùng transaction), vì Debezium đọc từ log chứ không đọc bảng, nên bảng không bao giờ phình to.

Nhược điểm: thêm hạ tầng (Kafka Connect), cần quyền đọc replication log, và chi phí vận hành.

> ⚠️ Lỗi production kinh điển với PostgreSQL: Debezium dùng một **replication slot**. Khi connector dừng (bị lỗi, bị tắt), PostgreSQL vẫn phải giữ lại toàn bộ WAL kể từ vị trí slot đã đọc tới, để connector đọc tiếp khi sống lại. Nếu connector dừng lâu, **WAL phình to và làm đầy disk** của database. Phải giám sát độ trễ của replication slot.

| | Polling publisher | CDC (Debezium) |
|---|---|---|
| Độ trễ | Theo chu kỳ poll (mili giây tới giây) | Gần real-time |
| Tải lên DB | Có, do query liên tục | Thấp, chỉ đọc log |
| Hạ tầng | Không cần thêm | Kafka Connect và connector |
| Độ phức tạp | Thấp | Trung bình tới cao |

> ⚠️ Có thể dùng CDC **trực tiếp trên bảng nghiệp vụ** (không qua outbox), nhưng làm vậy sẽ biến schema nội bộ của bảng thành contract với bên ngoài: đổi tên một cột là vỡ consumer. Nên dùng outbox để publish những event được **thiết kế có chủ đích**.

**Khi phỏng vấn, trả lời gọn như sau:** *"Ghi DB rồi gửi Kafka là dual-write: có thể sinh event ma khi DB rollback, hoặc mất event khi crash sau commit, và gửi sau commit cũng không cứu được trường hợp crash. Transactional Outbox giải quyết bằng cách ghi event vào bảng outbox trong cùng transaction với dữ liệu nghiệp vụ, rồi một relay đẩy lên broker. Relay có thể là poller, đơn giản nhưng có độ trễ và tải DB, hoặc CDC bằng Debezium đọc WAL, độ trễ thấp nhưng phải vận hành Kafka Connect và giám sát replication slot. Cả hai đều at-least-once nên consumer phải idempotent."*

---

## Phần 10: Eventual consistency, CQRS & Event Sourcing

### 10.1. Eventual consistency

**Bài toán.** Khách vừa đặt hàng xong, bấm sang trang "đơn hàng của tôi" thì không thấy đơn. Vài giây sau tải lại thì thấy. Vì sao? Vì trang "đơn hàng của tôi" đọc từ một read model được cập nhật qua event, và event chưa kịp tới.

**Eventual consistency** (nhất quán sau cùng) là cam kết: nếu không có cập nhật mới, thì **cuối cùng** mọi bản sao dữ liệu sẽ hội tụ về cùng một giá trị. Trong microservices, nó có nghĩa là: sau khi đặt đơn, `shipping-service` có thể chưa thấy đơn trong vài trăm mili giây.

Đây không chỉ là vấn đề kỹ thuật mà còn là vấn đề **sản phẩm**. Các cách xử lý:
1. **UI hiển thị trạng thái trung gian** ("Đơn đang được xử lý"), và cập nhật khi có kết quả qua polling, WebSocket hoặc SSE.
2. **Read-your-writes** (đọc được thứ mình vừa ghi): sau khi ghi, với **chính người dùng đó**, đọc từ nguồn chính (write model) thay vì read model; hoặc trả luôn dữ liệu vừa ghi trong response để UI hiển thị.
3. Thiết kế consumer idempotent và có **reconciliation job** (job đối soát định kỳ) để phát hiện và sửa dữ liệu lệch.
4. **Đặt kỳ vọng nghiệp vụ** rõ ràng: "đơn được xác nhận trong vòng 1 phút", thay vì hứa "ngay lập tức".

### 10.2. CQRS (Command Query Responsibility Segregation)

**Bài toán.** Màn hình "lịch sử đơn hàng" cần hiển thị tên khách, tên sản phẩm, trạng thái giao hàng, trạng thái thanh toán. Dữ liệu này nằm ở 4 service khác nhau. Gọi 4 service mỗi lần tải trang thì chậm và mong manh. Ngay cả trong một service, model tối ưu cho việc ghi (chuẩn hóa, kiểm tra ràng buộc nghiệp vụ) thường rất khác model tối ưu cho việc đọc (gom sẵn, phẳng).

**CQRS** tách hệ thống thành hai phía:
- **Model ghi** (command side): nhận lệnh, kiểm tra các **invariant** (quy tắc nghiệp vụ luôn phải đúng, ví dụ "không được rút quá số dư"), lưu dữ liệu chuẩn hóa.
- **Model đọc** (query side): dữ liệu được **denormalize** (gom sẵn, trùng lặp có chủ đích) để mỗi màn hình đọc bằng một truy vấn đơn giản.

```
Command ──▶ Write model (PostgreSQL, aggregate) ──event──▶ Projector ──▶ Read model (Elasticsearch / Redis / bảng view)
Query   ──────────────────────────────────────────────────────────────▶ Read model
```

Đọc sơ đồ: lệnh ghi đi vào write model. Mỗi thay đổi sinh ra event. Một **projector** nghe event và cập nhật read model (có thể là Elasticsearch để tìm kiếm, Redis, hay một bảng view). Truy vấn đọc thẳng từ read model. Vì read model được cập nhật qua event, nó **eventually consistent** so với write model.

Có hai mức áp dụng:
- **Mức nhẹ**: cùng một database, chỉ tách class service và DTO cho đọc và ghi (phía đọc dùng projection, native SQL). Không có eventual consistency.
- **Mức nặng**: database riêng cho phía đọc, đồng bộ qua event, chấp nhận eventual consistency.

Nên dùng khi: tỉ lệ đọc/ghi chênh lệch lớn, có truy vấn phức tạp xuyên nhiều service (dùng read model thay cho API composition), cần full-text search. **Không nên dùng** cho CRUD đơn giản, vì chỉ thêm độ phức tạp vô ích.

### 10.3. Event Sourcing

**Bài toán.** Bảng `account` chỉ lưu `balance = 500`. Khách khiếu nại "sao tôi chỉ còn 500?". Bạn không có cách nào biết số dư đã đi tới 500 qua những giao dịch nào, trừ khi có bảng log riêng (mà bảng log đó có thể lệch với bảng chính).

**Event Sourcing** đảo ngược cách lưu trữ: **không lưu trạng thái hiện tại**, mà lưu **chuỗi event bất biến** đã xảy ra với đối tượng. Trạng thái hiện tại được tính ra bằng cách **replay** (phát lại) các event từ đầu, về mặt hàm là một phép "fold". Ví dụ: `AccountOpened`, `MoneyDeposited(1000)`, `MoneyWithdrawn(500)` cho ra số dư 500, và bạn có toàn bộ lịch sử.

> 💡 **Hình dung đời thường**: event sourcing giống **sổ cái kế toán** hay **sao kê ngân hàng**. Ngân hàng không chỉ ghi "số dư 500"; họ ghi từng giao dịch, và số dư là tổng của các giao dịch. Muốn sửa sai thì ghi thêm một bút toán điều chỉnh, không bao giờ tẩy xóa dòng cũ.

```java
// Aggregate tái tạo trạng thái từ event
public class BankAccount {
    private String id;
    private long balance;
    private final List<Object> pendingEvents = new ArrayList<>();

    public static BankAccount rehydrate(List<Object> history) {
        BankAccount acc = new BankAccount();
        history.forEach(acc::apply);       // replay từng event để dựng lại trạng thái
        return acc;
    }

    public void withdraw(long amount) {
        if (amount > balance) throw new IllegalStateException("Số dư không đủ");  // kiểm invariant trên state hiện tại
        raise(new MoneyWithdrawn(id, amount));
    }

    private void raise(Object event) { apply(event); pendingEvents.add(event); }  // áp dụng + ghi nhận để lưu

    private void apply(Object event) {
        switch (event) {                   // pattern matching cho switch: Java 21
            case AccountOpened e -> { this.id = e.accountId(); this.balance = 0; }
            case MoneyDeposited e -> this.balance += e.amount();
            case MoneyWithdrawn e -> this.balance -= e.amount();
            default -> throw new IllegalArgumentException("Event lạ: " + event);
        }
    }
    public List<Object> pendingEvents() { return pendingEvents; }
}
record AccountOpened(String accountId) {}
record MoneyDeposited(String accountId, long amount) {}
record MoneyWithdrawn(String accountId, long amount) {}
```

Đi qua luồng xử lý một lệnh rút tiền:
1. Tải lịch sử event của tài khoản từ event store, gọi `rehydrate` để dựng lại trạng thái (số dư 1000).
2. Gọi `withdraw(300)`: kiểm tra invariant trên trạng thái hiện tại, hợp lệ nên sinh event `MoneyWithdrawn(300)`.
3. `raise` vừa áp dụng event lên trạng thái (số dư thành 700) vừa thêm vào `pendingEvents`.
4. Lưu `pendingEvents` vào event store. Không có dòng nào bị UPDATE; chỉ có append.

Các khái niệm đi kèm:
- **Event store**: nơi lưu event, chỉ ghi thêm, có **optimistic concurrency theo version của stream** (khi ghi, gửi kèm "expected version"; nếu stream đã có event mới hơn thì ghi thất bại, tránh hai lệnh đồng thời ghi đè nhau). Ví dụ: EventStoreDB, Axon Server, hoặc bảng PostgreSQL tự thiết kế.

> ⚠️ Kafka **không** phải là event store tốt cho aggregate: nó không đọc hiệu quả được "mọi event của tài khoản 123" (phải quét cả partition), và không có optimistic concurrency theo từng stream.

- **Snapshot**: lưu trạng thái sau mỗi N event, để khi tải không phải replay từ event đầu tiên.
- **Projection**: dựng read model từ event, thường đi cùng CQRS.

Ưu điểm: audit trail đầy đủ, "du hành thời gian" (xem trạng thái tại bất kỳ thời điểm nào), dễ debug, có thể dựng read model mới từ toàn bộ lịch sử.

Nhược điểm:
- Phức tạp, khó học.
- **Schema evolution của event**: event đã lưu thì bất biến, nên khi cấu trúc event thay đổi, phải viết **upcaster** để chuyển event cũ sang dạng mới lúc đọc.
- **GDPR**: yêu cầu xóa dữ liệu cá nhân mâu thuẫn với log bất biến. Giải pháp thường dùng là **crypto-shredding**: mã hóa dữ liệu cá nhân bằng khóa riêng cho từng người, khi cần "xóa" thì hủy khóa.
- Truy vấn trạng thái hiện tại phải đi qua projection.

Framework Java phổ biến: **Axon Framework**.

**Khi phỏng vấn, trả lời gọn như sau:** *"Eventual consistency nghĩa là các bản sao sẽ hội tụ sau một khoảng thời gian, và tôi xử lý cả ở tầng sản phẩm bằng trạng thái trung gian, read-your-writes và job đối soát. CQRS tách model ghi, nơi kiểm tra invariant, khỏi model đọc được denormalize; mức nặng thì read model được cập nhật qua event. Event sourcing lưu chuỗi event bất biến thay vì trạng thái hiện tại, cho audit đầy đủ nhưng phức tạp về schema evolution và GDPR. Tôi chỉ dùng event sourcing cho vài bounded context thật sự cần audit như sổ cái, không dùng cho CRUD."*

---

## Phần 11: Distributed lock — Redis/Redisson, ShedLock

### 11.1. Bài toán: nhiều instance cùng làm một việc

Bạn có một `@Scheduled` job gửi báo cáo lúc 2 giờ sáng. Ở môi trường dev chỉ có một instance, mọi thứ ổn. Lên production, service chạy 3 instance, và khách nhận **3 email báo cáo** giống nhau. Hoặc: hai instance cùng gọi API của đối tác để đồng bộ một đơn, và đối tác ghi nhận hai lần.

**Distributed lock** (khóa phân tán) là khóa mà nhiều process trên nhiều máy cùng tôn trọng, để tại một thời điểm chỉ một process được làm một việc. Các tình huống cần:
- Nhiều instance cùng chạy `@Scheduled` job, chỉ một instance được chạy.
- Tránh xử lý đồng thời cùng một tài nguyên nằm ngoài DB, ví dụ chỉ gọi API bên thứ ba một lần.

> ⚠️ Trước khi dùng distributed lock, hãy cân nhắc những công cụ đơn giản và an toàn hơn: **DB lock** (`SELECT ... FOR UPDATE`, optimistic `@Version`), **unique constraint**, hoặc **partition key của Kafka** (mọi message cùng key được một consumer xử lý tuần tự, tự nhiên không có xử lý đồng thời).

### 11.2. Redis lock cơ bản

Lệnh Redis để lấy khóa:

```
SET lock:order:123 <random-token> NX PX 30000
```

Giải thích từng phần:
- `NX`: chỉ set nếu key **chưa tồn tại**. Nếu client khác đang giữ khóa, lệnh thất bại.
- `PX 30000`: key tự hết hạn sau 30.000 ms. Nếu client giữ khóa bị chết, khóa sẽ tự giải phóng thay vì bị giữ vĩnh viễn.
- `<random-token>`: một giá trị ngẫu nhiên duy nhất cho mỗi lần lấy khóa, để biết **ai** đang giữ khóa.

Khi giải phóng khóa, phải **kiểm tra token** (chỉ chủ khóa mới được xóa), và việc "kiểm tra rồi xóa" phải **nguyên tử**, nên dùng Lua script:

```lua
if redis.call("get", KEYS[1]) == ARGV[1] then
  return redis.call("del", KEYS[1])
else
  return 0
end
```

Vì sao phải kiểm tra token? Kịch bản lỗi khi dùng `DEL` trơn:
1. Client A lấy khóa với TTL 30 giây, nhưng xử lý mất 35 giây.
2. Ở giây thứ 30, khóa hết hạn. Client B lấy được khóa.
3. Ở giây thứ 35, A xử lý xong và gọi `DEL`, **xóa mất khóa của B**.
4. Client C lấy được khóa trong khi B vẫn đang chạy. Giờ B và C cùng làm việc đồng thời.

### 11.3. Redisson

**Redisson** là thư viện Redis cho Java, cung cấp khóa phân tán với API giống `java.util.concurrent.locks.Lock`, đã xử lý sẵn các chi tiết trên.

```java
@Service
public class InventoryLockService {
    private final RedissonClient redisson;

    public InventoryLockService(RedissonClient redisson) { this.redisson = redisson; }

    public void adjustStock(String sku, int delta) throws InterruptedException {
        RLock lock = redisson.getLock("lock:sku:" + sku);
        // tryLock(waitTime, unit) KHÔNG truyền leaseTime → bật watchdog tự gia hạn (mặc định 30s)
        if (!lock.tryLock(2, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Không lấy được lock cho " + sku);
        }
        try {
            doAdjust(sku, delta);
        } finally {
            if (lock.isHeldByCurrentThread()) lock.unlock();   // RLock là reentrant, gắn với thread
        }
    }
    private void doAdjust(String sku, int delta) { /* ... */ }
}
```

Những điểm cần nắm:
- **Watchdog**: nếu bạn **không** chỉ định `leaseTime`, Redisson khởi động một "chó canh" gia hạn khóa định kỳ (mỗi `lockWatchdogTimeout / 3`, mặc định timeout 30 giây) chừng nào client còn sống. Nhờ vậy khóa không hết hạn giữa chừng khi xử lý lâu (giải quyết kịch bản ở 11.2). Nếu client chết, không còn ai gia hạn, khóa tự hết hạn.
- Ngoài `RLock` còn có `RReadWriteLock`, `RSemaphore`, `RFencedLock` (bản mới), `RedissonMultiLock`.
- **`RLock` gắn với thread** đã lấy nó: gọi `unlock()` từ thread khác sẽ ném exception. Cẩn thận với code bất đồng bộ hoặc code chuyển thread giữa chừng.

### 11.4. Giới hạn an toàn: fencing token

Martin Kleppmann, trong bài "How to do distributed locking", chỉ ra một kịch bản mà TTL hay watchdog đều không cứu được:

1. Client A lấy khóa.
2. A bị **GC pause** (JVM dừng toàn bộ thread để dọn bộ nhớ) kéo dài 40 giây. Trong lúc pause, watchdog của A cũng bị dừng, không gia hạn được.
3. Khóa hết hạn. Client B lấy khóa và ghi dữ liệu vào storage.
4. A "tỉnh dậy", vẫn tưởng mình đang giữ khóa (nó không hề biết mình bị dừng), và **ghi đè** dữ liệu của B. Dữ liệu hỏng.

Vấn đề gốc là A không biết mình đã bị tạm dừng. **Giải pháp: fencing token** (token rào chắn):
1. Mỗi lần cấp khóa, hệ thống khóa trả về một **số tăng dần**: A nhận 33, B nhận 34.
2. Mỗi lần ghi vào storage, client gửi kèm token.
3. Storage nhớ token lớn nhất đã thấy và **từ chối** mọi lần ghi có token nhỏ hơn. Khi A tỉnh dậy và ghi với token 33, storage đã thấy 34 nên từ chối.

Trong DB, cột version với `UPDATE ... WHERE version = ?` đóng vai trò tương tự.

**Redlock** (thuật toán lấy khóa trên nhiều Redis master độc lập) bị Kleppmann phê bình vì phụ thuộc vào giả định về thời gian (đồng hồ không lệch, pause không quá dài). Kết luận thực dụng:
- Khóa để **hiệu quả** (tránh làm trùng việc, nếu có trùng thì cũng chỉ tốn công chứ không hỏng dữ liệu, ví dụ tránh gửi báo cáo hai lần): **Redis lock là đủ**.
- Khóa để **đúng đắn** (trùng là hỏng dữ liệu, ví dụ trừ tồn kho): dùng **transaction và constraint của DB**, hoặc hệ thống đồng thuận (ZooKeeper, etcd) **kèm fencing token**.

### 11.5. ShedLock cho `@Scheduled`

**ShedLock** là thư viện chuyên giải quyết đúng bài toán ở 11.1: đảm bảo một scheduled task chạy **tối đa một lần tại một thời điểm** trên toàn cụm. Lock được lưu trong JDBC, Redis, Mongo, ZooKeeper...

```java
@Configuration
@EnableScheduling
@EnableSchedulerLock(defaultLockAtMostFor = "10m")
public class SchedulerConfig {
    @Bean
    public LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(
                JdbcTemplateLockProvider.Configuration.builder()
                        .withJdbcTemplate(new JdbcTemplate(dataSource))
                        .usingDbTime()      // dùng giờ của DB, tránh lệch giờ giữa các node
                        .build());
    }
}

@Component
class ReportJob {
    @Scheduled(cron = "0 0 2 * * *")
    @SchedulerLock(name = "dailyReport",
                   lockAtMostFor = "30m",   // an toàn khi node chết giữa chừng: lock tự hết hạn sau 30 phút
                   lockAtLeastFor = "5m")   // tránh node khác chạy lại ngay nếu job chạy quá nhanh và giờ các node lệch nhau
    public void generate() { /* ... */ }
}
```

Cơ chế, từng bước:
1. Lúc 2 giờ sáng, cả 3 instance cùng kích hoạt `generate()`.
2. Trước khi chạy, ShedLock cố cập nhật dòng `dailyReport` trong bảng `shedlock(name, lock_until, locked_at, locked_by)`, đặt `lock_until` = bây giờ + 30 phút, với điều kiện `lock_until` hiện tại đã qua.
3. Chỉ một instance cập nhật thành công và chạy job; hai instance còn lại thấy lock đang được giữ nên **bỏ qua** lần chạy này (không chờ).
4. Job chạy xong, ShedLock đặt `lock_until` = thời điểm bắt đầu + `lockAtLeastFor` (nếu thời điểm đó còn ở tương lai), để instance khác có đồng hồ hơi lệch không chạy lại ngay.

Ý nghĩa hai tham số:
- **`lockAtMostFor`**: thời gian giữ khóa tối đa, phòng khi node đang chạy bị chết và không kịp nhả khóa. Nó **phải lớn hơn thời gian chạy dài nhất của job**; nếu không, khóa hết hạn khi job còn đang chạy và một node khác sẽ chạy song song.
- **`lockAtLeastFor`**: thời gian giữ khóa tối thiểu, tránh trường hợp job chạy xong quá nhanh (vài trăm ms) và một node có đồng hồ chậm hơn vài giây lại kích hoạt và chạy lần nữa.

> ⚠️ ShedLock **không phải** scheduler phân tán: nó không chia việc giữa các node, không retry khi job lỗi. Nếu cần lập lịch phân tán thực thụ, dùng Quartz ở chế độ clustered (JDBC JobStore), db-scheduler, hoặc Kubernetes CronJob.

**Khi phỏng vấn, trả lời gọn như sau:** *"Trước khi dùng distributed lock tôi ưu tiên DB lock, unique constraint hoặc partition key của Kafka. Với Redis, lấy khóa bằng `SET NX PX` kèm token ngẫu nhiên, giải phóng bằng Lua script kiểm tra token; Redisson có watchdog tự gia hạn khi xử lý lâu. Nhưng GC pause có thể làm hai client cùng tưởng mình giữ khóa, nên với yêu cầu đúng đắn phải có fencing token ở storage hoặc dùng ràng buộc của DB. Còn để `@Scheduled` chỉ chạy trên một node thì tôi dùng ShedLock, với `lockAtMostFor` lớn hơn thời gian chạy dài nhất của job."*

---

## Góc nhìn từ .NET

| Java | .NET | Ghi chú |
|---|---|---|
| Spring Kafka (`@KafkaListener`, `KafkaTemplate`) | Confluent.Kafka (`IConsumer`, `IProducer`) | .NET thường tự viết vòng `Consume()` trong `BackgroundService`; Spring cung cấp sẵn container, error handler, retry topic |
| Spring AMQP (`@RabbitListener`, `RabbitTemplate`) | RabbitMQ.Client, MassTransit | MassTransit trừu tượng hóa cả RabbitMQ lẫn các broker khác |
| Spring Cloud Stream | MassTransit / NServiceBus (trừu tượng hóa broker) | MassTransit có sẵn Saga state machine, Outbox, Inbox, rất mạnh |
| Transactional Outbox (tự viết / Spring Modulith / Debezium) | MassTransit Transactional Outbox, NServiceBus Outbox, CAP (DotNetCore.CAP) | Phía .NET có nhiều thư viện "đóng gói sẵn" hơn |
| Axon Framework | Marten (event store trên PostgreSQL), EventStoreDB client | Cùng mô hình aggregate, event store, projection |
| JTA / `JtaTransactionManager` | `TransactionScope` với MSDTC | `TransactionScope` có thể leo thang lên distributed transaction, cùng lý do để tránh |
| ShedLock | Hangfire (distributed lock), Quartz.NET clustered | Cùng mục đích chạy job một lần trên cụm |
| Redisson | StackExchange.Redis + RedLock.net | Cùng giới hạn an toàn, cần fencing token khi cần đúng đắn |
| `@Transactional` + `@TransactionalEventListener` | EF Core `SaveChanges` + dispatch domain event | Cả hai đều gặp dual-write nếu publish ra broker sau commit |

Những khác biệt quan trọng nhất:

**`@Transactional` không bao được Kafka.** Dev .NET quen với `TransactionScope`, nơi mọi tài nguyên tham gia đều có thể được bao trong một giao dịch (kể cả leo thang lên MSDTC). Trong Spring, gửi Kafka bên trong một method `@Transactional` **không** bị thu hồi khi DB rollback. Kể cả khi bật Kafka transaction, transaction Kafka và transaction DB vẫn là hai giao dịch độc lập. Đây là lý do Outbox là kiến thức bắt buộc.

**Mức độ "có sẵn".** Hệ sinh thái .NET có MassTransit và NServiceBus đóng gói sẵn saga, outbox, inbox trong một framework. Phía Java, Spring Kafka cho bạn container, error handler và retry topic rất tốt, nhưng outbox và saga thường phải tự ghép từ các mảnh: Spring Modulith, Debezium, Temporal, hoặc tự viết state machine.

**Vòng lặp consumer.** Với Confluent.Kafka trong .NET, bạn tự viết vòng `Consume()` trong `BackgroundService` và tự quyết định khi nào commit. Spring Kafka ẩn vòng lặp đó trong listener container: bạn chỉ viết method, và quy tắc "return bình thường là commit, ném exception là gọi error handler" thay cho code tự viết.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Topic, partition, offset là gì?**
<details><summary>Đáp án</summary>

Topic là một luồng message logic; partition là một log chỉ ghi thêm, là đơn vị song song và đơn vị đảm bảo thứ tự; offset là số thứ tự tăng dần của record bên trong một partition.

Consumer group tự quản lý offset của mình (commit vào topic `__consumer_offsets`), và có thể đọc lại dữ liệu cũ bằng cách seek về offset trước đó. Offset chỉ có nghĩa trong một partition. Xem Phần 2.1.

Điểm cộng: nói rõ message không bị xóa khi đọc mà theo retention; log compaction giữ bản mới nhất cho mỗi key, dùng tombstone để xóa key.

</details>

**Q2. Consumer group hoạt động thế nào? 10 consumer cho topic 6 partition thì sao?**
<details><summary>Đáp án</summary>

Trong một group, mỗi partition được gán cho đúng một consumer; với 10 consumer và 6 partition thì 4 consumer ngồi không.

Muốn tăng mức song song phải tăng số partition, nhưng phải cẩn thận vì mapping key sang partition sẽ thay đổi. Các group khác nhau đọc độc lập, mỗi group có offset riêng, nên cùng một message được mọi group nhận. Xem Phần 2.3.

Điểm cộng: giải thích lý do của quy tắc "một partition một consumer" là để giữ thứ tự trong partition.

</details>

**Q3. Kafka đảm bảo thứ tự message thế nào?**
<details><summary>Đáp án</summary>

Kafka chỉ đảm bảo thứ tự trong một partition; muốn các message liên quan theo thứ tự thì dùng key nghiệp vụ (orderId, customerId) để chúng vào cùng partition.

Ngoài ra cần bật idempotent producer để retry không đảo thứ tự (giữ được thứ tự với tối đa 5 request in-flight), và phía consumer không xử lý song song các record cùng key. Xem Phần 2.5.

Điểm cộng: nhắc Confluent Parallel Consumer khi cần song song nhiều hơn số partition mà vẫn giữ thứ tự theo key.

</details>

**Q4. `acks=0`, `1`, `all` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`acks=0` không chờ xác nhận; `acks=1` chờ leader ghi xong; `acks=all` chờ mọi replica trong ISR ghi xong.

`acks=1` có thể mất dữ liệu nếu leader chết trước khi follower sao chép. `acks=all` phải đi kèm `min.insync.replicas=2` và replication factor 3 để không mất dữ liệu khi một broker chết, vì nếu ISR chỉ còn mỗi leader thì "mọi replica trong ISR" chỉ là một replica. Từ Kafka 3.0, mặc định là `acks=all` và bật idempotence. Xem Phần 2.6.

Điểm cộng: nhắc `unclean.leader.election.enable=false` để Kafka không bầu replica thiếu dữ liệu làm leader.

</details>

**Q5. At-most-once, at-least-once, exactly-once?**
<details><summary>Đáp án</summary>

At-most-once là commit trước rồi xử lý, có thể mất; at-least-once là xử lý rồi mới commit, có thể trùng; exactly-once trọn vẹn chỉ có với Kafka transaction trong luồng Kafka sang Kafka.

Khi consumer có side effect ra ngoài (ghi DB, gọi API), Kafka không bao được, nên thực tế dùng at-least-once cộng idempotent consumer, gọi là effectively-once. Xem Phần 3.

Điểm cộng: chủ động nói rằng exactly-once không giải quyết được duplicate khi có side effect ngoài Kafka.

</details>

**Q6. Các loại exchange trong RabbitMQ?**
<details><summary>Đáp án</summary>

Có bốn loại: Direct (khớp chính xác routing key), Topic (khớp mẫu với `*` và `#`), Fanout (phát tới mọi queue đã bind) và Headers (khớp theo header); ngoài ra có default exchange.

Producer luôn gửi vào exchange, exchange định tuyến tới queue theo binding. Message không định tuyến được tới queue nào sẽ bị bỏ, trừ khi producer đặt cờ `mandatory` (message được trả lại cho producer) hoặc exchange có cấu hình alternate exchange. Xem Phần 4.1.

Điểm cộng: biết quorum queue là lựa chọn khuyến nghị cho độ bền, và mirrored queue đã bị loại ở RabbitMQ 4.0.

</details>

**Q7. Saga là gì?**
<details><summary>Đáp án</summary>

Saga là chuỗi local transaction, mỗi bước phát event hoặc command kích hoạt bước sau; nếu một bước lỗi thì chạy compensating transaction theo chiều ngược lại.

Có hai kiểu: choreography (các service tự nghe event, không có điều phối trung tâm) và orchestration (một coordinator điều khiển). Saga thiếu isolation, nên cần semantic lock như trạng thái PENDING. Xem Phần 8.

Điểm cộng: nhắc khái niệm pivot transaction và yêu cầu compensation phải idempotent, retry được.

</details>

**Q8. Dead Letter Topic/Queue dùng làm gì?**
<details><summary>Đáp án</summary>

DLT/DLQ là nơi chứa những message xử lý thất bại sau khi hết lượt retry, hoặc gặp lỗi không thể retry (poison pill), để chúng không chặn luồng chính.

DLT không phải "thùng rác": cần giám sát, cảnh báo khi có message vào, và có công cụ replay để gửi lại message về topic gốc sau khi đã sửa lỗi. Trong Spring Kafka, `DeadLetterPublishingRecoverer` gửi record sang `<topic>-dlt` kèm header chứa thông tin exception. Xem Phần 5.4.

Điểm cộng: nói về việc phân loại lỗi trong DLT trước khi replay, không replay mù quáng.

</details>

### Trung cấp

**Q9. Rebalancing là gì? Gây vấn đề gì và giảm thiểu thế nào?**
<details><summary>Đáp án</summary>

Rebalancing là việc phân chia lại partition giữa các consumer khi thành viên của group thay đổi; nó có thể làm ngừng xử lý và gây xử lý lại message chưa commit.

Vấn đề: với giao thức eager, cả group ngừng xử lý; message chưa commit bị xử lý lại; và nếu xử lý chậm vượt `max.poll.interval.ms`, consumer bị đá ra liên tục tạo vòng lặp rebalance. Giảm thiểu: dùng `CooperativeStickyAssignor`, static membership (`group.instance.id`), giảm `max.poll.records`, xử lý nhanh, commit đúng lúc, shutdown êm (graceful). Kafka 4.0 có giao thức consumer mới (KIP-848) do broker điều phối. Xem Phần 2.4.

Điểm cộng: kể kịch bản `max.poll.interval.ms` bị vượt, vì đây là lỗi production thật mà nhiều người từng gặp.

</details>

**Q10. Idempotent producer hoạt động thế nào? Có giải quyết duplicate hoàn toàn không?**
<details><summary>Đáp án</summary>

Broker cấp Producer ID, producer gắn sequence number cho mỗi batch theo từng partition, và broker bỏ batch trùng khi producer retry; nhưng nó **không** giải quyết duplicate hoàn toàn.

Nó chỉ chống trùng do retry ở tầng mạng trong một phiên producer. Nó không chống được trùng khi ứng dụng gửi lại cùng nghiệp vụ, khi producer restart (nhận PID mới), và không liên quan gì tới trùng ở phía consumer (do rebalance, commit lỗi). Vì vậy vẫn cần idempotent consumer. Xem Phần 2.7.

Điểm cộng: phân biệt rõ "trùng ở tầng ghi vào Kafka" và "trùng ở tầng xử lý nghiệp vụ".

</details>

**Q11. Thiết kế idempotent consumer?**
<details><summary>Đáp án</summary>

Producer sinh eventId duy nhất; trong cùng transaction DB với nghiệp vụ, consumer ghi eventId vào bảng processed_message có khóa unique, nếu trùng thì bỏ qua.

Các cách khác: unique constraint trên business key, cập nhật bằng giá trị tuyệt đối, kiểm tra version (còn xử lý được event đến sai thứ tự). Bảng processed_message cần được dọn theo TTL, với TTL lớn hơn cửa sổ thời gian có thể nhận trùng. Không dùng offset làm id chống trùng. Xem Phần 6.

Điểm cộng: nêu bẫy PostgreSQL đánh dấu transaction là aborted sau lỗi constraint, nên dùng `INSERT ... ON CONFLICT DO NOTHING`.

</details>

**Q12. Dual-write problem là gì? Giải quyết thế nào?**
<details><summary>Đáp án</summary>

Ghi DB và gửi broker là ghi vào hai hệ thống không thể nguyên tử với nhau, nên có thể mất event hoặc sinh event ma; giải pháp chuẩn là Transactional Outbox.

Outbox: ghi event vào bảng outbox trong cùng transaction với dữ liệu nghiệp vụ, rồi relay bằng polling hoặc CDC (Debezium) đẩy sang broker; consumer idempotent vì relay là at-least-once. Một hướng khác là Event Sourcing, nơi event store chính là nguồn sự thật và event được publish từ đó. Xem Phần 9.

Điểm cộng: giải thích vì sao `@TransactionalEventListener(AFTER_COMMIT)` vẫn không đủ (crash ngay sau commit vẫn mất event).

</details>

**Q13. `DefaultErrorHandler` và `@RetryableTopic` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`DefaultErrorHandler` retry kiểu blocking, seek lại trên cùng partition nên giữ thứ tự nhưng chặn các message sau; `@RetryableTopic` retry kiểu non-blocking qua các topic retry riêng, không chặn nhưng mất thứ tự.

Cả hai đều kết thúc bằng DLT khi hết lượt. Blocking retry dài còn có nguy cơ vượt `max.poll.interval.ms`. Chọn theo yêu cầu thứ tự: bắt buộc giữ thứ tự theo key thì dùng blocking. Xem Phần 5.4 và 5.5.

Điểm cộng: nêu ví dụ cụ thể về mất thứ tự (`OrderCancelled` được xử lý trước `OrderCreated`).

</details>

**Q14. Khi nào chọn Kafka, khi nào RabbitMQ?**
<details><summary>Đáp án</summary>

Kafka cho event streaming, replay, nhiều consumer group, throughput cao, CDC và event sourcing/analytics; RabbitMQ cho task queue, định tuyến linh hoạt, tính năng theo từng message (TTL, priority), request-reply và độ trễ thấp cho từng message.

Khác biệt gốc là mô hình: Kafka là log mà consumer tự đọc theo offset và đọc lại được; RabbitMQ đẩy message và xóa khi được ack. RabbitMQ thường vận hành nhẹ hơn với hệ thống vừa phải. Nhiều hệ thống dùng cả hai. Xem Phần 4.2.

Điểm cộng: nhắc RabbitMQ Streams (3.9+) thu hẹp khoảng cách về khả năng đọc lại.

</details>

**Q15. Vì sao không dùng 2PC giữa các microservice?**
<details><summary>Đáp án</summary>

Vì 2PC chặn (khóa giữ suốt hai pha, participant treo ở trạng thái in-doubt khi coordinator chết), giảm availability, tăng latency, và broker cùng nhiều NoSQL/REST không hỗ trợ XA.

Nó còn tạo coupling chặt vì mọi service phải tham gia một transaction manager. Thay vào đó dùng Saga, Outbox và idempotency, chấp nhận eventual consistency. Xem Phần 7.

Điểm cộng: liên hệ `TransactionScope` leo thang lên MSDTC trong .NET là cùng một cơ chế.

</details>

**Q16. Choreography hay orchestration?**
<details><summary>Đáp án</summary>

Choreography cho luồng ngắn, ít bước, các team độc lập; orchestration khi luồng dài, nhiều nhánh, cần theo dõi trạng thái, timeout và compensation phức tạp.

Choreography có coupling lỏng nhưng luồng nghiệp vụ bị rải rác và khó trả lời "đơn đang ở bước nào". Orchestration tập trung luồng vào một state machine, dễ quan sát, nhưng cần tránh biến orchestrator thành god service. Có thể kết hợp: orchestration trong một bounded context, choreography giữa các context. Xem Phần 8.2 và 8.3.

Điểm cộng: kể tên công cụ orchestration như Temporal, Camunda, và nhắc saga cần timeout.

</details>

**Q17. ShedLock giải quyết vấn đề gì? `lockAtMostFor` và `lockAtLeastFor`?**
<details><summary>Đáp án</summary>

ShedLock đảm bảo một `@Scheduled` job chỉ chạy trên một node tại một thời điểm khi service scale nhiều instance.

`lockAtMostFor` là thời gian giữ khóa tối đa, phòng khi node chết không nhả khóa, và phải lớn hơn thời gian chạy dài nhất của job. `lockAtLeastFor` là thời gian giữ khóa tối thiểu, tránh việc job chạy xong quá nhanh rồi một node có đồng hồ lệch chạy lại. Xem Phần 11.5.

Điểm cộng: biết ShedLock không phải scheduler phân tán (không chia việc, không retry), và dùng `usingDbTime()` để tránh lệch giờ.

</details>

### Senior

**Q18. Thiết kế luồng đặt hàng với Order, Inventory, Payment đảm bảo nhất quán.**
<details><summary>Đáp án</summary>

Dùng saga (orchestration hoặc choreography), mọi message đi qua outbox, mọi consumer idempotent, và payment đóng vai trò pivot.

Chi tiết:
- Order Service tạo đơn `PENDING` và ghi outbox `OrderCreated` trong cùng một transaction.
- Saga: `ReserveInventory` → `InventoryReserved` → `ProcessPayment` (idempotency key = orderId) → `PaymentCompleted` → đơn chuyển `APPROVED`.
- Payment lỗi thì `ReleaseInventory` rồi đơn chuyển `REJECTED`.
- Mọi message qua outbox và Debezium; mọi consumer idempotent; Kafka key = orderId để giữ thứ tự theo đơn.
- Có timeout cho saga, reconciliation job, DLT có cảnh báo; UI hiển thị trạng thái và cập nhật qua SSE hoặc polling.
- Payment là pivot: đặt sau inventory (bù được) và trước shipping (retriable).

Điểm cộng: giải thích được vì sao payment là pivot và vì sao thứ tự các bước được sắp như vậy.

</details>

**Q19. Consumer bị lag tăng liên tục, bạn xử lý thế nào?**
<details><summary>Đáp án</summary>

Trước hết chẩn đoán nguyên nhân (tải tăng, consumer chậm, rebalance liên tục, poison pill hay partition nóng), sau đó mới chọn cách xử lý tương ứng.

Kiểm tra: tốc độ produce có tăng đột biến không? Consumer chậm do downstream (DB, API)? Có rebalance liên tục không (log "rebalance", vượt `max.poll.interval.ms`)? Có poison pill gây retry vô hạn không? Có partition nóng do key bị lệch (skew) không?

Xử lý: scale consumer tới bằng số partition; tăng partition (cân nhắc ảnh hưởng thứ tự); tối ưu xử lý (batch insert, batch listener); tách phần xử lý nặng; sửa key bị lệch; đưa poison pill vào DLT; nếu cần song song nhiều hơn mà vẫn giữ thứ tự theo key thì dùng Parallel Consumer.

Điểm cộng: nhắc rằng thêm consumer vượt quá số partition không giúp gì.

</details>

**Q20. Làm sao đảm bảo exactly-once khi consumer Kafka ghi vào PostgreSQL?**
<details><summary>Đáp án</summary>

Kafka transaction không bao được PostgreSQL, nên phải dựa vào DB: hoặc at-least-once cộng ghi idempotent, hoặc lưu offset ngay trong DB cùng transaction với dữ liệu.

Cách 1 (phổ biến): at-least-once cộng ghi idempotent (bảng processed_message hoặc upsert theo business key) trong transaction DB. Cách 2: lưu offset vào chính DB trong cùng transaction với dữ liệu nghiệp vụ, và khi khởi động thì seek tới offset đã lưu (dùng `ConsumerSeekAware`). Cách 2 cho exactly-once thực sự đối với side effect trong DB, vì dữ liệu và offset cùng commit hoặc cùng rollback.

Điểm cộng: biết cả cách 2, vì đó là kiến thức ít người biết và cho thấy hiểu bản chất "offset cũng là dữ liệu".

</details>

**Q21. Outbox polling chạy nhiều instance, làm sao không gửi trùng và giữ thứ tự?**
<details><summary>Đáp án</summary>

Dùng `SELECT ... FOR UPDATE SKIP LOCKED` để các instance lấy các batch khác nhau, nhưng cách này có thể đảo thứ tự giữa các event cùng aggregate; nếu cần thứ tự thì phải tuần tự hóa theo aggregate.

Các cách giữ thứ tự: chỉ một instance chạy relay (ShedLock hoặc leader election); hoặc chia việc theo hash(aggregateId) cho từng worker; hoặc dùng CDC (giữ đúng thứ tự commit). Dù cách nào, relay vẫn là at-least-once, nên consumer phải idempotent và nên có version để bỏ qua event cũ.

Điểm cộng: giải thích vì sao `SKIP LOCKED` làm lệch thứ tự (hai instance lấy hai event cùng aggregate ở hai batch khác nhau và gửi theo tốc độ khác nhau).

</details>

**Q22. Khi nào dùng Event Sourcing? Khi nào không?**
<details><summary>Đáp án</summary>

Dùng khi domain cần audit đầy đủ (tài chính, sổ cái), nghiệp vụ tư duy theo sự kiện, cần dựng nhiều read model hoặc xem lại trạng thái quá khứ; không dùng cho CRUD đơn giản hoặc khi team chưa quen.

Cũng không nên dùng khi cần truy vấn ad-hoc nhiều trên trạng thái hiện tại, hoặc có ràng buộc xóa dữ liệu chặt chẽ. Chỉ áp dụng cho vài bounded context, không áp dụng cho cả hệ thống. Xem Phần 10.3.

Điểm cộng: nhắc schema evolution (upcaster), snapshot, và crypto-shredding cho GDPR.

</details>

**Q23. Redis distributed lock có an toàn không?**
<details><summary>Đáp án</summary>

Đủ an toàn cho mục đích hiệu quả (tránh làm trùng việc), nhưng không đủ cho yêu cầu đúng đắn tuyệt đối.

GC pause, lệch đồng hồ, hoặc failover của Redis (replication bất đồng bộ, khóa có thể mất khi master chết trước khi kịp sao chép) đều có thể khiến hai client cùng nghĩ mình đang giữ khóa. Với yêu cầu đúng đắn, cần fencing token được storage kiểm tra, hoặc dùng ràng buộc DB và optimistic locking, hoặc hệ thống đồng thuận (etcd, ZooKeeper). Watchdog của Redisson chỉ giải quyết việc khóa hết hạn khi xử lý lâu, không giải quyết được pause. Xem Phần 11.4.

Điểm cộng: nhắc tranh luận giữa Martin Kleppmann và tác giả Redis về Redlock.

</details>

**Q24. Thay đổi schema event mà không phá consumer?**
<details><summary>Đáp án</summary>

Dùng Schema Registry với chế độ compatibility, chỉ thực hiện thay đổi tương thích (thêm field optional có default), và tạo topic mới khi buộc phải có thay đổi phá vỡ.

Chi tiết: Schema Registry (Avro, Protobuf, JSON Schema) với chế độ BACKWARD, FORWARD hoặc FULL sẽ từ chối schema không tương thích ngay khi đăng ký. Không xóa hoặc đổi kiểu field; ghi version event trong header hoặc tên type; consumer là tolerant reader. Với thay đổi phá vỡ, tạo topic `v2`, chạy song song và chuyển consumer dần.

Điểm cộng: giải thích ý nghĩa BACKWARD (consumer dùng schema mới đọc được dữ liệu cũ) để cho thấy hiểu chứ không chỉ thuộc tên.

</details>

**Q25. Poison pill làm consumer kẹt — nguyên nhân và cách xử lý?**
<details><summary>Đáp án</summary>

Poison pill là message không deserialize được hoặc luôn gây exception, khiến consumer retry mãi trên cùng một offset và lag tăng không ngừng.

Xử lý: `ErrorHandlingDeserializer` để lỗi deserialization đi tới error handler; `DefaultErrorHandler` với số lần retry giới hạn và `addNotRetryableExceptions`; `DeadLetterPublishingRecoverer` đẩy sang DLT; cảnh báo khi DLT có message; công cụ replay. Phòng từ đầu bằng cách validate ở producer và dùng schema registry. Xem Phần 5.1 và 5.4.

Điểm cộng: giải thích vì sao thiếu `ErrorHandlingDeserializer` thì error handler không bắt được lỗi (lỗi xảy ra trước khi tới listener).

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **"Kafka đảm bảo thứ tự."**
   - (a) Sai: nói chung chung "Kafka đảm bảo thứ tự message".
   - (b) Vì sao sai: thứ tự chỉ được đảm bảo trong một partition; giữa các partition không có thứ tự.
   - (c) Đúng: "Kafka đảm bảo thứ tự trong partition; tôi dùng key nghiệp vụ để các message liên quan vào cùng partition".

2. **"Exactly-once của Kafka giải quyết mọi duplicate."**
   - (a) Sai: bật exactly-once rồi bỏ qua idempotency ở consumer.
   - (b) Vì sao sai: exactly-once chỉ trọn vẹn cho luồng Kafka sang Kafka; ghi DB, gọi API, gửi email nằm ngoài transaction của Kafka.
   - (c) Đúng: at-least-once cộng idempotent consumer.

3. **Gửi Kafka trong `@Transactional` và nghĩ rollback DB sẽ "thu hồi" message.**
   - (a) Sai: "Method có `@Transactional` nên lỗi thì cả DB và Kafka cùng rollback."
   - (b) Vì sao sai: Kafka không tham gia transaction DB; message đã gửi đi là đã đi.
   - (c) Đúng: dùng Transactional Outbox.

4. **Dùng `@TransactionalEventListener(AFTER_COMMIT)` để publish.**
   - (a) Sai: "Gửi sau commit là an toàn."
   - (b) Vì sao sai: tránh được event ma, nhưng vẫn mất event nếu crash ngay sau commit.
   - (c) Đúng: Outbox. Follow-up "vậy giải pháp?" thì trả lời Outbox, và nhắc Spring Modulith event publication registry là một dạng outbox.

5. **Tăng partition để scale mà quên mapping key thay đổi.**
   - (a) Sai: "Lag cao thì tăng partition là xong."
   - (b) Vì sao sai: `hash(key) % numPartitions` thay đổi, các event của cùng key có thể nằm ở hai partition trong giai đoạn chuyển và bị xử lý lệch thứ tự.
   - (c) Đúng: ước lượng số partition dư từ đầu; nếu buộc phải tăng thì có kế hoạch chuyển đổi, và consumer có kiểm tra version.

6. **Xử lý lâu trong listener.**
   - (a) Sai: gọi API chậm cho từng record trong một lô 500 record.
   - (b) Vì sao sai: vượt `max.poll.interval.ms`, consumer bị đá khỏi group, rebalance vòng lặp và xử lý trùng.
   - (c) Đúng: giảm `max.poll.records`, xử lý nhanh hơn hoặc bất đồng bộ có kiểm soát, hoặc tăng `max.poll.interval.ms`.

7. **Dùng offset làm id chống trùng.**
   - (a) Sai: "Mỗi message có offset duy nhất, dùng làm id là được."
   - (b) Vì sao sai: duplicate do producer gửi lại nằm ở offset khác.
   - (c) Đúng: producer sinh eventId (UUID) và consumer chống trùng theo eventId.

8. **Compensation không idempotent hoặc có thể thất bại vĩnh viễn.**
   - (a) Sai: viết `refund()` gọi thẳng API hoàn tiền, không kiểm tra đã hoàn chưa.
   - (b) Vì sao sai: compensation có thể bị gọi lại nhiều lần (retry, message trùng), dẫn tới hoàn tiền nhiều lần; nếu nó thất bại hẳn thì saga kẹt ở trạng thái không nhất quán.
   - (c) Đúng: compensation phải idempotent và được retry cho tới khi thành công.

9. **Nói "dùng Saga là có ACID".**
   - (a) Sai: coi saga tương đương một transaction phân tán.
   - (b) Vì sao sai: saga không có isolation, trạng thái trung gian hiện ra bên ngoài.
   - (c) Đúng: saga có ACD, thiếu I; đối phó bằng semantic lock và các countermeasure khác.

10. **Replication slot của Debezium không được tiêu thụ.**
    - (a) Sai: tắt connector để bảo trì rồi quên bật lại.
    - (b) Vì sao sai: PostgreSQL giữ lại toàn bộ WAL cho slot đó, WAL phình to làm đầy disk của database.
    - (c) Đúng: giám sát độ trễ của replication slot, có cảnh báo, và xóa slot khi gỡ connector.

11. **Redis lock dùng `DEL` không kiểm token, hoặc unlock từ thread khác với Redisson.**
    - (a) Sai: giải phóng khóa bằng `DEL key`.
    - (b) Vì sao sai: nếu khóa của mình đã hết hạn và client khác đã lấy, `DEL` xóa mất khóa của họ. Với Redisson, `RLock` gắn với thread nên unlock từ thread khác sẽ ném exception.
    - (c) Đúng: dùng Lua script kiểm tra token rồi mới xóa; với Redisson, unlock trên chính thread đã lock.

12. **Follow-up: "consumer xử lý xong, ghi DB xong, nhưng commit offset lỗi thì sao?"**
    - (a) Sai: "Thì message coi như đã xử lý."
    - (b) Vì sao sai: offset chưa commit nên message sẽ được giao lại.
    - (c) Đúng: message được xử lý lại, nên consumer phải idempotent.

13. **Follow-up: "DLT đầy thì làm gì?"**
    - (a) Sai: "Xóa DLT đi cho sạch."
    - (b) Vì sao sai: mỗi message trong DLT là một nghiệp vụ chưa hoàn thành; xóa là mất dữ liệu.
    - (c) Đúng: cảnh báo, phân loại lỗi, sửa code, replay có kiểm soát (công cụ đọc DLT gửi lại topic gốc).

---

## Bài tập thực hành

1. **Kafka cục bộ**: chạy Kafka (KRaft) bằng Docker Compose, tạo topic 3 partition RF=1. Gửi 100 message với 5 key khác nhau, consumer in ra partition/offset, kiểm chứng thứ tự theo key. Thêm consumer thứ 2, thứ 4 vào cùng group, quan sát rebalance.
2. **At-least-once dẫn tới duplicate**: listener ghi DB rồi `System.exit` trước khi commit (ack-mode MANUAL). Restart, quan sát duplicate. Thêm bảng `processed_message` với `ON CONFLICT DO NOTHING` để khắc phục.
3. **Error handling**: cấu hình `DefaultErrorHandler` + DLT, gửi một message JSON hỏng và một message gây exception nghiệp vụ; kiểm tra header `kafka_dlt-exception-message` trên DLT. Đổi sang `@RetryableTopic`, quan sát các topic retry được tạo.
4. **Outbox + Debezium**: Spring Boot ghi `orders` + `outbox` trong một transaction (PostgreSQL), Debezium connector với Outbox Event Router đẩy sang Kafka. Tắt Kafka Connect một lúc, ghi thêm đơn, bật lại, kiểm chứng không mất event.
5. **Saga orchestration**: cài đặt orchestrator tối giản với bảng `order_saga`, mô phỏng payment thất bại ngẫu nhiên, kiểm chứng compensation chạy và trạng thái cuối nhất quán.
6. **ShedLock**: chạy 3 instance cùng job `@Scheduled(fixedRate = 10000)`, kiểm chứng chỉ một instance chạy mỗi chu kỳ (xem cột `locked_by`).

---

## Tài liệu tham khảo

- Apache Kafka documentation: https://kafka.apache.org/documentation/
- Confluent Developer (khái niệm Kafka, KIP): https://developer.confluent.io/
- Spring for Apache Kafka reference: https://docs.spring.io/spring-kafka/reference/
- Spring AMQP: https://docs.spring.io/spring-amqp/reference/
- RabbitMQ documentation & tutorials: https://www.rabbitmq.com/docs
- Debezium documentation (Outbox Event Router): https://debezium.io/documentation/
- Chris Richardson — *Microservices Patterns*; https://microservices.io/patterns/ (Saga, Outbox, CQRS, Event Sourcing)
- Martin Kleppmann — *Designing Data-Intensive Applications*; bài "How to do distributed locking": https://martin.kleppmann.com/
- Redisson: https://redisson.org/
- ShedLock: https://github.com/lukas-krecan/ShedLock
- Axon Framework: https://www.axoniq.io/
- Spring Modulith (event publication registry): https://spring.io/projects/spring-modulith
