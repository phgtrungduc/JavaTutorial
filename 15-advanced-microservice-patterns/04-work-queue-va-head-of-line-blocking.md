# 15.4. Work queue và head-of-line blocking: chọn đúng công nghệ cho việc chạy job

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi ở vòng system design, đặc biệt khi CV có Kafka) — Thời gian ôn đề xuất: 6–8 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Event stream và work queue là hai thứ khác nhau](#phần-1-event-stream-và-work-queue-là-hai-thứ-khác-nhau)
- [Phần 2: Head-of-line blocking khi dùng Kafka làm work queue](#phần-2-head-of-line-blocking-khi-dùng-kafka-làm-work-queue)
- [Phần 3: HOL trong code tự viết: mô hình single-writer theo key](#phần-3-hol-trong-code-tự-viết-mô-hình-single-writer-theo-key)
- [Phần 4: Giải HOL ngay trong hệ sinh thái Kafka](#phần-4-giải-hol-ngay-trong-hệ-sinh-thái-kafka)
- [Phần 5: RabbitMQ: work queue đúng nghĩa](#phần-5-rabbitmq-work-queue-đúng-nghĩa)
- [Phần 6: Amazon SQS: queue được quản lý hoàn toàn](#phần-6-amazon-sqs-queue-được-quản-lý-hoàn-toàn)
- [Phần 7: Lựa chọn nhẹ: Redis Streams và job queue trên database](#phần-7-lựa-chọn-nhẹ-redis-streams-và-job-queue-trên-database)
- [Phần 8: Job chạy rất lâu và nhiều bước: workflow engine](#phần-8-job-chạy-rất-lâu-và-nhiều-bước-workflow-engine)
- [Phần 9: Các pattern phụ trợ cho hệ thống chạy job](#phần-9-các-pattern-phụ-trợ-cho-hệ-thống-chạy-job)
- [Phần 10: Async request-reply cho API](#phần-10-async-request-reply-cho-api)
- [Phần 11: Bảng so sánh, cây quyết định và case study](#phần-11-bảng-so-sánh-cây-quyết-định-và-case-study)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

> 📌 **Kiến thức nền**: file này giả định bạn đã biết topic, partition, offset, consumer group của Kafka và exchange, queue, ack của RabbitMQ. Nếu chưa, đọc trước [09-microservices/02-messaging-distributed-transaction.md](../09-microservices/02-messaging-distributed-transaction.md) (Phần 2, 4, 5). Cách đo consumer lag, tinh chỉnh rebalance và retry giữ thứ tự được bàn trong [03-kafka-nang-cao-van-hanh.md](./03-kafka-nang-cao-van-hanh.md). File này chỉ tập trung vào một câu hỏi: **khi việc cần làm là "chạy job", chọn công nghệ nào và vì sao.**

## Checklist kiến thức cần nắm

Sau khi học xong file này, bạn nên tự kiểm tra xem mình đã làm được những việc sau chưa:

- [ ] Phân biệt được event stream (log, đọc lại được, nhiều consumer group, thứ tự theo partition) với work queue (mỗi job một worker, ack từng message, competing consumers), kèm một ví dụ đời thường cho mỗi loại.
- [ ] Giải thích được head-of-line blocking (HOL) là gì, và vì sao Kafka bị HOL khi làm work queue: một partition chỉ có một consumer trong group, và offset commit nghĩa là "đã xong mọi thứ trước vị trí N".
- [ ] Tự tính được bằng số liệu một job 30 giây làm lag và p99 latency của một partition tăng thế nào.
- [ ] Giải thích được vì sao tăng partition không giải quyết triệt để HOL, và vì sao job chậm còn kéo theo vượt `max.poll.interval.ms`, rebalance, xử lý lại.
- [ ] Mô tả được mô hình single-writer theo key (mỗi key dính vào một thread, mỗi thread một `BlockingQueue`), ưu điểm của nó, và vì sao nó cũng bị HOL giữa các key dùng chung thread.
- [ ] Kể được 4 cách giảm HOL trong hệ sinh thái Kafka: Confluent Parallel Consumer, tự dispatch sang thread pool kèm pause/resume và commit offset liên tục, tách topic fast lane / slow lane, Kafka Share Groups (KIP-932).
- [ ] Biết trạng thái hiện tại của Share Groups: early access ở Kafka 4.0, preview ở 4.1, production-ready từ 4.2.
- [ ] Giải thích được prefetch/QoS, ack/nack, DLX, quorum queue, delivery limit của RabbitMQ, và vì sao prefetch lớn cũng gây HOL.
- [ ] Giải thích được visibility timeout, `ChangeMessageVisibility`, DLQ redrive, FIFO queue với `MessageGroupId` của SQS.
- [ ] Viết được câu SQL lấy job bằng `FOR UPDATE SKIP LOCKED`, biết khi nào job queue trên database là lựa chọn tốt.
- [ ] Biết khi nào queue không còn đủ và cần workflow engine (Temporal, Step Functions, Camunda): durable execution, timeout, heartbeat, retry từng bước.
- [ ] Áp dụng được các pattern phụ trợ: claim-check, backpressure, priority, fairness theo tenant, poison message và DLQ, idempotent worker.
- [ ] Thiết kế được API bất đồng bộ trả `202 Accepted` + job id, và xử lý được job "kẹt" PENDING.
- [ ] Vẽ được cây quyết định Kafka / RabbitMQ / SQS / DB queue / workflow engine, và kể được ít nhất 2 case study thật (Uber Consumer Proxy, DoorDash, Netflix với Temporal).

---

## Phần 1: Event stream và work queue là hai thứ khác nhau

### 1.1. Bài toán: "cứ có message là dùng Kafka"

Một team được giao làm tính năng **xuất báo cáo**: người dùng bấm nút "Xuất Excel", hệ thống tạo file rồi gửi link qua email. Phần lớn báo cáo nhỏ, tạo xong trong 50 ms. Nhưng thỉnh thoảng có khách hàng lớn xuất báo cáo cả năm, mất 30 giây đến vài phút.

Team đã có sẵn Kafka cho các event nghiệp vụ, nên lựa chọn "tự nhiên" là:

```java
// Producer: controller đẩy job vào Kafka
kafkaTemplate.send("report-jobs", userId, new ReportRequest(userId, from, to));

// Consumer: mỗi message là một job
@KafkaListener(topics = "report-jobs", groupId = "report-worker", concurrency = "6")
public void handle(ReportRequest req) {
    byte[] file = reportService.generate(req);   // 50 ms ... 3 phút
    storage.upload(file);
    mailService.sendLink(req.userId());
}
```

Chạy thử với dữ liệu nhỏ thì mọi thứ ổn. Lên production, vài tuần sau xuất hiện ticket: "Bấm xuất báo cáo, 10 phút sau mới nhận email, trong khi đồng nghiệp bấm cùng lúc thì nhận ngay". Dashboard cho thấy **consumer lag** (số message đã được ghi vào topic nhưng consumer chưa xử lý) của một partition vọt lên hàng nghìn, các partition khác gần như bằng 0.

Để hiểu vì sao, ta phải tách bạch hai khái niệm mà rất nhiều người gộp chung dưới chữ "queue".

### 1.2. Event stream: cuốn sổ nhật ký mà ai cũng đọc được

**Event stream** (luồng sự kiện) ghi lại *những gì đã xảy ra*: "đơn hàng #123 đã được tạo", "giá cổ phiếu ABC đổi thành 25.300". Đặc điểm:

- Dữ liệu là một **log chỉ ghi thêm** (append-only log). Đọc message **không xóa** message. Message ở lại theo thời gian lưu trữ (retention).
- **Nhiều nhóm người đọc độc lập**: service gửi email, service tính điểm thưởng, service phân tích dữ liệu đều đọc cùng một event, mỗi nhóm giữ vị trí đọc (offset) riêng.
- **Đọc lại được**: phát hiện bug trong service tính điểm thưởng, sửa xong thì tua offset về hôm qua và chạy lại.
- **Thứ tự** được đảm bảo trong một partition. Đây là lý do Kafka quy định một partition chỉ được đọc bởi đúng một consumer trong một group.

Hình dung đời thường: event stream giống **cuốn sổ nhật ký công trường**. Ai cần thì mở ra đọc từ trang mình đang dừng, kẹp bookmark của riêng mình. Đọc xong không xé trang. Người đến sau vẫn đọc được từ đầu.

Kafka, Amazon Kinesis, Azure Event Hubs, Redpanda, Pulsar (ở chế độ stream) là các hệ thống event stream.

### 1.3. Work queue: hàng người xếp trước các quầy thu ngân

**Work queue** (còn gọi là task queue, job queue) chứa *những việc cần làm*: "hãy gửi email này", "hãy tạo báo cáo này", "hãy chuyển mã video này". Đặc điểm:

- **Mỗi job chỉ cần một worker làm**. Khi một worker đã nhận job, các worker khác không thấy job đó nữa.
- Mô hình **competing consumers** (các consumer cạnh tranh nhau): bao nhiêu worker cũng được, ai rảnh thì lấy job tiếp theo. Muốn chạy nhanh hơn thì thêm worker, không có giới hạn kiểu "số partition".
- **Ack từng message**: worker làm xong job nào thì báo "xong" (acknowledge, viết tắt ack) cho đúng job đó. Job nào làm hỏng hoặc worker chết giữa chừng thì job đó được trả lại hàng đợi cho worker khác, các job khác không bị ảnh hưởng.
- Làm xong là job **biến mất** khỏi hàng đợi. Thường không có khái niệm "đọc lại từ hôm qua".
- Thứ tự thường chỉ là "gần đúng FIFO". Ai cần thứ tự chặt phải trả giá (FIFO queue, message group, session).

Hình dung đời thường: work queue giống **một hàng người chờ trước dãy 10 quầy thu ngân siêu thị**, hàng chung (kiểu xếp hàng một dòng rồi "quầy nào trống thì mời"). Một khách mua cả xe đẩy đầy đồ chiếm quầy số 3 trong 15 phút, nhưng chín quầy còn lại vẫn phục vụ những người cầm một chai nước. Không ai phải đứng sau người mua cả xe đẩy.

RabbitMQ, Amazon SQS, Azure Service Bus queue, ActiveMQ, Redis Streams (với consumer group), các job queue trên database (JobRunr, Hangfire, Sidekiq) là các hệ thống work queue.

### 1.4. Đặt hai mô hình cạnh nhau

Giờ quay lại Kafka. Một consumer group đọc topic 6 partition giống siêu thị có **6 hàng riêng, mỗi hàng dính chặt vào đúng một quầy**. Khách được xếp vào hàng theo `hash(key) % 6`, không được đổi hàng. Nếu một người mua cả xe đẩy đứng ở hàng số 3, mọi người phía sau trong hàng số 3 đều phải chờ, dù quầy số 1, 2, 4, 5, 6 đang trống.

```
Work queue (hàng chung):                 Kafka consumer group (hàng riêng theo partition):

  ┌──────────────────────┐                 P0: [j][j][j]      ──▶ consumer A
  │ j j J j j j j j j j  │ ──▶ worker 1    P1: [j][j]         ──▶ consumer B
  └──────────────────────┘ ──▶ worker 2    P2: [J][j][j][j][j]──▶ consumer C  ← J = job 30 giây
         hàng chung        ──▶ worker 3                                         4 job nhanh phía sau
                           ──▶ worker 4                                         phải chờ J
  J chiếm worker 2, các job nhanh
  vẫn đi qua worker 1, 3, 4
```

Đó chính là **head-of-line blocking** (HOL, "chặn ở đầu hàng"): phần tử đứng đầu hàng bị kẹt làm toàn bộ phần tử phía sau bị kẹt theo, dù tài nguyên ở chỗ khác đang rảnh. Thuật ngữ này có gốc từ mạng máy tính (gói tin đầu hàng chặn các gói sau trong switch, HTTP/1.1 pipelining), nhưng áp dụng y hệt cho message processing.

Kafka không "sai". Nó được thiết kế cho event stream, nơi thứ tự trong partition và khả năng đọc lại quan trọng hơn việc một job lẻ được chạy ngay. Vấn đề chỉ xuất hiện khi ta dùng nó cho việc mà một work queue làm tốt hơn.

### 1.5. Bảng tóm tắt

| Tiêu chí | Event stream (Kafka) | Work queue (RabbitMQ, SQS...) |
|---|---|---|
| Ý nghĩa message | Sự kiện đã xảy ra | Việc cần làm |
| Đọc xong | Message vẫn còn (theo retention) | Message bị xóa sau khi ack |
| Nhiều nhóm đọc cùng dữ liệu | Có, mỗi consumer group một offset | Phải nhân bản qua exchange/fanout/SNS |
| Đọc lại quá khứ | Có (seek offset) | Thường không |
| Đơn vị song song | Partition (1 consumer/partition/group) | Message (bao nhiêu worker cũng được) |
| Xác nhận | Commit offset "đã xong tới N" | Ack/nack từng message |
| Job chậm | Chặn mọi message sau nó trong partition | Chỉ chiếm một worker |
| Thứ tự | Chặt trong partition | Gần đúng; muốn chặt phải dùng FIFO/group |

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Event stream như Kafka là một log chỉ ghi thêm: đọc không xóa, nhiều consumer group đọc độc lập, đọc lại được, và thứ tự được giữ trong partition nhờ quy tắc một partition một consumer. Work queue như RabbitMQ hay SQS chứa việc cần làm: mỗi job một worker, ack từng message, worker cạnh tranh nhau nên thêm worker là tăng tốc. Tôi dùng Kafka khi dữ liệu là sự kiện cần nhiều bên đọc hoặc cần replay, và dùng work queue khi mỗi message là một job có thời gian xử lý chênh lệch lớn, vì Kafka sẽ bị head-of-line blocking trong partition."

---

## Phần 2: Head-of-line blocking khi dùng Kafka làm work queue

### 2.1. Bài toán: một job 30 giây giữa một nghìn job 10 ms

Quay lại hệ thống xuất báo cáo ở Phần 1. Số liệu cụ thể:

- Topic `report-jobs` có 6 partition, 6 consumer (mỗi consumer một partition).
- Tổng tải 300 job/giây, tức khoảng **50 job/giây mỗi partition**.
- Job thường mất **10 ms**. Vậy một consumer xử lý được tối đa 100 job/giây, đang dùng 50% công suất. Nghe rất an toàn.
- Cứ khoảng **1 trên 1000 job** là báo cáo lớn, mất **30 giây**.

### 2.2. Vì sao Kafka chặn: hai quy tắc cốt lõi

Có hai quy tắc của Kafka cùng nhau tạo ra HOL.

**Quy tắc 1: trong một consumer group, một partition chỉ được giao cho đúng một consumer.** Spring Kafka thêm một tầng nữa: mỗi consumer chạy trên một thread và gọi listener của bạn tuần tự cho từng record. Vì vậy với cấu hình mặc định, các record trong một partition được xử lý **lần lượt từng cái một**.

**Quy tắc 2: offset commit là một con số, nghĩa là "tôi đã xử lý xong mọi record có offset nhỏ hơn N".** Kafka không có khái niệm "record 101 xong rồi nhưng record 100 chưa xong". Giả sử bạn cố tình xử lý song song record 100 (job 30 giây) và record 101–200 (job 10 ms). Record 101–200 xong trước, nhưng bạn **không được** commit offset 201, vì nếu consumer chết ngay sau đó, Kafka tin rằng record 100 đã xong và nó sẽ bị mất. Bạn chỉ được commit tới 100, nghĩa là "tôi xong tới trước 100". Đây là bản chất của HOL ở tầng offset: dù xử lý có song song, **tiến độ commit vẫn bị chặn ở job chậm nhất**.

So sánh với work queue: RabbitMQ hay SQS cho ack từng message riêng biệt. Job 30 giây chưa ack thì chỉ nó ở trạng thái "đang xử lý", các job khác đã ack xong là xong, không liên quan nhau.

### 2.3. Mô phỏng bằng số: một job chậm duy nhất

Trước hết xét trường hợp đơn giản: partition P2 đang chạy êm, rồi có đúng **một** job 30 giây xuất hiện.

```
Thời gian (giây)   0          10         20         30         40         50         60
                   │──────────│──────────│──────────│──────────│──────────│──────────│
Consumer P2:       [██████████ job lớn 30s ██████████][xử lý dồn với 100 job/s ......]
Message đến:       50/s liên tục ───────────────────────────────────────────────────▶
Lag của P2:        0 ──▶ 500 ──▶ 1000 ──▶ 1500 ──▶ 1000 ──▶ 500 ──▶ 0
                                          (đỉnh)     giảm 50/s (100 xử lý − 50 đến)
```

Diễn giải từng bước:

1. Từ giây 0 đến giây 30, consumer bận với job lớn. Trong thời gian đó 50 × 30 = **1.500 job** đến và nằm chờ. Lag tăng tuyến tính lên 1.500.
2. Từ giây 30, consumer quay lại xử lý job nhỏ với tốc độ 100 job/giây, nhưng vẫn có 50 job/giây mới đến. Lag chỉ giảm với tốc độ ròng 50 job/giây, nên cần thêm **30 giây** nữa để về 0.
3. Tổng cộng khoảng **3.000 job** (một phút lưu lượng) bị trễ. Job đến ngay sau job lớn chờ gần 30 giây, job đến ở giây 30 chờ khoảng 15 giây. Trung bình mỗi job trong nhóm này trễ cỡ 15 giây, trong khi bình thường chỉ mất 10 ms.

Nếu bạn đo **p99 latency** (99% job hoàn thành trong thời gian này) trong cửa sổ 5 phút của partition P2: có 15.000 job, trong đó 3.000 job (20%) trễ hàng chục giây. p99 của P2 nhảy từ khoảng 20 ms lên khoảng **28–30 giây**. Một job chậm làm hỏng trải nghiệm của 3.000 người dùng không liên quan gì đến nó.

### 2.4. Mô phỏng bằng số: job chậm xuất hiện đều đặn

Giờ đến tình huống thật: cứ 1.000 job lại có 1 job 30 giây. Ở 50 job/giây, cứ 20 giây có một job lớn. Tính khối lượng công việc trong mỗi chu kỳ 20 giây của một partition:

- 999 job nhỏ × 10 ms ≈ 10 giây
- 1 job lớn × 30 giây = 30 giây
- Tổng: **40 giây việc phải làm trong mỗi 20 giây**.

Một consumer chỉ có 20 giây trong 20 giây. Nghĩa là partition đang chạy ở **200% công suất**. Lag không còn "tăng rồi giảm" nữa mà **tăng mãi**: mỗi 20 giây dồn thêm khoảng 20 giây việc, tức khoảng 500 job. Sau một giờ, lag mỗi partition khoảng 90.000 job, độ trễ cỡ 30 phút. Chú ý điều phản trực giác: chỉ 0,1% số job là job lớn, nhưng chúng chiếm **75% thời gian xử lý**. Nhìn vào "số lượng job" thì hệ thống có vẻ nhẹ; nhìn vào "giây xử lý" mới thấy nó quá tải.

Với work queue, câu chuyện khác hẳn. Tổng cả hệ thống cần 6 partition × 2 = 12 "worker-giây mỗi giây". Thêm worker lên 16 hay 20 là xong, các worker rảnh nhận job nhỏ, job lớn chiếm worker nào thì chiếm. Với Kafka, **trần công suất của mỗi partition là 1 worker-giây mỗi giây**, vì chỉ có một consumer. Thêm consumer thứ 7 vào group chỉ khiến nó ngồi không.

### 2.5. Cách làm ngây thơ 1: "tăng partition lên"

Phản xạ đầu tiên thường là tăng từ 6 lên 60 partition. Nó có giúp: mỗi partition chỉ còn 5 job/giây, một job lớn chặn ít người hơn. Nhưng không giải quyết triệt để vì:

- **HOL vẫn còn, chỉ nhỏ đi.** Job lớn vẫn chặn mọi job đứng sau nó trong partition của nó. Người dùng nào xui rơi vào partition đó vẫn chờ 30 giây.
- **Số partition không thể tăng tùy ý.** Mỗi partition tốn file handle, bộ nhớ, thời gian bầu leader khi broker restart, và làm rebalance chậm hơn. Bài viết của Uber (xem Phần 11) tính rằng nếu muốn đạt 1.000 job/giây với job 1 giây bằng cách "một partition một job đang chạy", bạn cần khoảng 1.000 partition, phần lớn nằm không.
- **Tăng partition làm đổi mapping key sang partition** (`hash(key) % numPartitions`), có thể làm lệch thứ tự trong giai đoạn chuyển.
- **Không giảm được** khi tải giảm. Kafka không cho xóa bớt partition của topic.

### 2.6. Cách làm ngây thơ 2: "xử lý bất đồng bộ trong listener cho nhanh"

Phản xạ thứ hai: đẩy việc sang `CompletableFuture.runAsync(...)` rồi return ngay để listener nhận record tiếp. Spring Kafka sẽ commit offset khi listener return, tức là commit **trước khi** job thật sự chạy xong. Consumer restart lúc đó thì job đang chạy dở bị mất vĩnh viễn: đây là at-most-once ngụy trang. Muốn làm song song đúng cách phải theo dõi offset từng record, và đó chính là Phần 4.

### 2.7. Hậu quả thứ hai: vượt `max.poll.interval.ms`, rebalance, xử lý lại

HOL chưa phải là tất cả. Kafka consumer phải gọi `poll()` định kỳ để chứng minh "tôi còn sống và đang tiến triển". Nếu khoảng thời gian giữa hai lần `poll()` vượt **`max.poll.interval.ms`** (mặc định 300.000 ms = 5 phút), consumer bị coi là treo và bị đá khỏi group. Lúc đó xảy ra **rebalance** (group coordinator chia lại partition cho các consumer còn lại).

Mỗi lần `poll()` trả về tối đa **`max.poll.records`** record (mặc định 500), và Spring Kafka xử lý hết lô này rồi mới `poll()` tiếp. Thử tính: lô 500 record, xui có 10 job lớn 30 giây, cộng lại 300 giây, đúng bằng ngưỡng. Lô sau nhiều job lớn hơn một chút là vượt.

Chuỗi sự cố điển hình:

```
1. Consumer C xử lý lô 500 record, mất 6 phút (> 5 phút)
2. Coordinator: "C không poll quá 5 phút" → đá C khỏi group → rebalance
3. Partition P2 được giao cho consumer D. Offset đã commit vẫn ở đầu lô cũ
4. D đọc lại TOÀN BỘ lô đó từ đầu → job đã làm bị làm lại (gửi email 2 lần)
5. C xử lý xong, cố commit → CommitFailedException vì đã mất partition
6. C join lại group → rebalance lần nữa → các consumer khác cũng tạm dừng
7. Lô đó vẫn chậm → lặp lại từ bước 1 (rebalance storm)
```

Các biện pháp "chữa cháy" như giảm `max.poll.records` xuống 10, tăng `max.poll.interval.ms` lên 30 phút đều có tác dụng phụ: lô nhỏ làm throughput giảm, ngưỡng lớn làm consumer treo thật phải 30 phút mới bị phát hiện. Chi tiết tinh chỉnh và static membership xem [03-kafka-nang-cao-van-hanh.md](./03-kafka-nang-cao-van-hanh.md). Ở đây chỉ cần nhớ: **job dài và Kafka consumer group mặc định là một cặp không hợp nhau.**

### 2.8. Poison message: trường hợp xấu nhất của HOL

**Poison message** (message "độc") là message làm consumer lỗi mỗi lần xử lý, ví dụ JSON hỏng hoặc dữ liệu vi phạm ràng buộc. Với Kafka, nếu error handler retry vô hạn, partition đó đứng im mãi mãi, vì offset không bao giờ được commit qua message độc. Spring Kafka mặc định dùng `DefaultErrorHandler` retry 9 lần rồi bỏ qua (hoặc gửi sang Dead Letter Topic nếu cấu hình), nên bạn phải chủ động cấu hình DLT. Đây là HOL ở dạng cực đoan: không chỉ chậm mà chặn vĩnh viễn.

### 2.9. Khi nào Kafka làm work queue vẫn ổn

Không phải lúc nào cũng phải bỏ Kafka. Kafka làm "queue" vẫn ổn khi:

- Thời gian xử lý **đồng đều và ngắn** (vài ms đến vài chục ms), ví dụ ghi một dòng vào DB, cập nhật cache.
- Cần **giữ thứ tự theo key** (ví dụ các lệnh của cùng một tài khoản), đây là điểm mạnh của Kafka mà queue thường yếu.
- Lưu lượng rất lớn (hàng trăm nghìn message/giây) mà job đơn giản.
- Đã có một lớp xử lý HOL (Parallel Consumer, consumer proxy, share group).

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Kafka bị head-of-line blocking khi làm work queue vì hai lý do: một partition chỉ có một consumer trong group nên record được xử lý tuần tự, và offset commit chỉ là một con số 'đã xong tới N' nên tiến độ bị chặn ở record chậm nhất. Ví dụ partition nhận 50 job/giây, job thường 10 ms, một job 30 giây làm dồn 1.500 job và khoảng 3.000 job bị trễ trung bình 15 giây. Nếu job chậm xuất hiện đều thì partition có thể quá tải và lag tăng mãi, mà thêm consumer không giúp vì trần là một consumer mỗi partition. Job dài còn có thể vượt `max.poll.interval.ms` gây rebalance và xử lý lại. Tăng partition chỉ làm HOL nhỏ đi chứ không hết."

---

## Phần 3: HOL trong code tự viết: mô hình single-writer theo key

HOL không chỉ là chuyện của broker. Nó xuất hiện ngay trong code Java bạn tự viết, đặc biệt trong một mô hình rất hay gặp ở hệ thống cần thứ tự và hiệu năng cao (khớp lệnh, xử lý số dư, game server).

### 3.1. Bài toán: cập nhật số dư theo đúng thứ tự mà không dùng lock

Một service nhận lệnh nạp/rút tiền cho hàng triệu tài khoản. Yêu cầu: các lệnh của **cùng một tài khoản** phải được áp dụng đúng thứ tự đến, còn các tài khoản khác nhau thì xử lý song song.

Cách ngây thơ là dùng thread pool chung và `synchronized` trên từng tài khoản:

```java
ExecutorService pool = Executors.newFixedThreadPool(16);

void onCommand(Command cmd) {
    pool.submit(() -> {
        Account acc = accounts.get(cmd.accountId());
        synchronized (acc) {             // khóa theo tài khoản
            acc.apply(cmd);
        }
    });
}
```

Nó hỏng ở hai chỗ. Thứ nhất, **mất thứ tự**: lệnh 1 và lệnh 2 của cùng tài khoản được hai thread khác nhau nhận, thread nào giành lock trước là chạy trước, có thể lệnh 2 chạy trước lệnh 1. Thứ hai, **tranh chấp lock**: tài khoản "nóng" (một ví tổng nhận hàng nghìn lệnh/giây) làm nhiều thread cùng xếp hàng chờ một lock, thread bị block, CPU chuyển ngữ cảnh liên tục.

### 3.2. Giải pháp: mỗi key "dính" vào một thread duy nhất

Ý tưởng **single-writer** (một người ghi duy nhất): mọi thay đổi trên một mẩu dữ liệu chỉ do **đúng một thread** thực hiện. Khi chỉ có một thread chạm vào dữ liệu, không cần lock, và thứ tự tự nhiên được giữ. Đây là tinh thần của kiến trúc **LMAX** (sàn giao dịch dùng LMAX Disruptor, xử lý logic nghiệp vụ trên một thread) và của **actor model** (Akka, Orleans: mỗi actor xử lý mailbox của mình tuần tự).

Cách làm cụ thể:

1. Tạo N thread worker, mỗi thread có một `BlockingQueue` riêng (gọi là "lane", làn đường).
2. Khi có lệnh, tính `lane = floorMod(hash(accountId), N)` và đẩy lệnh vào queue của lane đó.
3. Mỗi worker lấy lệnh từ queue của mình ra xử lý tuần tự.

Vì cùng `accountId` luôn vào cùng lane, lệnh của một tài khoản luôn do cùng một thread xử lý theo đúng thứ tự vào queue. Đây chính là cách Kafka phân partition theo key, chỉ là làm trong bộ nhớ.

```java
public final class KeyedSingleWriterExecutor implements AutoCloseable {

    private final List<BlockingQueue<Runnable>> lanes;
    private final List<Thread> workers = new ArrayList<>();

    public KeyedSingleWriterExecutor(int laneCount, int queueCapacity) {
        lanes = new ArrayList<>(laneCount);
        for (int i = 0; i < laneCount; i++) {
            // Queue có giới hạn: khi đầy, producer bị chặn → backpressure tự nhiên
            BlockingQueue<Runnable> q = new ArrayBlockingQueue<>(queueCapacity);
            lanes.add(q);
            Thread t = Thread.ofPlatform().name("lane-" + i).start(() -> runLane(q));
            workers.add(t);
        }
    }

    /** Cùng key luôn vào cùng lane → cùng thread → đúng thứ tự, không cần lock. */
    public void submit(String key, Runnable task) throws InterruptedException {
        int idx = Math.floorMod(key.hashCode(), lanes.size());
        lanes.get(idx).put(task);   // put() chặn khi queue đầy
    }

    private void runLane(BlockingQueue<Runnable> q) {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                q.take().run();     // tuần tự từng task một
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                log.error("Task lỗi, bỏ qua để lane không chết", e);
            }
        }
    }

    /** Bản không ném checked exception, tiện dùng trong callback/lambda. */
    public void submitQuietly(String key, Runnable task) {
        try {
            submit(key, task);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Bị ngắt khi đẩy task", e);
        }
    }

    /** Dùng để export metric: độ dài queue từng lane. */
    public int queueSize(int lane) { return lanes.get(lane).size(); }

    @Override public void close() { workers.forEach(Thread::interrupt); }
}
```

Ưu điểm rất rõ: không lock, không mất thứ tự, dữ liệu của mỗi tài khoản có thể giữ trong cache CPU của một thread, throughput cao và độ trễ ổn định.

### 3.3. Và HOL xuất hiện: nhiều key dùng chung một thread

Có 1 triệu tài khoản nhưng chỉ 16 lane, nên trung bình mỗi lane gánh 62.500 tài khoản. Giờ giả sử xử lý lệnh của tài khoản A cần gọi một API kiểm tra chống rửa tiền, và API đó hôm nay chậm 5 giây:

```
lane-3 queue:  [A: rút 5s][B: nạp 1ms][C: nạp 1ms][D: rút 1ms] ... (1.000 lệnh)
                    ▲
          lane-3 đang chờ API 5 giây.
          B, C, D không liên quan gì đến A, nhưng chung lane nên phải chờ.
          lane-0, lane-1, ..., lane-15 khác đang rảnh cũng không giúp được.
```

Đây chính xác là HOL của Kafka partition, chỉ là xảy ra trong bộ nhớ: **đơn vị song song là lane, không phải key**. Một task chậm chặn mọi key khác "xui xẻo" cùng lane.

### 3.4. Cách giảm HOL trong mô hình single-writer

**(1) Không bao giờ làm I/O chậm trên thread single-writer.** Đây là quy tắc quan trọng nhất, cũng là quy tắc của LMAX: thread nghiệp vụ chỉ làm tính toán trong bộ nhớ. Việc gọi API, ghi DB được tách ra:

```java
// Trên lane: chỉ đặt trạng thái và phát yêu cầu, không chờ
void onWithdraw(Command cmd) {
    Account acc = accounts.get(cmd.accountId());
    acc.markPending(cmd);                                   // giữ chỗ số dư, O(1)
    amlClient.checkAsync(cmd)                               // I/O chạy ở pool khác
        .orTimeout(3, TimeUnit.SECONDS)
        .whenComplete((ok, err) ->
            // Kết quả quay lại ĐÚNG lane của tài khoản đó dưới dạng một task mới
            executor.submitQuietly(cmd.accountId(), () -> acc.completePending(cmd, ok, err)));
}
```

Thread lane không bao giờ bị block. Kết quả I/O quay về như một sự kiện mới, được xếp vào đúng lane nên thứ tự áp dụng vẫn do lane quyết định. Đổi lại, logic phức tạp hơn: tài khoản phải có trạng thái "đang chờ" và các lệnh sau phải biết xử lý khi còn lệnh đang chờ.

**(2) Tăng số lane.** 256 lane thay vì 16 thì mỗi task chậm chặn ít key hơn. Với Java 21 có thể dùng virtual thread cho mỗi lane để rẻ hơn, nhưng nhớ rằng virtual thread không giải quyết HOL: một virtual thread bị chặn 5 giây thì lane đó vẫn đứng 5 giây.

**(3) Timeout cho mọi thao tác trên lane.** Không có thao tác nào được phép chiếm lane vô hạn.

**(4) Giám sát độ dài queue từng lane**, không phải trung bình. Trung bình 16 lane có thể là 10, nhưng lane-3 là 5.000. Export metric `lane_queue_size{lane="3"}` và cảnh báo theo max, cùng với "tuổi của task cũ nhất trong lane".

**(5) Tách key "nóng" hoặc loại task chậm ra lane riêng.** Ví dụ các tài khoản tổ chức có tần suất cao dùng lane riêng, tác vụ đối soát cuối ngày dùng nhóm lane riêng.

**(6) Hàng đợi có giới hạn để tạo backpressure** (áp lực ngược): khi lane đầy, `put()` chặn producer, hoặc trả lỗi "hệ thống bận" thay vì để hàng đợi phình vô hạn rồi `OutOfMemoryError`.

### 3.5. Trade-off

Single-writer theo key đổi **tính cô lập giữa các key** lấy **thứ tự + không lock**. Nó rất hợp cho logic thuần tính toán trong bộ nhớ, rất không hợp cho task có thời gian chạy dao động. Nếu bạn thấy mình phải thêm I/O chậm vào lane, đó là dấu hiệu cần tách lớp: lane giữ trạng thái, còn việc chậm đẩy sang một work queue thực thụ.

**Ai đang dùng**: LMAX công bố kiến trúc xử lý nghiệp vụ trên một thread với Disruptor (bài viết "The LMAX Architecture" của Martin Fowler). Mô hình actor của Akka/Orleans cũng là single-writer theo actor. Kafka Streams cũng xử lý mỗi partition (task) trên một thread.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Để giữ thứ tự theo key mà không cần lock, tôi gán mỗi key vào một trong N thread bằng hash, mỗi thread có một BlockingQueue riêng, giống LMAX hay actor model. Nhược điểm là nhiều key dùng chung một thread nên một task chậm chặn mọi key khác trên lane đó, đúng là head-of-line blocking như partition của Kafka. Tôi giảm bằng cách không bao giờ làm I/O trên thread single-writer mà đẩy ra pool khác rồi đưa kết quả về đúng lane, tăng số lane, đặt timeout, dùng queue có giới hạn để backpressure, và giám sát độ dài queue cũng như tuổi task cũ nhất của từng lane chứ không nhìn trung bình."

---

## Phần 4: Giải HOL ngay trong hệ sinh thái Kafka

Nhiều khi bạn không thể bỏ Kafka: dữ liệu đã nằm trên Kafka, team vận hành chỉ hỗ trợ Kafka, hoặc bạn cần cả replay lẫn xử lý kiểu queue. Phần này trình bày bốn cách, từ dùng thư viện đến thay đổi kiến trúc.

### 4.1. Cách 1: Confluent Parallel Consumer

**Ý tưởng.** Thư viện Parallel Consumer (mã nguồn mở của Confluent) bọc `KafkaConsumer` và cho phép xử lý **song song nhiều record trong cùng một partition**, với ba chế độ thứ tự:

- `PARTITION`: tối đa một record đang xử lý mỗi partition, giống consumer thường.
- `KEY`: song song giữa các key khác nhau, tuần tự trong cùng một key. Đây là chế độ hay dùng nhất: giữ thứ tự nghiệp vụ mà vượt được giới hạn "song song bằng số partition".
- `UNORDERED`: không giữ thứ tự gì, nhanh nhất, gần giống work queue.

**Cơ chế theo dõi offset.** Vấn đề ở Phần 2.2 là offset commit chỉ là một con số. Parallel Consumer giải quyết bằng cách theo dõi trạng thái xong/chưa xong của **từng offset**. Nó vẫn commit "base offset" là offset liên tục nhỏ nhất chưa xong (để Kafka hiểu), nhưng **mã hóa danh sách các offset phía sau đã xong** (dạng bitset hoặc run-length, có nén) vào trường **metadata** của offset commit. Khi rebalance hoặc restart, consumer mới đọc metadata này và chỉ xử lý lại những record thật sự chưa xong, thay vì làm lại cả đoạn.

```
Offset:  100  101  102  103  104  105  106
Trạng:   ⏳    ✔    ✔    ⏳    ✔    ✔    ✔
Commit:  offset = 100, metadata = "đã xong: 101,102,104,105,106" (mã hóa nén)
Restart: chỉ xử lý lại 100 và 103
```

Giới hạn: metadata của offset commit mặc định tối đa 4.096 byte mỗi partition. Theo README của thư viện, khi metadata gần đầy (75%) nó tự dừng nhận thêm record để giữ backpressure, và nếu không nhét vừa thì bỏ metadata (chỉ mất lợi ích "replay ít").

```java
// Maven: io.confluent.parallelconsumer:parallel-consumer-core
Consumer<String, String> kafkaConsumer = new KafkaConsumer<>(props); // enable.auto.commit=false

var options = ParallelConsumerOptions.<String, String>builder()
        .ordering(ParallelConsumerOptions.ProcessingOrder.KEY) // tuần tự theo key
        .maxConcurrency(200)                                   // 200 record song song
        .consumer(kafkaConsumer)
        .build();

ParallelStreamProcessor<String, String> processor =
        ParallelStreamProcessor.createEosStreamProcessor(options);
processor.subscribe(List.of("report-jobs"));

processor.poll(ctx -> {
    var record = ctx.getSingleConsumerRecord();
    reportService.generate(record.value());   // job 30 giây chỉ chặn đúng key của nó
});
```

Với ví dụ báo cáo: job lớn của user X chỉ chặn các job khác của user X; 199 "chỗ" song song còn lại phục vụ user khác.

**Trade-off.** Vẫn là at-least-once nên worker phải idempotent. Các job đang chạy dở khi rebalance sẽ chạy lại. Quan trọng: **README hiện ghi rằng dự án không còn được Confluent bảo trì**, giới thiệu Share Consumer của Apache Kafka như chức năng tương tự và một fork do một tác giả gốc duy trì. Với dự án mới, cân nhắc Share Groups (cách 4) trước; nếu dùng Parallel Consumer cho hệ thống đang chạy thì cần biết rủi ro này.

### 4.2. Cách 2: tự làm: consumer chỉ nhận, worker pool xử lý, commit offset liên tục

Nếu không muốn phụ thuộc thư viện, bạn có thể tự làm điều Parallel Consumer làm (bản đơn giản). Đây cũng là câu hỏi phỏng vấn senior phổ biến: "Kafka consumer xử lý chậm, làm sao song song hóa mà không mất message?"

**Các bước cơ chế:**

1. **Thread poll** chỉ làm ba việc: `poll()`, chuyển record cho worker, commit offset. Vì `KafkaConsumer` **không thread-safe**, mọi lời gọi tới consumer phải nằm trên thread này.
2. **Worker** xử lý record. Để giữ thứ tự theo key, dùng lại ý tưởng lane của Phần 3 (nhiều lane để HOL nhỏ). Nếu không cần thứ tự, dùng một thread pool thường.
3. **Bộ theo dõi offset** cho mỗi partition: tập các offset đang xử lý. Offset được phép commit = offset nhỏ nhất đang xử lý (nếu còn), hoặc offset lớn nhất đã nhận + 1 (nếu không còn gì đang xử lý).
4. **Backpressure bằng `pause()`/`resume()`**: khi số record đang xử lý của một partition vượt ngưỡng, gọi `consumer.pause(partition)`. Consumer vẫn tiếp tục `poll()` (nên không bị đá khỏi group vì `max.poll.interval.ms`) nhưng không nhận thêm record của partition đó. Khi bớt tải thì `resume()`.
5. **Rebalance**: khi bị thu hồi partition, commit offset an toàn cuối cùng và bỏ theo dõi partition đó. Các record đang chạy dở của partition đó sẽ được consumer mới xử lý lại, nên worker phải idempotent.

```java
/** Theo dõi offset đang xử lý của MỘT partition. Gọi từ nhiều thread. */
final class PartitionTracker {
    private final ConcurrentSkipListSet<Long> inFlight = new ConcurrentSkipListSet<>();
    private volatile long highestReceived = -1;

    void received(long offset)  { inFlight.add(offset); highestReceived = offset; }
    void completed(long offset) { inFlight.remove(offset); }
    int inFlightCount()         { return inFlight.size(); }

    /** Offset an toàn để commit: mọi offset NHỎ HƠN giá trị này đều đã xong. */
    OptionalLong committable() {
        if (highestReceived < 0) return OptionalLong.empty();
        Long lowest = inFlight.ceiling(Long.MIN_VALUE);       // null nếu rỗng
        return OptionalLong.of(lowest != null ? lowest : highestReceived + 1);
    }
}
```

```java
@Component
public class ParallelReportConsumer implements SmartLifecycle {

    private static final int MAX_IN_FLIGHT_PER_PARTITION = 500;

    private final Map<TopicPartition, PartitionTracker> trackers = new ConcurrentHashMap<>();
    private final KeyedSingleWriterExecutor lanes = new KeyedSingleWriterExecutor(64, 1_000);
    private final KafkaConsumer<String, ReportRequest> consumer;   // enable.auto.commit=false
    private final ReportService reportService;
    private volatile boolean running;

    // constructor bỏ qua cho gọn

    private void pollLoop() {
        consumer.subscribe(List.of("report-jobs"), new ConsumerRebalanceListener() {
            public void onPartitionsRevoked(Collection<TopicPartition> parts) {
                commitSafeOffsets();                              // commit lần cuối
                parts.forEach(trackers::remove);
            }
            public void onPartitionsAssigned(Collection<TopicPartition> parts) {
                parts.forEach(p -> trackers.put(p, new PartitionTracker()));
            }
        });

        while (running) {
            var records = consumer.poll(Duration.ofMillis(200)); // luôn poll đều đặn
            for (var rec : records) {
                var tp = new TopicPartition(rec.topic(), rec.partition());
                var tracker = trackers.get(tp);
                tracker.received(rec.offset());
                // Lưu ý: nếu lane đầy, put() sẽ chặn thread poll. Ngưỡng pause phải đủ nhỏ
                // so với dung lượng lane để điều này gần như không xảy ra.
                lanes.submitQuietly(rec.key(), () -> {
                    try {
                        reportService.generate(rec.value());   // idempotent theo jobId
                    } finally {
                        tracker.completed(rec.offset());       // xong (kể cả lỗi đã đưa vào DLQ)
                    }
                });
            }
            applyBackpressure();
            commitSafeOffsets();     // có thể giới hạn tần suất, ví dụ mỗi 1 giây
        }
    }

    private void applyBackpressure() {
        var toPause = new ArrayList<TopicPartition>();
        var toResume = new ArrayList<TopicPartition>();
        trackers.forEach((tp, t) -> {
            if (t.inFlightCount() >= MAX_IN_FLIGHT_PER_PARTITION) toPause.add(tp);
            else if (t.inFlightCount() < MAX_IN_FLIGHT_PER_PARTITION / 2) toResume.add(tp);
        });
        consumer.pause(toPause);
        toResume.retainAll(consumer.paused());
        consumer.resume(toResume);
    }

    private void commitSafeOffsets() {
        var offsets = new HashMap<TopicPartition, OffsetAndMetadata>();
        trackers.forEach((tp, t) -> t.committable()
                .ifPresent(o -> offsets.put(tp, new OffsetAndMetadata(o))));
        if (!offsets.isEmpty()) consumer.commitSync(offsets);
    }
}
```

Điều code này giải quyết: job 30 giây chỉ chiếm 1 trong 64 lane, các lane khác vẫn chạy; thread poll luôn `poll()` đều nên không vượt `max.poll.interval.ms`; partition quá tải bị `pause()` thay vì làm đầy bộ nhớ.

Điều nó **không** giải quyết: job 30 giây vẫn giữ offset commit đứng yên ở vị trí của nó. Nếu restart, mọi record sau nó (dù đã xong) bị xử lý lại, vì ta không mã hóa danh sách "đã xong" vào metadata như Parallel Consumer. Job chậm vô hạn thì commit đứng yên vô hạn, nên vẫn cần timeout và DLQ cho từng job. Code thực tế còn phải xử lý: worker chạy xong một record thuộc partition đã bị thu hồi, commit khi shutdown, giới hạn tần suất commit.

> 💡 **Spring Kafka có giúp được không?** `concurrency` của container chỉ tạo nhiều consumer, mỗi consumer vẫn giữ trọn partition của nó, nên không chống được HOL. Spring Kafka có thuộc tính `asyncAcks` (từ 2.8) cho phép ack thủ công không theo thứ tự: container tự hoãn commit cho tới khi các "lỗ hổng" offset được lấp, và từ 3.2 listener trả về `CompletableFuture`/`Mono` cũng được commit theo cách này. Nhưng theo tài liệu, consumer bị pause cho tới khi mọi offset của lần poll trước đã được commit, nghĩa là một job 30 giây trong lô vẫn chặn lô kế tiếp. Nó giúp song song **trong một lô**, chưa phải lời giải HOL hoàn chỉnh. Vì vậy cách 2 thường được viết bằng `KafkaConsumer` thuần như trên.

### 4.3. Cách 3: tách topic theo loại job và SLA (fast lane / slow lane)

**Bài toán.** Phân tích ở Phần 2.4 cho thấy 0,1% job lớn chiếm 75% thời gian. Thay vì để chúng trộn chung, tách luồng ngay từ đầu.

**Cơ chế.** Producer (hoặc một bước "phân loại" ngay sau đó) quyết định job thuộc loại nào dựa trên thông tin biết trước: số dòng dữ liệu ước tính, loại báo cáo, gói dịch vụ của khách.

```java
public void submit(ReportRequest req) {
    long estimatedRows = reportService.estimateRows(req);      // COUNT(*) rẻ, có index
    String topic = estimatedRows > 100_000 ? "report-jobs-slow" : "report-jobs-fast";
    kafkaTemplate.send(topic, req.userId(), req);
}
```

```
report-jobs-fast  (24 partition)  ──▶ 24 consumer, SLA p99 < 2 giây
report-jobs-slow  (6 partition)   ──▶ consumer riêng, max.poll.records=1,
                                      max.poll.interval.ms lớn, SLA "trong 15 phút"
```

Job lớn chỉ còn chặn job lớn khác, và người tạo báo cáo lớn vốn đã chấp nhận chờ. Nhóm consumer của hai lane có thể triển khai, scale và cảnh báo độc lập.

**Trade-off.** Phân loại dựa trên ước lượng nên có thể sai (job "nhỏ" hóa ra lớn); có thể thêm cơ chế "job chạy quá 5 giây trên fast lane thì hủy và đẩy sang slow lane". Thêm topic là thêm thứ phải vận hành. Trong slow lane vẫn còn HOL, chỉ là ở mức chấp nhận được. Cách này cũng là ý tưởng của **bulkhead** (vách ngăn tàu thủy): một khoang thủng không làm chìm cả tàu.

### 4.4. Cách 4: Kafka Share Groups (KIP-932 "Queues for Kafka")

**Ý tưởng.** Cộng đồng Kafka thừa nhận nhu cầu dùng Kafka làm queue là có thật, nên KIP-932 bổ sung một loại group mới: **share group**. Khác với consumer group truyền thống:

- **Nhiều consumer cùng đọc một partition**. Số consumer không còn bị giới hạn bởi số partition.
- **Ack từng record**. Broker theo dõi trạng thái từng record trong một "cửa sổ" của partition.
- **Acquisition lock** (khóa nhận việc): khi một consumer nhận record, record bị khóa trong một khoảng thời gian (mặc định 30 giây, cấu hình bằng `group.share.record.lock.duration.ms` ở broker hoặc `share.record.lock.duration.ms` theo group). Hết thời gian mà chưa ack thì record được trả lại cho consumer khác. Giống visibility timeout của SQS.
- **Delivery count**: broker đếm số lần một record đã được giao. Vượt giới hạn (mặc định 5) thì record bị bỏ qua (archive), tránh poison message lặp vô hạn.
- **Không đảm bảo thứ tự**, kể cả trong partition, vì record được giao và giao lại độc lập.

Bốn kiểu ack của consumer:

| Kiểu | Ý nghĩa |
|---|---|
| `ACCEPT` | Xử lý xong |
| `RELEASE` | Trả lại để giao lại (lỗi tạm thời) |
| `REJECT` | Không xử lý được, đừng giao lại nữa |
| `RENEW` | Gia hạn lock cho job cần thêm thời gian (thêm ở Kafka 4.2, KIP-1222) |

**Trạng thái phát hành** (kiểm tra tại thời điểm viết, cuối 2026): early access ở Kafka 4.0, preview ở 4.1 (chưa khuyến nghị cho production), và **production-ready từ Kafka 4.2** (phát hành tháng 2/2026). Chỉ có client Java hỗ trợ đầy đủ; client các ngôn ngữ khác còn đang theo kịp. Spring for Apache Kafka hỗ trợ share consumer từ 4.0 và coi là production từ 4.1 (đi cùng Kafka 4.2), tức là thuộc thế hệ Spring Boot 4. Nếu dự án còn ở Spring Boot 3, bạn có thể dùng trực tiếp `KafkaShareConsumer` của `kafka-clients` 4.2+.

**Code với `kafka-clients` thuần:**

```java
Properties props = new Properties();
props.put("bootstrap.servers", "localhost:9092");
props.put("group.id", "report-workers");                  // tên share group
props.put("share.acknowledgement.mode", "explicit");      // ack thủ công từng record
props.put("key.deserializer", StringDeserializer.class.getName());
props.put("value.deserializer", StringDeserializer.class.getName());

try (var consumer = new KafkaShareConsumer<String, String>(props)) {
    consumer.subscribe(List.of("report-jobs"));
    while (running) {
        var records = consumer.poll(Duration.ofMillis(500));
        for (var rec : records) {
            try {
                reportService.generate(rec.value());
                consumer.acknowledge(rec, AcknowledgeType.ACCEPT);
            } catch (TransientException e) {
                consumer.acknowledge(rec, AcknowledgeType.RELEASE); // giao lại sau
            } catch (Exception e) {
                consumer.acknowledge(rec, AcknowledgeType.REJECT);  // bỏ, không thử lại
            }
        }
        consumer.commitSync();   // gửi các ack lên broker
    }
}
```

**Code với Spring Kafka 4.1+:**

```java
@Bean
ShareConsumerFactory<String, String> shareConsumerFactory() {
    Map<String, Object> props = Map.of(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, "localhost:9092",
            ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
            ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
    return new DefaultShareConsumerFactory<>(props);
}

@Bean
ShareKafkaListenerContainerFactory<String, String> manualShareFactory(
        ShareConsumerFactory<String, String> cf) {
    var factory = new ShareKafkaListenerContainerFactory<>(cf);
    factory.getContainerProperties().setShareAckMode(ContainerProperties.ShareAckMode.MANUAL);
    factory.setConcurrency(10);     // 10 consumer, không phụ thuộc số partition
    return factory;
}

@KafkaListener(topics = "report-jobs", groupId = "report-workers",
               containerFactory = "manualShareFactory")
public void handle(ConsumerRecord<String, String> rec, ShareAcknowledgment ack) {
    try {
        reportService.generate(rec.value());
        ack.acknowledge();          // ACCEPT
    } catch (TransientException e) {
        ack.release();              // RELEASE
    } catch (Exception e) {
        ack.reject();               // REJECT
    }
}
```

Lưu ý từ tài liệu Spring Kafka: share consumer không hỗ trợ batch listener, `CommonErrorHandler`, seek hay tích hợp dead-letter topic như consumer thường; ở chế độ MANUAL, lần poll tiếp theo bị chặn cho tới khi mọi record của lần poll trước được ack.

**Trade-off.** Share group biến Kafka thành queue thực thụ cho các job **không cần thứ tự**, và cùng một topic vẫn có thể được consumer group thường đọc để replay hay phân tích. Nhưng nó mới production-ready gần đây, hệ sinh thái công cụ (giám sát, DLQ, client ngoài Java) đang hoàn thiện, và nó không thay thế được các tính năng mà broker queue lâu đời có sẵn như priority, delay message, routing linh hoạt. Job dài hơn lock duration phải chủ động `RENEW`.

### 4.5. Một biến thể kiến trúc: consumer proxy (push-based)

Uber giải bài toán này bằng một lớp trung gian tên **Consumer Proxy** (công bố 2021, sau đó mở mã nguồn với tên uForwarder, 2026). Proxy đọc Kafka, **đẩy từng message** tới service qua gRPC, service xử lý và trả status, proxy theo dõi ack từng message (out-of-order commit tracking) và chỉ commit offset liên tục khi an toàn. Nhờ đó nhiều instance service xử lý được message của cùng một partition, message độc được đưa vào DLQ thay vì chặn partition. Chi tiết ở Phần 11.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Nếu phải ở lại với Kafka, tôi có bốn lựa chọn. Một là Parallel Consumer xử lý song song theo key trong một partition, theo dõi từng offset và mã hóa offset đã xong vào metadata của commit, nhưng repo này hiện không còn được Confluent bảo trì. Hai là tự làm: thread poll chỉ nhận và chuyển record sang các lane theo key, theo dõi offset đang xử lý, chỉ commit tới offset liên tục đã xong, và dùng pause/resume để backpressure mà vẫn poll đều. Ba là tách topic fast lane và slow lane theo SLA. Bốn là Share Groups của KIP-932, production-ready từ Kafka 4.2, cho nhiều consumer đọc chung partition, ack từng record, có lock timeout và delivery count, đổi lại không giữ thứ tự."

---

## Phần 5: RabbitMQ: work queue đúng nghĩa

### 5.1. Bài toán: gửi 200.000 email thông báo, email nào lỗi thì chỉ email đó thử lại

Một hệ thống cần gửi email/SMS cho khách: xác nhận đơn, nhắc thanh toán, khuyến mãi. Mỗi email gọi một nhà cung cấp bên ngoài, thường mất 200 ms, nhưng khi nhà cung cấp chậm thì có thể 10 giây, có lúc trả lỗi 503. Yêu cầu:

- Email lỗi thì thử lại sau, **không chặn** email khác.
- Email lỗi quá 5 lần thì đưa vào chỗ riêng để người vận hành xem.
- Thêm worker là gửi nhanh hơn, không phụ thuộc số partition.

Đây là bài toán work queue "chuẩn sách giáo khoa", và RabbitMQ được thiết kế cho nó. Mô hình exchange, queue, binding đã được giải thích ở [09-microservices/02-messaging-distributed-transaction.md](../09-microservices/02-messaging-distributed-transaction.md) Phần 4; ở đây tập trung vào các cơ chế chống HOL và xử lý lỗi.

### 5.2. Cơ chế 1: ack/nack từng message

Khi RabbitMQ giao một message cho consumer, message chuyển sang trạng thái **unacked** (đã giao, chưa xác nhận). Consumer có ba lựa chọn cho **riêng message đó**:

- `basicAck`: xong, broker xóa message.
- `basicNack(requeue=true)` hoặc `basicReject(requeue=true)`: trả lại queue để giao lại.
- `basicNack(requeue=false)`: không giao lại; nếu queue có cấu hình **dead letter exchange (DLX)** thì message được chuyển sang đó.

Nếu consumer chết (đứt kết nối) khi còn message unacked, broker tự trả các message đó về queue. Không có khái niệm "offset" chung, nên một message chậm không giữ chân message nào khác. Đây là khác biệt căn bản so với Kafka ở Phần 2.2.

### 5.3. Cơ chế 2: prefetch (QoS) và cái bẫy HOL ẩn bên trong

**Prefetch** (`basic.qos`) là số message tối đa broker được giao cho một consumer mà chưa được ack. Nó giống "số khách mỗi quầy thu ngân được phép giữ sẵn trong giỏ chờ".

Spring AMQP mặc định prefetch là **250**. Với job nhanh, prefetch cao giúp throughput tốt vì consumer luôn có sẵn message trong bộ đệm. Nhưng với job chậm và dao động, prefetch cao **tái tạo HOL ở phía client**:

```
Prefetch = 250, 4 consumer, queue có 1.000 email:

consumer-1 buffer: [email chậm 10s][249 email nhanh đang chờ trong bộ nhớ consumer-1]
consumer-2 buffer: [250 email nhanh] → xong sau 50 giây, rồi ngồi chờ vì queue đã hết
consumer-3, 4:     tương tự

→ 249 email nằm trong bộ đệm của consumer-1 phải chờ email chậm,
  dù consumer-2,3,4 rảnh. Broker không "lấy lại" được vì đã giao cho consumer-1.
```

Quy tắc thực hành:
- **Job dài hoặc dao động lớn**: prefetch = 1 (hoặc rất nhỏ). Mỗi worker chỉ giữ đúng job đang làm, job tiếp theo luôn ở broker và đi tới worker rảnh đầu tiên. Đây là "fair dispatch" trong tutorial chính thức của RabbitMQ.
- **Job ngắn, đồng đều**: prefetch vài chục đến vài trăm để tối ưu throughput.

### 5.4. Cơ chế 3: dead letter, delivery limit, quorum queue

**Quorum queue** là loại queue được nhân bản bằng thuật toán Raft trên nhiều node, là lựa chọn khuyến nghị cho dữ liệu quan trọng (mirrored classic queue đã bị loại bỏ ở RabbitMQ 4.0). Một tính năng quan trọng cho bài toán poison message: quorum queue đếm số lần giao lại mỗi message, và từ RabbitMQ 4.0 có **delivery limit mặc định là 20**. Message bị giao lại quá giới hạn thì bị dead-letter (nếu có DLX) hoặc bị bỏ. Nhờ đó một message độc không thể vòng lặp mãi.

**Priority**: classic queue hỗ trợ priority qua `x-max-priority`; quorum queue hỗ trợ priority từ 4.0 nhưng chỉ phân biệt hai mức (cao/thường). Thực tế, thay vì priority trong một queue, nhiều team chọn **hai queue riêng** (urgent và bulk) với nhóm worker riêng: dễ hiểu, dễ giám sát, không bị đói.

**Consumer timeout**: RabbitMQ có `consumer_timeout` (mặc định 30 phút ở bản gốc; dịch vụ cloud có thể đặt khác). Message unacked quá thời gian này thì channel bị đóng và message được trả lại queue. Nghĩa là RabbitMQ không hợp cho job chạy hàng giờ mà giữ message suốt thời gian đó; job như vậy nên dùng workflow engine (Phần 8) hoặc mô hình "nhận job, ghi trạng thái vào DB, ack ngay, chạy nền".

### 5.5. Code Spring AMQP (Spring Boot 3)

```yaml
spring:
  rabbitmq:
    listener:
      simple:
        acknowledge-mode: manual     # tự ack/nack trong code
        prefetch: 1                  # job dao động → không giữ hàng trong buffer
        concurrency: 8               # 8 consumer thread mỗi instance
        max-concurrency: 32          # tự tăng khi queue dồn
```

```java
@Configuration
class EmailQueueConfig {

    @Bean
    Queue emailQueue() {
        return QueueBuilder.durable("email.send")
                .quorum()                                  // nhân bản Raft
                .deliveryLimit(5)                          // quá 5 lần giao → dead letter
                .deadLetterExchange("email.dlx")
                .deadLetterRoutingKey("email.send.dead")
                .build();
    }

    @Bean
    Queue emailDeadQueue() {
        return QueueBuilder.durable("email.send.dead").quorum().build();
    }

    @Bean
    DirectExchange emailDlx() { return new DirectExchange("email.dlx"); }

    @Bean
    Binding deadBinding() {
        return BindingBuilder.bind(emailDeadQueue()).to(emailDlx()).with("email.send.dead");
    }
}
```

```java
@Component
@RequiredArgsConstructor
class EmailWorker {

    private final EmailGateway gateway;
    private final ProcessedJobRepository processed;     // bảng chống trùng

    @RabbitListener(queues = "email.send")
    void handle(EmailJob job, Channel channel,
                @Header(AmqpHeaders.DELIVERY_TAG) long tag) throws IOException {
        try {
            if (processed.alreadyDone(job.jobId())) {    // at-least-once → phải idempotent
                channel.basicAck(tag, false);
                return;
            }
            gateway.send(job);                           // 200 ms ... 10 s
            processed.markDone(job.jobId());
            channel.basicAck(tag, false);                // chỉ ack ĐÚNG message này
        } catch (TransientGatewayException e) {
            channel.basicNack(tag, false, true);         // trả lại queue, quorum queue đếm số lần
        } catch (Exception e) {
            channel.basicNack(tag, false, false);        // lỗi vĩnh viễn → DLX ngay
        }
    }
}
```

Hành vi: email chậm 10 giây chỉ chiếm một consumer thread; với prefetch 1, các email khác đi tới thread rảnh. Email lỗi tạm thời được trả lại, quá 5 lần thì sang `email.send.dead`. Lỗi vĩnh viễn (địa chỉ sai) đi thẳng sang dead letter.

Một điểm cần biết: `basicNack(requeue=true)` đưa message về queue **ngay**, không có độ trễ, nên nếu nhà cung cấp đang sập, message sẽ bị thử lại liên tục. Muốn retry có độ trễ, dùng `RetryInterceptorBuilder` của Spring AMQP (retry trong bộ nhớ, chiếm thread) hoặc mẫu "queue chờ có TTL rồi dead-letter quay lại queue chính", hoặc plugin delayed message.

### 5.6. Trade-off và giới hạn

RabbitMQ mạnh ở routing linh hoạt, ack từng message, DLX, priority, độ trễ thấp. Điểm yếu: không được thiết kế để giữ message lâu và đọc lại (dù RabbitMQ Streams từ 3.9 đã bổ sung mô hình log), throughput một queue có giới hạn vì mỗi queue có một leader, queue rất dài (hàng triệu message) làm tốn bộ nhớ/đĩa và chậm, và bạn phải tự vận hành cluster nếu không dùng dịch vụ managed (Amazon MQ, CloudAMQP).

**Ai đang dùng**: Celery (Python) và rất nhiều hệ thống job dùng RabbitMQ làm broker mặc định. DoorDash là ví dụ ngược: họ từng chạy hơn 900 loại task bất đồng bộ trên RabbitMQ + Celery và chuyển sang Kafka vì broker liên tục sập dưới tải (xem Phần 11).

> **Khi phỏng vấn, trả lời gọn như sau:**
> "RabbitMQ là work queue thực thụ: mỗi message được ack hoặc nack riêng, consumer chết thì message unacked tự quay về queue, nên job chậm chỉ chiếm một consumer chứ không chặn ai. Tôi đặt prefetch thấp, thường là 1, cho job dài, vì prefetch cao làm message bị giữ trong buffer của một consumer đang bận, tức HOL ở phía client. Poison message xử lý bằng quorum queue có delivery limit cộng dead letter exchange, retry có độ trễ bằng queue chờ có TTL. Với job chạy quá consumer timeout, mặc định 30 phút, tôi không giữ message mà chuyển sang workflow engine hoặc lưu trạng thái job vào DB."

---

## Phần 6: Amazon SQS: queue được quản lý hoàn toàn

### 6.1. Bài toán: chuyển mã video, mỗi job từ 1 đến 40 phút

Một nền tảng học trực tuyến cho giảng viên tải video lên. Mỗi video cần chuyển mã (transcode) sang 3 độ phân giải. Video ngắn mất 1 phút, video dài 2 giờ mất 40 phút. Worker chạy trên EC2/ECS và có thể bị thu hồi bất cứ lúc nào (spot instance). Team không muốn vận hành broker.

### 6.2. Cơ chế cốt lõi: visibility timeout

SQS không có khái niệm "consumer đang giữ message" như RabbitMQ. Thay vào đó:

1. Worker gọi `ReceiveMessage`. SQS trả message kèm một **receipt handle** (biên nhận cho lần nhận này).
2. Message không bị xóa mà trở nên **vô hình** với mọi worker khác trong khoảng **visibility timeout** (mặc định 30 giây, tối đa 12 giờ).
3. Worker làm xong thì gọi `DeleteMessage` với receipt handle. Đây chính là "ack".
4. Nếu hết visibility timeout mà chưa xóa (worker chết, hoặc làm quá lâu), message **hiện lại** và worker khác nhận được. Số lần nhận (`ApproximateReceiveCount`) tăng lên.

Hình dung: visibility timeout giống việc **mượn sách thư viện có hạn trả**. Quá hạn mà không gia hạn thì thư viện coi như sách "có sẵn" và cho người khác mượn.

**Cái bẫy với job dài**: đặt visibility timeout 30 giây cho job 40 phút thì sau 30 giây message hiện lại, worker thứ hai nhận và bắt đầu chuyển mã **cùng video**, rồi worker thứ ba... Đặt luôn 12 giờ thì khi worker chết, video phải chờ 12 giờ mới được thử lại.

**Giải pháp: heartbeat bằng `ChangeMessageVisibility`.** Đặt visibility timeout vừa phải (ví dụ 5 phút) và trong lúc làm việc, cứ mỗi 2 phút gia hạn thêm 5 phút. Worker sống thì message không bao giờ hiện lại; worker chết thì tối đa 5 phút sau message được giao cho worker khác. Lưu ý theo tài liệu AWS: giới hạn 12 giờ tính từ lần nhận đầu tiên và gia hạn không reset giới hạn này; job dài hơn 12 giờ AWS khuyên dùng Step Functions.

### 6.3. Code AWS SDK v2

```java
@Component
@RequiredArgsConstructor
public class TranscodeWorker {

    private static final int VISIBILITY_SECONDS = 300;       // 5 phút
    private final SqsClient sqs;
    private final TranscodeService transcoder;
    private final ScheduledExecutorService heartbeat = Executors.newScheduledThreadPool(4);
    private final String queueUrl = "https://sqs.ap-southeast-1.amazonaws.com/123456789012/transcode";

    public void runLoop() {
        while (!Thread.currentThread().isInterrupted()) {
            var resp = sqs.receiveMessage(ReceiveMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .maxNumberOfMessages(1)         // job dài → nhận từng cái (tương tự prefetch=1)
                    .waitTimeSeconds(20)            // long polling, giảm số lần gọi rỗng
                    .visibilityTimeout(VISIBILITY_SECONDS)
                    .build());

            for (Message msg : resp.messages()) {
                ScheduledFuture<?> hb = heartbeat.scheduleAtFixedRate(
                        () -> extendVisibility(msg), 120, 120, TimeUnit.SECONDS);
                try {
                    transcoder.process(parse(msg.body()));      // 1–40 phút, idempotent
                    sqs.deleteMessage(b -> b.queueUrl(queueUrl)
                                            .receiptHandle(msg.receiptHandle())); // = ack
                } catch (Exception e) {
                    // Không xóa: hết visibility timeout message sẽ hiện lại để thử lại.
                    // Quá maxReceiveCount thì SQS tự chuyển sang DLQ.
                    log.warn("Transcode lỗi, để SQS giao lại", e);
                } finally {
                    hb.cancel(false);
                }
            }
        }
    }

    private void extendVisibility(Message msg) {
        sqs.changeMessageVisibility(ChangeMessageVisibilityRequest.builder()
                .queueUrl(queueUrl)
                .receiptHandle(msg.receiptHandle())
                .visibilityTimeout(VISIBILITY_SECONDS)   // tính lại 5 phút kể từ BÂY GIỜ
                .build());
    }
}
```

Nếu dùng Spring Cloud AWS 3.x, `@SqsListener` lo phần polling, concurrency (`maxConcurrentMessages`) và ack (mặc định xóa message khi listener chạy thành công, có chế độ `MANUAL` với tham số `Acknowledgement`). Ví dụ trên dùng SDK thuần để thấy rõ cơ chế.

### 6.4. DLQ và redrive

Cấu hình **redrive policy** trên queue nguồn: `maxReceiveCount = 5` và ARN của DLQ. Message bị nhận quá 5 lần mà chưa bị xóa sẽ được SQS tự chuyển sang DLQ. Sau khi sửa lỗi, dùng tính năng **DLQ redrive** (trên console hoặc API `StartMessageMoveTask`) để chuyển message từ DLQ về queue nguồn. Đặt cảnh báo CloudWatch trên `ApproximateNumberOfMessagesVisible` của DLQ lớn hơn 0.

### 6.5. FIFO queue và `MessageGroupId`: thứ tự theo nhóm, HOL chỉ trong nhóm

Queue **standard** của SQS: throughput gần như không giới hạn, at-least-once, thứ tự "cố gắng hết sức" (không đảm bảo). Queue **FIFO** (tên kết thúc bằng `.fifo`): giữ thứ tự và chống trùng trong cửa sổ 5 phút (`MessageDeduplicationId` hoặc deduplication theo nội dung).

Điểm hay của FIFO là **`MessageGroupId`**: thứ tự chỉ được đảm bảo **trong một group**. Khi một message của group A đang được xử lý (đang vô hình), SQS không giao message tiếp theo của group A cho ai, nhưng vẫn giao message của group B, C cho các worker khác.

```
FIFO queue, MessageGroupId = courseId:

group "course-1": [v1 40 phút][v2][v3]   ← v2, v3 chờ v1 (đúng ý: giữ thứ tự)
group "course-2": [v4][v5]               ← worker khác xử lý bình thường
group "course-3": [v6]                   ← worker khác xử lý bình thường
```

So với Kafka: HOL vẫn có nhưng **phạm vi là một group (một key)**, không phải một partition chứa hàng nghìn key. Đây đúng là chế độ `KEY` của Parallel Consumer, nhưng broker làm sẵn cho bạn. Chọn `MessageGroupId` càng chi tiết (theo đơn hàng thay vì theo khách hàng) thì càng song song.

### 6.6. Trade-off và giới hạn

SQS không cần vận hành, scale gần như vô hạn, tính tiền theo request. Đổi lại: chỉ có trên AWS, độ trễ cao hơn broker tự host (hàng chục ms), không có routing/fanout (phải ghép với SNS hoặc EventBridge), message có giới hạn kích thước (xem quota hiện hành; payload lớn dùng claim-check, Phần 9), thời gian lưu message tối đa 14 ngày, không đọc lại sau khi đã xóa. Visibility timeout tối đa 12 giờ.

**Ai đang dùng**: SQS là một trong những dịch vụ AWS lâu đời nhất (2006) và là khối xây dựng tiêu chuẩn cho xử lý bất đồng bộ trên AWS; AWS Lambda đọc SQS qua event source mapping.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "SQS ack bằng cách xóa message; khi nhận, message vô hình trong visibility timeout, hết hạn mà chưa xóa thì hiện lại cho worker khác. Với job dài tôi đặt timeout vừa phải và gia hạn định kỳ bằng ChangeMessageVisibility như heartbeat, để worker chết thì job được giao lại nhanh, nhưng giới hạn tổng là 12 giờ. Poison message xử lý bằng redrive policy với maxReceiveCount sang DLQ, sửa xong thì redrive về queue gốc. Cần thứ tự thì dùng FIFO queue với MessageGroupId: thứ tự và HOL chỉ trong phạm vi một group, các group khác vẫn chạy song song."

---

## Phần 7: Lựa chọn nhẹ: Redis Streams và job queue trên database

Không phải hệ thống nào cũng cần thêm một broker. Hai lựa chọn "dùng cái đã có" rất phổ biến.

### 7.1. Redis Streams với consumer group

**Bài toán**: một service nhỏ đã dùng Redis làm cache, cần một hàng đợi job nhẹ (vài trăm job/giây, job vài giây) mà không muốn dựng RabbitMQ.

**Cơ chế**: Redis Stream là một log chỉ ghi thêm trong Redis (giống Kafka thu nhỏ), nhưng consumer group của Redis Streams **ack từng message**, nên hành xử như work queue:

- `XADD jobs * type report userId 42`: thêm job.
- `XREADGROUP GROUP workers w1 COUNT 10 BLOCK 5000 STREAMS jobs >`: worker `w1` nhận các message **chưa giao cho ai** (ký hiệu `>`). Message được ghi vào **Pending Entries List (PEL)** của `w1`.
- `XACK jobs workers <id>`: xác nhận xong, message rời PEL.
- `XPENDING jobs workers`: xem message nào đang treo, của worker nào, đã treo bao lâu, giao bao nhiêu lần.
- `XAUTOCLAIM jobs workers w2 60000 0-0 COUNT 10` (Redis 6.2+): worker `w2` "giành lại" các message đã treo quá 60 giây (do `w1` chết). Đây là cơ chế tương đương visibility timeout, nhưng bạn phải tự chạy định kỳ.

```
XADD ──▶ [stream: 1-0, 2-0, 3-0, 4-0]
              │ XREADGROUP >
     ┌────────┴────────┐
     w1: PEL{1-0,3-0}  w2: PEL{2-0}     ← mỗi message chỉ giao cho 1 worker
     XACK 1-0 ✔        XACK 2-0 ✔
     w1 chết, 3-0 treo → w2 XAUTOCLAIM 3-0 sau 60s → xử lý lại
```

Một message chậm chỉ nằm trong PEL của một worker, các message khác vẫn được giao cho worker rảnh. Không có HOL theo partition.

**Trade-off**: độ bền phụ thuộc cấu hình persistence của Redis (AOF/RDB) và replication bất đồng bộ, nên failover có thể mất vài message vừa ghi. Bộ nhớ là giới hạn (phải `XTRIM`/`MAXLEN`). Logic giành lại job treo, đếm số lần giao để đưa vào DLQ phải tự viết. Phù hợp cho job không quá quan trọng hoặc đã idempotent và có cơ chế đối soát.

### 7.2. Job queue trên database với `FOR UPDATE SKIP LOCKED`

**Bài toán**: một ứng dụng Spring Boot với PostgreSQL cần chạy job nền: tạo hóa đơn PDF sau khi thanh toán, đồng bộ dữ liệu sang đối tác. Vài chục job/giây. Yêu cầu quan trọng: **tạo job phải cùng transaction với nghiệp vụ** (thanh toán commit thì job chắc chắn tồn tại, rollback thì job không tồn tại). Với broker riêng, bạn sẽ gặp dual-write và phải dùng Outbox; với DB queue, job nằm ngay trong DB nên được miễn phí.

**Cách ngây thơ và vì sao hỏng**:

```sql
-- Mỗi worker chạy câu này
SELECT * FROM jobs WHERE status = 'READY' ORDER BY id LIMIT 1;
UPDATE jobs SET status = 'RUNNING' WHERE id = ?;
```

Hai worker cùng `SELECT` ra job 1, cùng `UPDATE`, cùng chạy job 1. Thêm `FOR UPDATE` thì đúng nhưng worker 2 bị **block** chờ worker 1 commit, các worker xếp hàng sau một dòng: lại là HOL, lần này ở tầng lock của database.

**Giải pháp: `SKIP LOCKED`.** Mệnh đề này bảo database: "dòng nào đang bị transaction khác khóa thì bỏ qua, lấy dòng kế tiếp". Mỗi worker nhận một lô job khác nhau mà không chờ nhau. PostgreSQL (9.5+), MySQL 8.0+, Oracle đều hỗ trợ; SQL Server dùng hint `READPAST` cho mục đích tương tự.

Mô hình an toàn là **claim có lease** (nhận việc có hạn): transaction ngắn chỉ để đánh dấu job "của tôi tới thời điểm X", sau đó chạy job **ngoài transaction**. Đừng giữ transaction mở suốt thời gian chạy job.

```sql
CREATE TABLE jobs (
    id            BIGSERIAL PRIMARY KEY,
    type          TEXT        NOT NULL,
    payload       JSONB       NOT NULL,
    status        TEXT        NOT NULL DEFAULT 'READY',   -- READY, RUNNING, DONE, DEAD
    priority      INT         NOT NULL DEFAULT 0,
    run_at        TIMESTAMPTZ NOT NULL DEFAULT now(),     -- hỗ trợ delay/retry backoff
    attempts      INT         NOT NULL DEFAULT 0,
    locked_by     TEXT,
    locked_until  TIMESTAMPTZ,
    last_error    TEXT
);
CREATE INDEX jobs_ready_idx ON jobs (priority DESC, run_at) WHERE status = 'READY';
```

```java
@Repository
@RequiredArgsConstructor
class JobQueueRepository {

    private final JdbcTemplate jdbc;

    /** Transaction ngắn: nhận tối đa n job, gắn lease 5 phút, commit ngay. */
    @Transactional
    public List<Job> claim(String workerId, int n) {
        return jdbc.query("""
            WITH next AS (
                SELECT id FROM jobs
                WHERE status = 'READY' AND run_at <= now()
                ORDER BY priority DESC, run_at
                LIMIT ?
                FOR UPDATE SKIP LOCKED              -- worker khác bỏ qua các dòng này
            )
            UPDATE jobs j
               SET status = 'RUNNING', locked_by = ?, attempts = attempts + 1,
                   locked_until = now() + interval '5 minutes'
              FROM next
             WHERE j.id = next.id
         RETURNING j.*
            """, JOB_ROW_MAPPER, n, workerId);
    }

    public void complete(long id) {
        jdbc.update("UPDATE jobs SET status = 'DONE', locked_by = NULL WHERE id = ?", id);
    }

    /** Lỗi: thử lại với backoff lũy thừa, quá 5 lần thì DEAD (tương đương DLQ). */
    public void fail(long id, int attempts, String error) {
        jdbc.update("""
            UPDATE jobs SET status = CASE WHEN ? >= 5 THEN 'DEAD' ELSE 'READY' END,
                   run_at = now() + make_interval(secs => power(2, ?) * 10),
                   last_error = ?, locked_by = NULL
             WHERE id = ?
            """, attempts, attempts, error, id);
    }

    /** Reaper: job RUNNING quá lease (worker chết) thì trả về READY. */
    public int releaseExpired() {
        return jdbc.update("""
            UPDATE jobs SET status = 'READY', locked_by = NULL
             WHERE status = 'RUNNING' AND locked_until < now()
            """);
    }
}
```

Job dài hơn 5 phút thì worker gia hạn `locked_until` định kỳ (heartbeat), giống `ChangeMessageVisibility` của SQS. Vì worker chết giữa chừng sẽ làm job chạy lại, job vẫn phải idempotent.

**Trade-off**: dễ nhất về vận hành (không thêm hạ tầng), transactional với nghiệp vụ, truy vấn trạng thái job bằng SQL, ưu tiên và lịch chạy linh hoạt. Đổi lại: tạo tải polling lên DB chính, bảng job có tỉ lệ cập nhật cao nên cần chú ý vacuum (PostgreSQL) và dọn dẹp job cũ; throughput hợp lý ở mức hàng chục đến vài trăm (có khi hàng nghìn) job/giây tùy phần cứng, không phải hàng trăm nghìn như Kafka.

### 7.3. Thư viện có sẵn trong hệ Java

Thay vì tự viết, có các thư viện dựng sẵn trên đúng ý tưởng này:

- **JobRunr**: enqueue job bằng lambda (`jobScheduler.enqueue(() -> invoiceService.generate(orderId))`), lưu job trong DB (SQL hoặc NoSQL), tự retry với backoff, có dashboard web. Rất gần với Hangfire của .NET.
- **db-scheduler**: một bảng duy nhất, hướng tới task định kỳ và one-time task trên cụm; hỗ trợ chiến lược polling `lock-and-fetch` dùng `SELECT ... FOR UPDATE SKIP LOCKED` trên các DB hỗ trợ.
- **Quartz (clustered)**: bật `org.quartz.jobStore.isClustered=true` với JDBC JobStore, các node phối hợp qua khóa dòng trong bảng `QRTZ_LOCKS`. Quartz mạnh về lịch (cron, misfire), không phải hàng đợi throughput cao.
- **ShedLock**: không phải queue, chỉ đảm bảo một `@Scheduled` chạy trên một node (xem file 09-microservices/02).

**Ai đang dùng**: mô hình "job queue trên kho dữ liệu sẵn có" rất phổ biến trong hệ Ruby/Rails: GitHub tạo ra **Resque** (Redis) năm 2009 để thay DelayedJob (DB) cho job nền của họ; Shopify công bố gem **job-iteration** để job nền chạy Resque/Sidekiq có thể bị ngắt và chạy tiếp, vì deploy thường xuyên làm job dài bị giết giữa chừng.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Khi tải vừa phải và job cần tạo cùng transaction với nghiệp vụ, tôi dùng job queue ngay trên database: worker nhận job bằng `SELECT ... FOR UPDATE SKIP LOCKED` để các worker không chặn nhau, đánh dấu RUNNING kèm lease trong một transaction ngắn, chạy job ngoài transaction, có reaper trả job hết lease về READY, và retry với backoff, quá số lần thì DEAD. Ưu điểm là không thêm hạ tầng và không gặp dual-write; nhược điểm là tải polling lên DB và throughput giới hạn. Trong Java có JobRunr, db-scheduler, Quartz cluster. Redis Streams với XACK, XPENDING, XAUTOCLAIM là lựa chọn nhẹ khác nếu đã có Redis và chấp nhận độ bền của Redis."

---

## Phần 8: Job chạy rất lâu và nhiều bước: workflow engine

### 8.1. Bài toán: quy trình xử lý video kéo dài từ phút đến ngày

Mở rộng bài toán video ở Phần 6. Quy trình thật gồm nhiều bước:

1. Tải video gốc từ storage (1 phút).
2. Chuyển mã sang 3 độ phân giải, chạy song song (mỗi bản 5–40 phút).
3. Sinh phụ đề tự động bằng một dịch vụ AI bên ngoài (có thể mất 2 giờ, hay bị lỗi 429).
4. Chờ giảng viên **duyệt** phụ đề (vài phút đến vài ngày).
5. Xuất bản và gửi thông báo.

Nếu bước 3 lỗi, không được làm lại bước 2 (tốn 40 phút máy). Nếu giảng viên không duyệt trong 7 ngày, tự xuất bản không phụ đề. Ở mọi thời điểm, phải trả lời được "video X đang ở bước nào".

### 8.2. Cách làm ngây thơ: nối các queue lại với nhau

Cách hay gặp: mỗi bước là một queue, bước này xong thì gửi message sang queue của bước sau, trạng thái lưu trong bảng `video_status`.

```
download-queue ──▶ transcode-queue ──▶ subtitle-queue ──▶ (chờ duyệt?) ──▶ publish-queue
      │                  │                  │                    │
      └──── mỗi worker tự cập nhật bảng video_status, tự retry, tự timeout ────┘
```

Nó chạy được, nhưng sau vài tháng bạn có:
- Logic "bước tiếp theo là gì" **rải rác** ở 5 worker, không ai nhìn thấy toàn bộ quy trình.
- Chờ 3 bản transcode song song xong mới sang bước 3: phải tự viết bộ đếm trong DB, xử lý race condition khi hai bản xong cùng lúc.
- "Chờ duyệt tối đa 7 ngày": phải có job định kỳ quét bảng tìm video quá hạn.
- Retry, timeout, backoff mỗi worker làm một kiểu.
- Một message bị mất giữa hai bước (gửi lỗi, DLQ quên xử lý) thì video **kẹt vĩnh viễn** mà không ai biết.

Bạn đang vô tình tự viết một workflow engine, nhưng thiếu kiểm thử.

### 8.3. Giải pháp: durable execution với workflow engine

**Workflow engine** cho phép viết toàn bộ quy trình như một hàm bình thường, còn engine đảm bảo hàm đó **chạy tới cùng** bất kể process chết, deploy lại, hay phải chờ nhiều ngày. Ý tưởng này gọi là **durable execution** (thực thi bền vững).

Với **Temporal** (và tiền thân của nó là **Cadence**, ra đời ở Uber):

- **Workflow** là code điều phối, viết bằng Java bình thường. Mỗi khi workflow làm một việc có kết quả (gọi activity, hẹn giờ, nhận signal), Temporal server ghi một sự kiện vào **event history** bền vững.
- **Activity** là một bước làm việc thật (gọi API, chuyển mã), có thể lỗi, được retry tự động theo `RetryOptions`.
- Khi worker chết, worker khác lấy workflow, **replay** event history để dựng lại trạng thái (biến cục bộ, vị trí đang chạy), rồi chạy tiếp từ đúng chỗ dừng. Các activity đã xong **không chạy lại**, kết quả lấy từ history.
- `Workflow.sleep(Duration.ofDays(7))` là một timer bền vững trên server, không chiếm thread.
- **Heartbeat** cho activity dài: activity báo "tôi còn sống, đã xong 60%" định kỳ. Quá `heartbeatTimeout` không thấy heartbeat thì Temporal coi activity chết và retry, kèm theo tiến độ cuối cùng để activity mới có thể chạy tiếp từ đó.
- Bốn loại timeout cho activity: `ScheduleToStart`, `StartToClose`, `ScheduleToClose`, `Heartbeat`.

Bên dưới, Temporal cũng dùng **task queue** để phân việc cho worker, nhưng mỗi task được giao và xác nhận riêng, nên không có HOL kiểu partition.

### 8.4. Code Temporal Java SDK

```java
@WorkflowInterface
public interface VideoPipelineWorkflow {
    @WorkflowMethod
    void process(String videoId);

    @SignalMethod
    void approveSubtitles(boolean approved);     // giảng viên bấm "duyệt"

    @QueryMethod
    String currentStep();                        // API trạng thái hỏi "đang ở bước nào"
}

@ActivityInterface
public interface VideoActivities {
    String download(String videoId);
    String transcode(String sourcePath, String resolution);
    String generateSubtitles(String sourcePath);
    void publish(String videoId, boolean withSubtitles);
}
```

```java
public class VideoPipelineWorkflowImpl implements VideoPipelineWorkflow {

    // Activity ngắn: timeout 2 phút, thử tối đa 5 lần
    private final VideoActivities quick = Workflow.newActivityStub(VideoActivities.class,
            ActivityOptions.newBuilder()
                    .setStartToCloseTimeout(Duration.ofMinutes(2))
                    .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(5).build())
                    .build());

    // Activity dài: timeout 3 giờ, BẮT BUỘC heartbeat mỗi < 1 phút
    private final VideoActivities heavy = Workflow.newActivityStub(VideoActivities.class,
            ActivityOptions.newBuilder()
                    .setStartToCloseTimeout(Duration.ofHours(3))
                    .setHeartbeatTimeout(Duration.ofMinutes(1))
                    .setRetryOptions(RetryOptions.newBuilder()
                            .setInitialInterval(Duration.ofSeconds(10))
                            .setBackoffCoefficient(2.0)
                            .setMaximumAttempts(10)
                            .build())
                    .build());

    private String step = "STARTED";
    private Boolean approved;                     // null = chưa có quyết định

    @Override
    public void process(String videoId) {
        step = "DOWNLOAD";
        String source = quick.download(videoId);

        step = "TRANSCODE";
        List<Promise<String>> outputs = new ArrayList<>();
        for (String res : List.of("1080p", "720p", "480p")) {
            outputs.add(Async.function(heavy::transcode, source, res));   // chạy song song
        }
        Promise.allOf(outputs).get();             // chờ đủ 3 bản, không cần bộ đếm trong DB

        step = "SUBTITLE";
        heavy.generateSubtitles(source);          // lỗi 429 → Temporal tự retry với backoff

        step = "WAIT_APPROVAL";
        // Chờ signal tối đa 7 ngày. Timer bền vững trên server, worker có restart cũng không sao.
        boolean gotDecision = Workflow.await(Duration.ofDays(7), () -> approved != null);

        step = "PUBLISH";
        quick.publish(videoId, gotDecision && approved);
        step = "DONE";
    }

    @Override public void approveSubtitles(boolean ok) { this.approved = ok; }
    @Override public String currentStep() { return step; }
}
```

```java
public class VideoActivitiesImpl implements VideoActivities {
    @Override
    public String transcode(String sourcePath, String resolution) {
        ActivityExecutionContext ctx = Activity.getExecutionContext();
        // Nếu đây là lần retry, lấy tiến độ đã báo lần trước để chạy tiếp
        int startSegment = ctx.getHeartbeatDetails(Integer.class).orElse(0);
        for (int seg = startSegment; seg < totalSegments(sourcePath); seg++) {
            encodeSegment(sourcePath, resolution, seg);
            ctx.heartbeat(seg + 1);                // "tôi còn sống, đã xong seg+1 đoạn"
        }
        return outputPath(sourcePath, resolution);
    }
    // ... các activity khác
}
```

```java
// Khởi động workflow từ API; workflowId = "video-{id}" giúp chống tạo trùng
VideoPipelineWorkflow wf = client.newWorkflowStub(VideoPipelineWorkflow.class,
        WorkflowOptions.newBuilder()
                .setTaskQueue("video-pipeline")
                .setWorkflowId("video-" + videoId)
                .build());
WorkflowClient.start(wf::process, videoId);   // trả về ngay, workflow chạy nền

// Worker process
WorkerFactory factory = WorkerFactory.newInstance(client);
Worker worker = factory.newWorker("video-pipeline");
worker.registerWorkflowImplementationTypes(VideoPipelineWorkflowImpl.class);
worker.registerActivitiesImplementations(new VideoActivitiesImpl());
factory.start();
```

Có starter `temporal-spring-boot-starter` để tự đăng ký worker và inject `WorkflowClient` trong Spring Boot.

**Ràng buộc quan trọng: code workflow phải deterministic** (chạy lại cho ra cùng chuỗi lệnh), vì replay dựa vào điều đó. Trong workflow không dùng `Thread.sleep`, `System.currentTimeMillis()`, `UUID.randomUUID()`, `new Random()`, không gọi I/O trực tiếp; dùng `Workflow.sleep`, `Workflow.currentTimeMillis()`, `Workflow.randomUUID()` và đưa I/O vào activity. Thay đổi code workflow khi còn workflow cũ đang chạy phải dùng versioning (`Workflow.getVersion`).

### 8.5. Các lựa chọn khác

- **Cadence**: dự án gốc của Uber, Temporal là bản fork do chính các tác giả tạo ra.
- **AWS Step Functions**: workflow định nghĩa bằng JSON (Amazon States Language), managed hoàn toàn, tích hợp sẵn với Lambda/ECS/SQS. Loại Standard chạy được tới 1 năm, loại Express tối đa 5 phút. Hợp khi đã ở AWS và các bước là dịch vụ AWS.
- **Camunda** (Zeebe trong Camunda 8): workflow theo chuẩn BPMN, mạnh khi quy trình có người dùng nghiệp vụ tham gia thiết kế và có nhiều bước con người duyệt.
- Ngoài ra: Netflix Conductor (nay là Orkes Conductor), Azure Durable Functions.

### 8.6. Khi nào queue không còn đủ

Dùng workflow engine khi có **từ hai dấu hiệu trở lên**:
- Job có nhiều bước, cần retry/timeout riêng từng bước và không làm lại bước đã xong.
- Có bước chờ lâu (giờ, ngày) hoặc chờ sự kiện bên ngoài (người duyệt, callback đối tác).
- Có fan-out/fan-in (chạy song song rồi gom kết quả).
- Cần bù trừ (compensation) kiểu saga khi một bước thất bại.
- Cần trả lời "job đang ở bước nào" một cách tin cậy.

Không cần workflow engine khi job là một bước độc lập, vài giây đến vài phút: một queue + idempotent worker là đủ và rẻ hơn nhiều.

**Trade-off**: thêm một hệ thống phức tạp để vận hành (Temporal server + database, hoặc trả tiền Temporal Cloud), mô hình lập trình có ràng buộc deterministic, độ trễ mỗi bước cao hơn một message queue. Đổi lại bạn bỏ được hàng nghìn dòng code "điều phối tự chế".

**Ai đang dùng**: Netflix viết trên tech blog rằng họ chạy các cloud operation của Spinnaker trên Temporal, và tỉ lệ deploy thất bại do lỗi tạm thời giảm từ khoảng 4% xuống 0,0001%. Stripe có trang chia sẻ trên temporal.io về việc xây nền tảng workflow nội bộ trên Temporal. Coinbase có case study về việc dùng Cadence (tiền thân Temporal) thay cho engine tự viết để xử lý giao dịch.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Khi job có nhiều bước, chạy hàng giờ hay hàng ngày, có bước chờ người duyệt hoặc cần chạy song song rồi gom kết quả, tôi không nối các queue với nhau mà dùng workflow engine như Temporal hoặc Step Functions. Temporal cho durable execution: mỗi bước được ghi vào event history, worker chết thì worker khác replay và chạy tiếp, activity đã xong không chạy lại, timer chờ 7 ngày nằm trên server. Activity dài dùng heartbeat để phát hiện worker chết nhanh và lưu tiến độ để retry chạy tiếp. Đổi lại code workflow phải deterministic và phải vận hành thêm một hệ thống, nên job một bước ngắn thì queue là đủ."

---

## Phần 9: Các pattern phụ trợ cho hệ thống chạy job

Chọn đúng công nghệ mới là một nửa. Nửa còn lại là các pattern giúp hệ thống job chạy ổn khi tải thật, lỗi thật, khách hàng thật.

### 9.1. Claim-check: đừng nhét file 50 MB vào message

**Bài toán**: job xử lý ảnh gửi nguyên ảnh (5–50 MB) trong message. Kafka mặc định giới hạn message khoảng 1 MB, SQS và RabbitMQ cũng có giới hạn và hiệu năng giảm mạnh với message lớn: broker tốn bộ nhớ, replication chậm, consumer lag tăng.

**Giải pháp claim-check** (giống **gửi đồ ở tủ giữ đồ siêu thị**: bạn cầm theo cái thẻ, không cầm cái balo): producer lưu payload lớn vào object storage (S3, Azure Blob, MinIO), message chỉ chứa tham chiếu.

```java
public void submitImageJob(UUID jobId, byte[] image) {
    String key = "jobs/" + jobId + "/input.jpg";
    s3.putObject(b -> b.bucket("job-payloads").key(key), RequestBody.fromBytes(image));
    // Message chỉ vài trăm byte
    queue.send(new ImageJob(jobId, "s3://job-payloads/" + key, image.length));
}
```

Lưu ý: đặt lifecycle rule để xóa object cũ; consumer phải xử lý trường hợp object đã bị xóa; ghi object **trước** rồi mới gửi message. Với SQS, AWS có **Amazon SQS Extended Client Library for Java** tự làm claim-check qua S3.

### 9.2. Backpressure: để hệ thống nói "chậm lại"

**Backpressure** (áp lực ngược) là cơ chế để phía nhận báo cho phía gửi rằng nó không theo kịp, thay vì nhận vô hạn rồi sập. Ta đã gặp nhiều dạng:
- `BlockingQueue` có giới hạn, `put()` chặn khi đầy (Phần 3).
- `consumer.pause()`/`resume()` của Kafka (Phần 4.2).
- Prefetch của RabbitMQ, `maxNumberOfMessages` của SQS: worker chỉ nhận lượng nó xử lý được.
- Ở API: khi queue quá dài, trả `429 Too Many Requests` hoặc `503` kèm `Retry-After` thay vì nhận thêm job mà biết chắc sẽ trễ SLA.

Nguyên tắc: **mọi hàng đợi trong bộ nhớ đều phải có giới hạn**. `Executors.newFixedThreadPool(n)` dùng `LinkedBlockingQueue` không giới hạn: dưới tải cao nó nuốt job tới khi `OutOfMemoryError`. Hãy tự tạo `ThreadPoolExecutor` với `ArrayBlockingQueue` có giới hạn và `RejectedExecutionHandler` rõ ràng (ví dụ `CallerRunsPolicy` để chính thread gửi phải chạy, tự động chậm lại).

### 9.3. Priority: job gấp đi trước, nhưng đừng để job thường chết đói

**Bài toán**: cùng một hàng đợi gửi email có OTP (phải tới trong 10 giây) và email khuyến mãi (2 triệu email gửi lúc 9 giờ sáng). Nếu chung hàng FIFO, OTP xếp sau 2 triệu email khuyến mãi.

Cách làm:
- **Queue riêng cho từng mức ưu tiên**, nhóm worker riêng (ví dụ `otp` có 10 worker luôn sẵn, `bulk` có 50 worker). Đây là cách đơn giản và đáng tin nhất, cũng là bulkhead.
- Priority trong broker (`x-max-priority` của RabbitMQ classic queue, cột `priority` trong DB queue).
- Worker đọc nhiều queue theo **trọng số** (ví dụ 5 lần `otp` rồi 1 lần `bulk`) để job ưu tiên thấp không bị **starvation** (đói, không bao giờ được chạy).

### 9.4. Fairness và rate limit theo tenant: chống "noisy neighbor"

**Bài toán**: hệ thống SaaS có 500 khách hàng (tenant). Khách A import 1 triệu dòng, tạo 1 triệu job lúc 9:00. Khách B tạo 10 job lúc 9:01. Với một queue FIFO chung, B chờ sau cả triệu job của A. A là **noisy neighbor** (hàng xóm ồn ào).

Đây vẫn là HOL, chỉ là ở cấp tenant. Các cách giải:

1. **Hạn mức theo tenant khi nhận job**: mỗi tenant tối đa N job đang chờ/đang chạy; vượt thì trả 429 hoặc giữ ở bảng "chờ nạp".
2. **Rate limit khi xử lý**: worker xin token từ bucket của tenant trước khi chạy job.
3. **Hàng đợi theo tenant + vòng tròn (round-robin)**: dispatcher lấy lần lượt mỗi tenant một job.
4. **Shuffle sharding** (AWS dùng thuật ngữ này): mỗi tenant được gán vào một tổ hợp ngẫu nhiên vài queue trong số nhiều queue, nên hai tenant hiếm khi chung toàn bộ queue.

Ví dụ rate limit theo tenant với Bucket4j:

```java
@Component
class TenantRateLimiter {
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    boolean tryAcquire(String tenantId) {
        return buckets.computeIfAbsent(tenantId, id -> Bucket.builder()
                        .addLimit(Bandwidth.builder()
                                .capacity(20)                               // burst 20 job
                                .refillGreedy(20, Duration.ofSeconds(1))    // 20 job/giây/tenant
                                .build())
                        .build())
                .tryConsume(1);
    }
}

// Trong worker DB queue: tenant hết hạn mức thì đẩy run_at lùi lại, nhường worker cho tenant khác
if (!rateLimiter.tryAcquire(job.tenantId())) {
    jobRepo.reschedule(job.id(), Duration.ofSeconds(1));
    return;
}
```

Trong cụm nhiều instance, bucket phải nằm ở nơi chung (Bucket4j có tích hợp Redis, Hazelcast, JDBC...).

### 9.5. Poison message và DLQ

**Poison message** là message lỗi mỗi lần xử lý. Quy tắc chung cho mọi công nghệ:

1. **Phân loại lỗi**: lỗi tạm thời (timeout, 503, deadlock) thì retry với backoff; lỗi vĩnh viễn (dữ liệu sai, vi phạm nghiệp vụ, lỗi deserialize) thì đưa thẳng vào DLQ, không retry.
2. **Giới hạn số lần thử**: Kafka `DefaultErrorHandler` + DLT, RabbitMQ quorum queue delivery limit + DLX, SQS `maxReceiveCount`, Share Group delivery count, DB queue cột `attempts`.
3. **DLQ phải có chủ**: cảnh báo khi có message, dashboard xem lý do lỗi, công cụ **redrive** (gửi lại về queue gốc) sau khi sửa. DLQ không ai xem là "thùng rác có tổ chức", không phải giải pháp.
4. Lưu kèm metadata: lỗi gì, lần thử thứ mấy, thời điểm, stack trace rút gọn.

### 9.6. Idempotent worker: at-least-once là mặc định

Mọi công nghệ trong file này (Kafka, RabbitMQ, SQS, Redis Streams, DB queue, cả activity của Temporal) đều giao **ít nhất một lần**: worker chết sau khi làm xong nhưng trước khi ack, job sẽ chạy lại. Vì vậy worker phải **idempotent** (chạy nhiều lần cho cùng kết quả như chạy một lần).

Kỹ thuật phổ biến nhất: bảng ghi job đã xử lý, ghi **cùng transaction** với tác động nghiệp vụ:

```java
@Transactional
public void handle(InvoiceJob job) {
    int inserted = jdbc.update("""
        INSERT INTO processed_jobs (job_id, processed_at) VALUES (?, now())
        ON CONFLICT (job_id) DO NOTHING
        """, job.jobId());
    if (inserted == 0) return;                  // đã làm rồi → bỏ qua
    invoiceRepository.save(Invoice.from(job));  // cùng transaction với dòng processed_jobs
}
```

Với tác động bên ngoài không nằm trong transaction (gửi email, gọi thanh toán), truyền **idempotency key** = `jobId` cho bên thứ ba (đa số cổng thanh toán hỗ trợ), hoặc chấp nhận "có thể gửi trùng" nếu nghiệp vụ cho phép. Chi tiết các kỹ thuật idempotent consumer và Inbox pattern xem file 09-microservices/02, Phần 6.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Ngoài chọn công nghệ, tôi luôn áp dụng vài pattern: claim-check để payload lớn nằm ở S3 còn message chỉ chứa tham chiếu; backpressure bằng hàng đợi có giới hạn, pause consumer hoặc trả 429; tách queue theo mức ưu tiên kèm trọng số để không starvation; hạn mức và rate limit theo tenant để một khách không làm nghẽn mọi khách khác; phân loại lỗi tạm thời và vĩnh viễn, giới hạn số lần thử, DLQ có cảnh báo và có công cụ redrive; và worker luôn idempotent vì mọi hệ thống queue đều at-least-once."

---

## Phần 10: Async request-reply cho API

### 10.1. Bài toán: API xuất báo cáo bị timeout

API `POST /reports` gọi thẳng `reportService.generate()` trong request. Báo cáo lớn mất 3 phút. Load balancer timeout 60 giây, client nhận `504 Gateway Timeout`, người dùng bấm lại, server giờ chạy **hai** báo cáo giống nhau. Trong lúc đó thread của Tomcat bị chiếm, các request khác xếp hàng.

### 10.2. Giải pháp: trả `202 Accepted` ngay, kết quả đến sau

Mẫu **Asynchronous Request-Reply** (tài liệu Azure Architecture Center mô tả chi tiết):

1. Client gửi `POST /reports` (kèm header `Idempotency-Key` để bấm lại không tạo job mới).
2. Server **ghi bản ghi job trạng thái PENDING vào DB và đẩy job vào queue**, trả ngay `202 Accepted` với `Location: /reports/jobs/{jobId}`.
3. Worker xử lý, cập nhật trạng thái `RUNNING`, rồi `SUCCEEDED` (kèm link kết quả) hoặc `FAILED`.
4. Client lấy kết quả bằng một trong ba cách:
   - **Polling**: gọi `GET /reports/jobs/{jobId}` định kỳ, server có thể gửi `Retry-After` gợi ý khoảng chờ.
   - **Webhook**: server gọi lại URL client đăng ký khi xong (cho tích hợp server-to-server).
   - **Push**: WebSocket hoặc Server-Sent Events cho giao diện web.

```
Client                       API                     DB/Queue               Worker
  │ POST /reports ─────────▶ │ INSERT job PENDING ───▶│                       │
  │                          │ (+ outbox/queue)       │──── job ─────────────▶│
  │ ◀── 202, Location ────── │                        │                       │ RUNNING
  │ GET /jobs/42 ──────────▶ │ ◀── PENDING/RUNNING ── │                       │
  │ ◀── 200 {RUNNING} ────── │                        │                       │
  │        ...               │                        │ ◀── SUCCEEDED, url ── │
  │ GET /jobs/42 ──────────▶ │                        │                       │
  │ ◀── 200 {SUCCEEDED,url}  │                        │                       │
```

```java
@RestController
@RequestMapping("/reports")
@RequiredArgsConstructor
class ReportController {

    private final ReportJobService jobs;

    @PostMapping
    ResponseEntity<JobView> submit(@RequestHeader("Idempotency-Key") String idemKey,
                                   @RequestBody ReportRequest req) {
        ReportJob job = jobs.submit(idemKey, req);      // trùng key → trả lại job cũ
        return ResponseEntity.accepted()
                .location(URI.create("/reports/jobs/" + job.id()))
                .body(JobView.of(job));
    }

    @GetMapping("/jobs/{id}")
    ResponseEntity<JobView> status(@PathVariable UUID id) {
        ReportJob job = jobs.find(id);
        var resp = ResponseEntity.ok();
        if (!job.isFinished()) resp.header(HttpHeaders.RETRY_AFTER, "5");   // gợi ý poll sau 5s
        return resp.body(JobView.of(job));
    }
}

@Service
@RequiredArgsConstructor
class ReportJobService {
    private final ReportJobRepository repo;
    private final OutboxRepository outbox;

    @Transactional   // bản ghi job và message cùng một transaction → không mất job (Outbox)
    public ReportJob submit(String idemKey, ReportRequest req) {
        return repo.findByIdempotencyKey(idemKey).orElseGet(() -> {
            ReportJob job = repo.save(ReportJob.pending(idemKey, req));
            outbox.save(OutboxMessage.of("report-jobs", job.id(), req));
            return job;
        });
    }
}
```

### 10.3. Job "kẹt" PENDING: phải có người đi tuần

Job có thể kẹt vì nhiều lý do: message bị mất trước khi tới queue (nếu không dùng outbox), worker chết và message rơi vào DLQ mà trạng thái DB vẫn RUNNING, bug làm worker bỏ qua job. Người dùng nhìn thấy "Đang xử lý..." mãi mãi, đây là trải nghiệm tệ nhất.

Giải pháp là một **sweeper** (job đi tuần) chạy định kỳ:

```java
@Scheduled(fixedDelay = 60_000)
@SchedulerLock(name = "report-job-sweeper")      // ShedLock: chỉ một instance chạy
void sweepStuckJobs() {
    // 1. PENDING quá 10 phút mà chưa ai nhận → đẩy lại vào queue (job phải idempotent)
    repo.findPendingOlderThan(Duration.ofMinutes(10)).forEach(this::republish);
    // 2. RUNNING mà không có heartbeat quá 15 phút → coi như worker chết → READY hoặc FAILED
    repo.findRunningWithoutHeartbeat(Duration.ofMinutes(15)).forEach(this::retryOrFail);
    // 3. Quá hạn tuyệt đối (ví dụ 2 giờ) → FAILED/EXPIRED, báo người dùng, cảnh báo cho team
    repo.findOlderThan(Duration.ofHours(2)).forEach(this::expire);
}
```

Thêm vào đó: metric "số job PENDING theo tuổi" và cảnh báo khi job cũ nhất vượt SLA. Khi job vào DLQ, consumer của DLQ phải cập nhật trạng thái job thành FAILED để người dùng biết.

**Trade-off**: client phức tạp hơn (phải poll hoặc nhận webhook), cần lưu trạng thái job, cần dọn dẹp kết quả cũ. Không dùng mẫu này cho thao tác vốn nhanh (dưới 1–2 giây); khi đó đồng bộ đơn giản hơn.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Với thao tác lâu, API không xử lý trong request mà ghi job PENDING cùng outbox trong một transaction rồi trả 202 Accepted với Location trỏ tới endpoint trạng thái, có Idempotency-Key để bấm lại không tạo job trùng. Client lấy kết quả bằng polling với Retry-After, webhook, hoặc push qua WebSocket/SSE. Tôi luôn có sweeper định kỳ đẩy lại job PENDING quá lâu, xử lý job RUNNING mất heartbeat, và đánh dấu FAILED/EXPIRED khi quá hạn tuyệt đối, kèm metric tuổi của job cũ nhất để cảnh báo."

---

## Phần 11: Bảng so sánh, cây quyết định và case study

### 11.1. Bảng so sánh tổng hợp

Sau khi đi qua từng công nghệ, đây là bảng tóm tắt để ôn nhanh. Mỗi ô đã được giải thích ở các phần trước.

| Tiêu chí | Kafka (consumer group) | Kafka Share Group | RabbitMQ | Amazon SQS | Redis Streams | DB queue (SKIP LOCKED) | Temporal / workflow |
|---|---|---|---|---|---|---|---|
| Mô hình | Log, offset | Log + ack từng record | Queue, push | Queue, pull | Log + PEL | Bảng + lease | Durable execution |
| Đơn vị song song | Partition | Record | Message | Message | Message | Dòng | Activity/workflow |
| Ack | Offset "tới N" | Từng record | Từng message | Xóa message | XACK | UPDATE status | Theo từng bước |
| Job chậm gây HOL | Có (cả partition) | Không | Không (nếu prefetch thấp) | Không (FIFO: trong group) | Không | Không | Không |
| Thứ tự | Chặt trong partition | Không | Gần FIFO | FIFO theo group | Theo stream | Tự quy định | Trong workflow |
| Job dài | Kém (`max.poll.interval.ms`) | Lock + RENEW | `consumer_timeout` 30 phút | Visibility ≤ 12 giờ | Tự XAUTOCLAIM | Lease + heartbeat | Giờ đến tháng |
| Retry/DLQ | DLT (Spring) | Delivery count | DLX + delivery limit | Redrive policy | Tự viết | Cột attempts | RetryOptions |
| Đọc lại quá khứ | Có | Có (từ topic) | Không (trừ Streams) | Không | Có (trong retention) | Có (bảng) | Event history |
| Vận hành | Nặng | Nặng (Kafka 4.2+) | Trung bình | Không (managed) | Nhẹ nếu có Redis | Không thêm gì | Nặng hoặc Cloud |
| Throughput | Rất cao | Cao | Cao | Rất cao | Cao | Vừa | Vừa |

### 11.2. Cây quyết định

```
Message của bạn là gì?
│
├── SỰ KIỆN đã xảy ra, nhiều bên cần đọc, cần replay/audit, cần thứ tự theo key
│     └──▶ KAFKA (consumer group). Thời gian xử lý ngắn và đều → giữ nguyên.
│           └── Một vài consumer có xử lý chậm/dao động?
│                 ├── Không cần thứ tự → Share Group (Kafka 4.2+) hoặc đẩy sang work queue
│                 ├── Cần thứ tự theo key → Parallel Consumer / tự dispatch theo key + commit liên tục
│                 └── Chậm theo loại job biết trước → tách topic fast lane / slow lane
│
└── VIỆC cần làm (job), mỗi việc một worker
      │
      ├── Nhiều bước, chờ lâu (giờ/ngày), chờ người duyệt, fan-out/fan-in, cần compensation?
      │     └──▶ WORKFLOW ENGINE (Temporal, Step Functions, Camunda)
      │
      ├── Job phải tạo cùng transaction với nghiệp vụ, tải vừa (≤ vài trăm job/s),
      │   không muốn thêm hạ tầng?
      │     └──▶ DB QUEUE (SKIP LOCKED, JobRunr, db-scheduler)
      │
      ├── Ở AWS, không muốn vận hành broker, job ≤ 12 giờ?
      │     └──▶ SQS (FIFO + MessageGroupId nếu cần thứ tự theo nhóm)
      │
      ├── Cần routing linh hoạt, priority, độ trễ thấp, tự host hoặc đa cloud?
      │     └──▶ RABBITMQ (quorum queue, prefetch thấp cho job dài, DLX)
      │
      └── Đã có Redis, job không quá quan trọng, muốn nhẹ?
            └──▶ REDIS STREAMS (consumer group + XAUTOCLAIM)
```

Một kiến trúc thực tế rất hay gặp là **kết hợp**: Kafka làm xương sống sự kiện ("đơn hàng đã tạo"), một service đọc event rồi **tạo job** vào work queue phù hợp ("hãy gửi email xác nhận", "hãy xuất hóa đơn"). Mỗi công nghệ làm đúng việc của nó.

### 11.3. Case study 1: Uber Consumer Proxy (uForwarder)

**Bối cảnh** (bài "Enabling Seamless Kafka Async Queuing with Consumer Proxy", Uber Engineering, 8/2021): hơn 300 microservice của Uber dùng Kafka cho pub-sub và hàng đợi bất đồng bộ. Họ gặp đúng hai vấn đề của Phần 2:
- **Song song bị giới hạn bởi số partition**: bài viết tính rằng nếu mỗi message gọi một dịch vụ mất 1 giây và cần 1.000 message/giây, theo cách tiêu thụ chuẩn bạn cần khoảng 1.000 partition, phần lớn gần như nằm không. Một cluster chỉ chịu được số partition có hạn.
- **HOL**: độ trễ của một nhà cung cấp thanh toán tăng đột biến, hoặc một poison message, chặn mọi message sau nó trong partition.

**Giải pháp**: Consumer Proxy là một cluster đứng giữa Kafka và service. Proxy đọc Kafka, **đẩy từng message** tới các instance của service qua gRPC; service trả status code. Proxy theo dõi ack từng message (out-of-order commit tracking) và chỉ commit offset liên tục khi an toàn. Message độc được đưa vào DLQ (nack) để proxy commit tiếp; DLQ có thể replay hoặc xóa sau. Có circuit breaker để ngừng đẩy khi service sập, tránh đẩy nhầm message lành vào DLQ. Đổi lại, sau rebalance có thể giao trùng, nên service phải chống trùng.

**Diễn tiến**: tháng 2/2026 Uber công bố mở mã nguồn dưới tên **uForwarder**, cho biết đây là cách chính để đọc Kafka trong các workload pub-sub ở Uber với hơn 1.000 consumer service, và bổ sung cơ chế phát hiện và giảm thiểu HOL chủ động.

**Bài học**: ở quy mô lớn, thay vì để mỗi team tự giải HOL, Uber biến nó thành một lớp hạ tầng dùng chung: service chỉ cần một endpoint gRPC, không cần biết Kafka.

### 11.4. Case study 2: Confluent Parallel Consumer

Confluent công bố thư viện Parallel Consumer để xử lý song song trong một partition với ba chế độ `PARTITION`, `KEY`, `UNORDERED`, theo dõi trạng thái từng offset và lưu danh sách offset đã xong (dạng bitset/run-length có nén) vào metadata của offset commit (Phần 4.1). Đây là bằng chứng rằng chính cộng đồng Kafka thừa nhận HOL là vấn đề thật. README hiện ghi dự án không còn được bảo trì và giới thiệu Share Consumer của Apache Kafka như chức năng tương tự, tức hướng giải đã chuyển vào lõi Kafka qua KIP-932.

### 11.5. Case study 3: DoorDash chuyển từ RabbitMQ/Celery sang Kafka

**Bối cảnh** (bài "Eliminating Task Processing Outages by Replacing RabbitMQ with Apache Kafka Without Downtime", DoorDash Engineering, 9/2020): DoorDash chạy hơn 900 loại task bất đồng bộ trên Celery + RabbitMQ. RabbitMQ thường xuyên sập do quá tải, và khi xử lý task ngừng thì đơn hàng không hoàn tất được, tức là sự cố ảnh hưởng trực tiếp doanh thu. Họ cũng gặp tình trạng Celery worker ngừng xử lý dù tải không cao.

**Giải pháp**: xây một hệ thống xử lý task bất đồng bộ đơn giản dựa trên Kafka để chấm dứt sự cố trước, rồi tiếp tục cải tiến. Theo slide talk của họ tại Kafka Summit, bản MVP ra mắt sau 2 tuần phát triển và một tuần sau đó tải task trên RabbitMQ giảm 80%. Bài viết tiếp theo của DoorDash mô tả cách chạy Kafka consumer bên trong Gevent mà không làm nghẽn các greenlet.

**Đọc đúng bài học**: đây không phải bằng chứng "Kafka là work queue tốt hơn RabbitMQ về ngữ nghĩa". Lý do chính là **độ ổn định vận hành ở quy mô của họ** (broker sập, khả năng mở rộng ngang của Kafka), và chính bài viết thừa nhận Kafka không tự giải quyết vấn đề worker Celery ngừng xử lý. Khi dùng Kafka cho task, họ phải tự xây lớp xử lý task ở phía consumer, tức là gánh thêm các vấn đề của Phần 2 và Phần 4. Trong phỏng vấn, nói được "chọn Kafka cho task là đánh đổi: được khả năng mở rộng và độ bền, mất ack từng message nên phải tự xử lý HOL và retry" là điểm cộng lớn.

### 11.6. Case study 4: workflow engine ở Netflix, Stripe, Coinbase

- **Netflix** (Netflix Tech Blog, "How Temporal Powers Reliable Cloud Operations at Netflix", 12/2025): Clouddriver của Spinnaker thực hiện các thao tác thay đổi hạ tầng cloud, dễ hỏng vì lỗi mạng tạm thời. Trước đây họ dùng một framework saga tự viết, khoảng 4% deploy vẫn thất bại vì lỗi tạm thời. Sau khi chạy các thao tác này dưới dạng Temporal workflow, tỉ lệ đó giảm xuống 0,0001%. Lý do cốt lõi: trạng thái workflow nằm bền vững trên Temporal server, instance chết thì workflow được retry hoặc chuyển sang worker khác thay vì mất trạng thái.
- **Stripe**: trang "How Stripe uses Temporal" trên temporal.io mô tả Stripe xây nền tảng workflow nội bộ trên Temporal, mỗi team tự sở hữu worker service, có lớp SDK bọc sẵn bắt buộc khai báo retry policy và phát hiện tĩnh các lời gọi phá vỡ replay.
- **Coinbase**: case study trên temporal.io mô tả Coinbase dùng **Cadence** (tiền thân của Temporal) thay cho engine tự viết để xử lý rollback giao dịch.

Bài học chung: các công ty này không thiếu Kafka hay queue, nhưng khi quy trình có nhiều bước và cần "chạy tới cùng" bất chấp lỗi, họ chọn durable execution thay vì nối queue tự chế.

### 11.7. Case study 5: job queue trong hệ Ruby (GitHub, Shopify)

- **GitHub** viết bài "Introducing Resque" (11/2009): sau khi thử nhiều hệ thống job nền, họ tạo Resque (Redis-backed, lấy cảm hứng từ DelayedJob) và đã xử lý hơn 10 triệu job với nó. Resque sau đó trở thành một trong những thư viện job queue phổ biến nhất của Ruby.
- **Shopify** công bố gem **job-iteration** ("làm job nền có thể bị ngắt và chạy tiếp"): khi số bản ghi tăng, job nền có thể chạy hàng giờ hoặc hàng ngày, trong khi deploy và restart worker diễn ra liên tục, nên job dài bị giết giữa chừng và phải chạy lại từ đầu. Giải pháp là chia job thành các vòng lặp có con trỏ (cursor) lưu được, hoạt động với Resque và Sidekiq. Đây cũng chính là ý tưởng "heartbeat kèm tiến độ" của Temporal ở Phần 8, áp dụng ở tầng thư viện.

### 11.8. Một ghi chú về LinkedIn và nguồn gốc Kafka

Kafka được tạo ra ở LinkedIn để thu thập lượng lớn dữ liệu log và hoạt động người dùng (activity stream) cho nhiều hệ thống cùng đọc: đúng bài toán event stream. Hiểu nguồn gốc này giúp bạn giải thích vì sao các quyết định thiết kế của Kafka (log, offset, partition một consumer) tối ưu cho stream chứ không phải cho job queue.

> **Khi phỏng vấn, trả lời gọn như sau:**
> "Quyết định đầu tiên là message là sự kiện hay là việc cần làm. Sự kiện nhiều bên đọc, cần replay thì Kafka. Việc cần làm thì chọn work queue: SQS nếu ở AWS và không muốn vận hành, RabbitMQ nếu cần routing và priority, DB queue với SKIP LOCKED nếu tải vừa và cần transactional với nghiệp vụ, và workflow engine như Temporal khi job nhiều bước, chạy lâu, có bước chờ. Nếu buộc phải xử lý job trên Kafka thì cần lớp chống HOL như Share Group, Parallel Consumer hoặc consumer proxy như Uber đã làm. Thực tế tôi thường kết hợp: Kafka làm xương sống sự kiện, service đọc sự kiện rồi tạo job vào queue phù hợp."

---

## Góc nhìn từ .NET

Nếu bạn đến từ .NET, hầu hết khái niệm trong file này có tương đương trực tiếp:

| Java / hệ sinh thái chung | .NET / Azure | Ghi chú |
|---|---|---|
| Kafka consumer group | Azure Event Hubs consumer group, Confluent.Kafka | Event Hubs cũng một partition một reader trong consumer group, cũng bị HOL như Kafka |
| Kafka Share Group | (không có tương đương trực tiếp trong Event Hubs) | Bên Azure, việc "queue" thì dùng Service Bus |
| RabbitMQ + Spring AMQP | RabbitMQ.Client, MassTransit | MassTransit có `PrefetchCount`, `ConcurrentMessageLimit`, retry và redelivery cấu hình sẵn |
| SQS visibility timeout + `ChangeMessageVisibility` | Azure Service Bus **peek-lock** + lock renewal | Service Bus processor có `MaxAutoLockRenewalDuration` tự gia hạn lock, tương đương heartbeat SQS |
| SQS FIFO `MessageGroupId` | Service Bus **sessions** (`SessionId`) | Thứ tự trong session, các session chạy song song: cùng ý tưởng "HOL chỉ trong nhóm" |
| SQS DLQ `maxReceiveCount` | Service Bus dead-letter sub-queue, `MaxDeliveryCount` | Service Bus có DLQ sẵn cho mọi queue |
| DB queue / JobRunr | **Hangfire** | Hangfire lưu job trong SQL Server/Redis, có dashboard, retry, recurring job; JobRunr gần như là "Hangfire cho Java" |
| Quartz cluster | Quartz.NET clustered | Cùng thiết kế |
| Single-writer lane với `BlockingQueue` | `System.Threading.Channels` (`Channel.CreateBounded`) | Bounded channel có `BoundedChannelFullMode.Wait` chính là backpressure |
| Temporal Java SDK | Temporal .NET SDK, **Azure Durable Functions** | Durable Functions cũng dựa trên replay event history, cũng yêu cầu orchestrator deterministic |
| Async request-reply 202 + Location | Mẫu Asynchronous Request-Reply (Azure Architecture Center), Durable Functions HTTP API | Durable Functions trả sẵn `statusQueryGetUri` |

Những khác biệt đáng chú ý:

**Azure tách sẵn hai sản phẩm**: Event Hubs cho stream, Service Bus cho queue. Dev .NET thường đã quen chọn Service Bus cho job nên ít gặp HOL kiểu Kafka. Trong hệ Java, Kafka phổ biến tới mức nhiều team dùng nó cho mọi thứ, và đó là nguồn gốc của vấn đề trong file này.

**`IHostedService`/`BackgroundService` + `Channel<T>`** là cách .NET hay làm hàng đợi trong process. Tương đương Java là `ThreadPoolExecutor` với `ArrayBlockingQueue` hoặc lane tự viết như Phần 3. Cả hai đều mất job khi process chết, nên chỉ dùng cho việc chấp nhận mất hoặc có cơ chế khôi phục từ DB.

**Hangfire và JobRunr** giống nhau tới mức API: `BackgroundJob.Enqueue(() => service.Do(x))` bên .NET và `BackgroundJob.enqueue(() -> service.do(x))` bên JobRunr. Nếu bạn đã dùng Hangfire, bạn đã hiểu DB queue.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Event stream và work queue khác nhau thế nào? Cho ví dụ.**
<details><summary>Đáp án</summary>

Event stream là log chỉ ghi thêm chứa sự kiện đã xảy ra: đọc không xóa, nhiều consumer group đọc độc lập với offset riêng, đọc lại được, thứ tự giữ trong partition. Ví dụ Kafka với event "đơn hàng đã tạo" được service email, service điểm thưởng, service phân tích cùng đọc.

Work queue chứa việc cần làm: mỗi job một worker, ack từng message, worker cạnh tranh nhau, làm xong thì job biến mất. Ví dụ RabbitMQ hoặc SQS với job "gửi email xác nhận". Hình ảnh: event stream là sổ nhật ký ai cũng đọc được; work queue là hàng chung trước dãy quầy thu ngân, quầy nào trống thì mời. Xem Phần 1.

Điểm cộng: nói được hai mô hình thường kết hợp, Kafka làm xương sống sự kiện, service đọc event rồi tạo job vào work queue.

</details>

**Q2. Head-of-line blocking là gì?**
<details><summary>Đáp án</summary>

Là hiện tượng phần tử đầu hàng bị kẹt làm mọi phần tử phía sau trong cùng hàng bị kẹt theo, dù tài nguyên ở chỗ khác đang rảnh. Thuật ngữ có từ mạng máy tính, áp dụng cho xử lý message khi một message chậm hoặc lỗi chặn các message sau nó trong cùng partition, cùng lane hoặc cùng buffer.

Ví dụ: partition Kafka có một job 30 giây, mọi job phía sau trong partition đó chờ 30 giây dù các consumer khác rảnh. Xem Phần 1.4 và Phần 2.

Điểm cộng: chỉ ra HOL xuất hiện ở nhiều tầng: partition Kafka, prefetch buffer RabbitMQ, lane trong code, row lock trong DB queue, và cả cấp tenant.

</details>

**Q3. Vì sao thêm consumer vào group không làm Kafka xử lý job nhanh hơn khi đã bằng số partition?**
<details><summary>Đáp án</summary>

Trong một consumer group, mỗi partition chỉ giao cho đúng một consumer để giữ thứ tự. Khi số consumer bằng số partition, consumer thêm vào sẽ ngồi không. Trần công suất của mỗi partition là một consumer, tức một "worker-giây mỗi giây" nếu xử lý tuần tự.

Muốn tăng song song phải tăng partition (đổi mapping key, không giảm lại được) hoặc xử lý song song trong partition (Parallel Consumer, Share Group). Xem Phần 2.4 và 2.5.

Điểm cộng: nói rằng với work queue thì thêm worker là tăng công suất trực tiếp.

</details>

**Q4. Visibility timeout của SQS là gì? Job chạy lâu hơn visibility timeout thì sao?**
<details><summary>Đáp án</summary>

Khi worker nhận message, message không bị xóa mà vô hình với các worker khác trong khoảng visibility timeout. Worker xong thì xóa message (đây là ack). Hết timeout mà chưa xóa thì message hiện lại và worker khác nhận.

Job lâu hơn timeout sẽ bị worker thứ hai nhận và chạy trùng. Cách đúng là đặt timeout vừa phải và gia hạn định kỳ bằng `ChangeMessageVisibility` như heartbeat, giới hạn tổng 12 giờ kể từ lần nhận đầu; dài hơn thì dùng Step Functions hoặc workflow engine. Xem Phần 6.2.

Điểm cộng: nhắc rằng đặt timeout 12 giờ ngay từ đầu làm job của worker chết phải chờ 12 giờ mới được thử lại.

</details>

**Q5. Prefetch trong RabbitMQ là gì và nên đặt bao nhiêu?**
<details><summary>Đáp án</summary>

Prefetch (`basic.qos`) là số message tối đa broker giao cho một consumer mà chưa được ack. Prefetch cao tăng throughput cho job ngắn đều vì consumer luôn có sẵn việc. Nhưng với job dài hoặc dao động, prefetch cao làm message nằm chờ trong buffer của consumer đang bận một job chậm, trong khi consumer khác rảnh: đó là HOL ở phía client.

Job dài đặt prefetch 1 (fair dispatch); job ngắn đặt vài chục đến vài trăm. Spring AMQP mặc định 250. Xem Phần 5.3.

Điểm cộng: liên hệ prefetch với `max.poll.records` của Kafka và `maxNumberOfMessages` của SQS, đều là "nhận bao nhiêu việc trước".

</details>

### Trung cấp

**Q6. Tính thử: partition nhận 50 job/giây, job thường 10 ms. Một job 30 giây xuất hiện. Điều gì xảy ra với lag và latency?**
<details><summary>Đáp án</summary>

Trong 30 giây consumer bận, 1.500 job dồn lại, lag lên 1.500. Sau đó consumer xử lý 100 job/giây nhưng vẫn có 50 job/giây mới đến, nên lag giảm 50/giây, cần thêm 30 giây. Tổng khoảng 3.000 job bị trễ, job đến ngay sau job lớn chờ gần 30 giây, trung bình khoảng 15 giây. p99 của partition trong cửa sổ 5 phút nhảy từ vài chục ms lên gần 30 giây.

Nếu cứ 1.000 job có 1 job lớn thì mỗi 20 giây có 40 giây việc, partition chạy 200% công suất và lag tăng mãi. Xem Phần 2.3, 2.4.

Điểm cộng: chỉ ra 0,1% số job chiếm 75% thời gian xử lý, nên phải đo theo giây xử lý chứ không theo số lượng job.

</details>

**Q7. Listener Kafka đẩy việc sang `CompletableFuture.runAsync()` để xử lý song song có ổn không?**
<details><summary>Đáp án</summary>

Không ổn nếu không theo dõi offset. Listener return ngay nên container commit offset trước khi job thật xong; consumer chết lúc đó thì job mất vĩnh viễn, thành at-most-once. Ngoài ra không có backpressure, bộ nhớ có thể phình.

Cách đúng: theo dõi offset đang xử lý từng partition, chỉ commit tới offset liên tục đã xong, dùng `pause()`/`resume()` để backpressure, commit khi bị thu hồi partition, và worker idempotent. Spring Kafka có `asyncAcks` và hỗ trợ listener trả `CompletableFuture`, nhưng consumer bị pause tới khi lô trước commit xong, nên vẫn còn HOL theo lô. Xem Phần 2.6 và 4.2.

Điểm cộng: nhắc `KafkaConsumer` không thread-safe, mọi lời gọi phải ở thread poll.

</details>

**Q8. Kafka Share Groups (KIP-932) là gì? Khác consumer group ra sao? Đã dùng được production chưa?**
<details><summary>Đáp án</summary>

Share group cho nhiều consumer cùng đọc một partition, ack từng record với `ACCEPT`, `RELEASE`, `REJECT` (và `RENEW` để gia hạn lock từ Kafka 4.2). Record được khóa khi giao (mặc định 30 giây), hết hạn chưa ack thì giao lại; broker đếm delivery count, quá giới hạn (mặc định 5) thì bỏ. Không đảm bảo thứ tự.

Trạng thái: early access ở 4.0, preview ở 4.1, production-ready từ Kafka 4.2 (2/2026). Spring Kafka hỗ trợ qua `ShareKafkaListenerContainerFactory` và `ShareAcknowledgment`, production từ Spring Kafka 4.1. Xem Phần 4.4.

Điểm cộng: nói rõ share group hợp cho job không cần thứ tự; cần thứ tự theo key thì vẫn dùng consumer group kèm xử lý song song theo key.

</details>

**Q9. Vì sao job chạy lâu trong Kafka consumer gây rebalance và xử lý trùng?**
<details><summary>Đáp án</summary>

Consumer phải gọi `poll()` trong khoảng `max.poll.interval.ms` (mặc định 5 phút). Spring Kafka xử lý hết lô (tối đa `max.poll.records`, mặc định 500) rồi mới poll tiếp, nên một lô chứa vài job dài có thể vượt ngưỡng. Consumer bị đá khỏi group, partition chuyển cho consumer khác, offset chưa commit nên lô bị đọc lại từ đầu, job đã làm chạy lại; consumer cũ commit thất bại, join lại, gây thêm rebalance.

Chữa cháy bằng giảm `max.poll.records`, tăng `max.poll.interval.ms`, nhưng gốc rễ là tách xử lý khỏi thread poll hoặc dùng công nghệ phù hợp. Xem Phần 2.7 và file 03-kafka-nang-cao-van-hanh.md.

Điểm cộng: mô tả được vòng lặp rebalance storm.

</details>

**Q10. Viết câu SQL để nhiều worker lấy job từ bảng mà không lấy trùng và không chặn nhau.**
<details><summary>Đáp án</summary>

Dùng `SELECT ... FOR UPDATE SKIP LOCKED` trong một CTE rồi `UPDATE` trạng thái sang RUNNING kèm lease (`locked_until`), `RETURNING` các dòng đã nhận, trong một transaction ngắn. `FOR UPDATE` đảm bảo không hai worker cùng nhận, `SKIP LOCKED` làm worker bỏ qua dòng đang bị khóa thay vì chờ.

Chạy job ngoài transaction, có reaper trả job hết lease về READY, retry với backoff qua cột `run_at`, quá số lần thì DEAD. Xem Phần 7.2.

Điểm cộng: nêu ưu điểm transactional với nghiệp vụ (không cần outbox) và nhược điểm tải polling, bloat của bảng.

</details>

### Senior

**Q11. Hệ thống đang dùng Kafka cho job xuất báo cáo. Người dùng phàn nàn có lúc chờ 10 phút. Bạn điều tra và xử lý thế nào?**
<details><summary>Đáp án</summary>

Điều tra: xem consumer lag theo từng partition chứ không phải tổng, nếu lệch hẳn ở vài partition là dấu hiệu HOL. Đo phân phối thời gian xử lý (histogram, p50/p99/max) theo loại báo cáo; kiểm tra log rebalance và `CommitFailedException` để xem có vượt `max.poll.interval.ms` không; xem có poison message retry liên tục không.

Xử lý ngắn hạn: giảm `max.poll.records`, cấu hình DLT. Trung hạn: tách topic fast/slow lane theo kích thước ước lượng, hoặc xử lý song song theo key với commit offset liên tục. Dài hạn: nếu job không cần thứ tự, chuyển sang Share Group (Kafka 4.2+) hoặc work queue thật (SQS/RabbitMQ/DB queue), API trả 202 + job id, có sweeper cho job kẹt. Xem Phần 2, 4, 10.

Điểm cộng: đề xuất SLO theo loại job và cảnh báo theo tuổi của job cũ nhất thay vì chỉ theo số lag.

</details>

**Q12. Thiết kế hệ thống gửi thông báo (email/SMS/push) cho nền tảng SaaS 500 tenant, có OTP cần tới trong 10 giây và chiến dịch marketing hàng triệu tin.**
<details><summary>Đáp án</summary>

Tách theo SLA: queue `otp` riêng với nhóm worker luôn sẵn, queue `transactional` và queue `bulk` riêng, không trộn priority trong một queue lớn. Công nghệ: SQS (nếu AWS) hoặc RabbitMQ quorum queue, prefetch thấp, ack từng message.

Fairness: hạn mức job đang chờ theo tenant, rate limit theo tenant (token bucket dùng chung trong Redis), chiến dịch lớn được nạp dần vào queue bulk (throttle ở producer). Lỗi: phân loại tạm thời/vĩnh viễn, retry có backoff, DLQ có cảnh báo và redrive. Worker idempotent theo `notificationId`, truyền idempotency key cho nhà cung cấp. Ghi nhận rate limit của nhà cung cấp, có circuit breaker. Xem Phần 5, 6, 9.

Điểm cộng: nhắc chống noisy neighbor bằng shuffle sharding hoặc queue theo tenant, và đo latency OTP end-to-end làm SLO riêng.

</details>

**Q13. Bạn đang dùng mô hình single-writer: mỗi tài khoản dính vào một trong 16 thread. Gần đây p99 tăng vọt ở một số tài khoản. Nguyên nhân có thể là gì và sửa ra sao?**
<details><summary>Đáp án</summary>

Nguyên nhân thường gặp: có task chậm trên lane (gọi API, ghi DB đồng bộ, GC pause, lock) làm mọi tài khoản cùng lane bị chặn: HOL theo lane. Hoặc có tài khoản "nóng" làm một lane quá tải. Kiểm chứng bằng metric độ dài queue và tuổi task cũ nhất **theo từng lane**, và profile thời gian từng loại task.

Sửa: đưa I/O ra khỏi thread single-writer (gửi đi bất đồng bộ, kết quả quay lại đúng lane như một sự kiện mới), đặt timeout, tăng số lane, tách tài khoản nóng hoặc loại task chậm sang lane riêng, dùng queue có giới hạn để backpressure. Xem Phần 3.

Điểm cộng: chỉ ra virtual thread không giải quyết HOL vì lane vẫn tuần tự.

</details>

**Q14. Một quy trình onboarding khách hàng gồm: kiểm tra giấy tờ bằng dịch vụ ngoài (có thể mất 1 giờ), chờ nhân viên duyệt (tối đa 3 ngày), mở tài khoản ở core, gửi email. Bạn dùng gì?**
<details><summary>Đáp án</summary>

Workflow engine (Temporal, Step Functions, hoặc Camunda nếu nghiệp vụ muốn mô hình BPMN). Lý do: nhiều bước, có bước chờ người duyệt kéo dài, cần timeout và retry riêng từng bước, cần không làm lại bước đã xong, cần biết đang ở bước nào, có thể cần compensation (hủy tài khoản đã mở nếu bước sau thất bại).

Với Temporal: activity kiểm tra giấy tờ có heartbeat và retry; chờ duyệt bằng signal với `Workflow.await(Duration.ofDays(3), ...)`; quá hạn thì nhánh hết hạn; workflowId = id hồ sơ để chống trùng; query method cho API trạng thái. Nối các queue với nhau sẽ phải tự viết lại toàn bộ trạng thái, timer, bộ đếm. Xem Phần 8.

Điểm cộng: nhắc ràng buộc deterministic của workflow code và versioning khi đổi code lúc còn workflow đang chạy.

</details>

**Q15. Sếp nói: "Mình đã có Kafka rồi, đừng thêm RabbitMQ". Bạn bảo vệ quan điểm thế nào cho bài toán job dài và dao động?**
<details><summary>Đáp án</summary>

Bắt đầu bằng số liệu: phân phối thời gian xử lý, lag theo partition, số lần rebalance, chi phí dự kiến khi tăng partition. Sau đó đưa ra các lựa chọn theo thứ tự ít thay đổi hạ tầng nhất: (1) tách fast/slow lane trên Kafka; (2) nâng Kafka lên 4.2+ và dùng Share Group nếu job không cần thứ tự; (3) xử lý song song theo key với commit offset liên tục; (4) DB queue nếu tải vừa, vì không thêm hạ tầng; (5) work queue managed (SQS, Amazon MQ) để giảm gánh vận hành.

Nêu rõ trade-off của từng cách: chi phí vận hành, độ phức tạp code, rủi ro. Đề xuất thử nghiệm có đo đạc trên một loại job trước khi áp dụng rộng. Xem Phần 4, 7, 11.

Điểm cộng: thừa nhận lợi ích của việc giữ ít công nghệ (một hệ thống ít phải vận hành hơn) thay vì cực đoan "phải đúng công cụ bằng mọi giá".

</details>

**Q16. Thiết kế API xuất báo cáo bất đồng bộ sao cho không mất job và không có job kẹt mãi ở PENDING.**
<details><summary>Đáp án</summary>

`POST` nhận `Idempotency-Key`, trong một transaction ghi job PENDING và bản ghi outbox (hoặc dùng DB queue), trả `202` + `Location`. Worker cập nhật RUNNING kèm heartbeat, SUCCEEDED với link kết quả (lưu S3, link có hạn) hoặc FAILED. Client poll với `Retry-After`, hoặc nhận webhook/SSE.

Chống kẹt: sweeper định kỳ (chạy một instance nhờ ShedLock) đẩy lại job PENDING quá X phút, xử lý RUNNING mất heartbeat, đánh dấu EXPIRED khi quá hạn tuyệt đối; consumer DLQ cập nhật job thành FAILED; metric tuổi job cũ nhất có cảnh báo. Worker idempotent theo jobId vì sweeper có thể đẩy trùng. Xem Phần 10.

Điểm cộng: nêu dọn dẹp kết quả cũ và giới hạn số job đang chạy mỗi người dùng/tenant.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **"Kafka là message queue, dùng cho mọi thứ."**
   - (a) Sai: dùng Kafka consumer group cho job có thời gian xử lý từ 10 ms đến vài phút.
   - (b) Vì sao sai: Kafka là event log; một partition một consumer và offset commit "tới N" gây HOL, job dài còn gây rebalance.
   - (c) Đúng: phân biệt sự kiện và việc cần làm; job dao động dùng work queue, Share Group, hoặc lớp xử lý song song có theo dõi offset.

2. **"Lag cao thì tăng partition."**
   - (a) Sai: tăng từ 6 lên 60 partition và coi như xong.
   - (b) Vì sao sai: HOL chỉ nhỏ đi chứ không hết; partition tốn tài nguyên, không giảm lại được, đổi mapping key.
   - (c) Đúng: đo lag theo partition và thời gian xử lý; tách job chậm, xử lý song song trong partition, hoặc đổi công nghệ.

3. **"Xử lý async trong listener là nhanh."**
   - (a) Sai: `CompletableFuture.runAsync(...)` trong `@KafkaListener` rồi return.
   - (b) Vì sao sai: offset được commit trước khi job xong, crash là mất job; không có backpressure.
   - (c) Đúng: theo dõi offset đang xử lý, commit offset liên tục đã xong, pause/resume, worker idempotent.

4. **"Prefetch càng cao càng nhanh."**
   - (a) Sai: để prefetch 250 mặc định cho job 10 giây đến 5 phút.
   - (b) Vì sao sai: message bị giữ trong buffer của consumer đang bận, consumer khác rảnh mà không lấy được: HOL phía client.
   - (c) Đúng: prefetch 1 cho job dài/dao động, prefetch cao chỉ cho job ngắn đều.

5. **"Đặt visibility timeout 12 giờ cho chắc."**
   - (a) Sai: mọi job SQS đều dùng visibility 12 giờ.
   - (b) Vì sao sai: worker chết thì job phải chờ 12 giờ mới được thử lại.
   - (c) Đúng: timeout vừa phải + `ChangeMessageVisibility` định kỳ như heartbeat; job trên 12 giờ dùng workflow engine.

6. **"Virtual thread giải quyết hết vấn đề chậm."**
   - (a) Sai: chuyển lane single-writer sang virtual thread và nghĩ HOL biến mất.
   - (b) Vì sao sai: virtual thread làm thread rẻ hơn, không làm lane tuần tự thành song song; task chậm vẫn chặn lane.
   - (c) Đúng: đưa I/O ra khỏi lane, tăng số lane, timeout, giám sát từng lane.

7. **"Có DLQ là xong."**
   - (a) Sai: cấu hình DLQ nhưng không cảnh báo, không ai xem.
   - (b) Vì sao sai: mỗi message trong DLQ là một nghiệp vụ chưa hoàn thành; người dùng thấy job kẹt mãi.
   - (c) Đúng: cảnh báo khi DLQ có message, cập nhật trạng thái job thành FAILED, công cụ redrive sau khi sửa.

8. **"Exactly-once nên worker không cần idempotent."**
   - (a) Sai: tin vào FIFO dedup của SQS hay exactly-once của Kafka mà bỏ chống trùng.
   - (b) Vì sao sai: worker chết sau khi làm xong nhưng trước khi ack, job vẫn chạy lại; dedup của SQS FIFO chỉ chống gửi trùng trong 5 phút, không chống xử lý lại.
   - (c) Đúng: worker idempotent theo jobId, ghi "đã xử lý" cùng transaction với tác động nghiệp vụ.

9. **"Giữ transaction DB mở suốt lúc chạy job cho an toàn."**
   - (a) Sai: `SELECT ... FOR UPDATE SKIP LOCKED` rồi chạy job 3 phút trong cùng transaction.
   - (b) Vì sao sai: giữ connection và lock lâu, cạn connection pool, bloat bảng, worker chết thì rollback nhưng tác động bên ngoài đã xảy ra.
   - (c) Đúng: transaction ngắn để claim + lease, chạy job ngoài transaction, reaper thu hồi lease hết hạn.

10. **"Nối các queue là đủ cho quy trình nhiều ngày."**
    - (a) Sai: 5 queue nối nhau, trạng thái rải rác, job định kỳ quét timeout.
    - (b) Vì sao sai: logic điều phối phân tán, khó biết đang ở bước nào, message mất giữa hai bước làm quy trình kẹt mãi.
    - (c) Đúng: workflow engine với durable execution, timer bền vững, retry và timeout từng bước.

11. **Follow-up: "Share Group có giữ thứ tự không?"**
    - (a) Sai: "Có, vì vẫn là partition của Kafka."
    - (b) Vì sao sai: record trong share group được giao và giao lại độc lập cho nhiều consumer, không có đảm bảo thứ tự.
    - (c) Đúng: không giữ thứ tự; cần thứ tự theo key thì dùng consumer group + xử lý song song theo key, hoặc SQS FIFO / Service Bus session.

12. **Follow-up: "Parallel Consumer commit offset thế nào mà không mất message?"**
    - (a) Sai: "Nó commit offset lớn nhất đã xử lý."
    - (b) Vì sao sai: commit vượt qua record chưa xong sẽ làm mất record đó khi crash.
    - (c) Đúng: commit offset liên tục nhỏ nhất chưa xong, và mã hóa danh sách offset phía sau đã xong vào metadata của commit để restart chỉ xử lý lại những gì thật sự chưa xong.

13. **Follow-up: "Vậy DoorDash bỏ RabbitMQ sang Kafka là RabbitMQ kém?"**
    - (a) Sai: "Đúng, Kafka luôn tốt hơn RabbitMQ."
    - (b) Vì sao sai: lý do của DoorDash là độ ổn định vận hành ở quy mô của họ; họ phải tự xây lớp xử lý task trên Kafka và chấp nhận các trade-off của nó.
    - (c) Đúng: "Mỗi lựa chọn là đánh đổi; Kafka đổi ack từng message lấy khả năng mở rộng, nên dùng Kafka cho task phải có lớp chống HOL và retry."

---

## Bài tập thực hành

1. **Tái hiện HOL trên Kafka**: chạy Kafka bằng Docker (KRaft), topic 3 partition. Producer gửi 50 job/giây, 1/1000 job sleep 30 giây. Consumer Spring Kafka thường. Vẽ lag theo partition (dùng `kafka-consumer-groups.sh --describe` mỗi 5 giây) và histogram latency end-to-end. So sánh với số liệu Phần 2.3.
2. **Tự viết consumer song song**: cài đặt `PartitionTracker` + lane theo key + pause/resume như Phần 4.2. Kiểm chứng: (a) job 30 giây không chặn job khác key; (b) kill -9 consumer giữa chừng, restart, không mất job nào (đếm bằng bảng `processed_jobs`).
3. **Share Group**: dựng Kafka 4.2+, viết consumer với `KafkaShareConsumer` ở chế độ explicit. Chạy 5 consumer trên topic 1 partition, xác nhận cả 5 cùng nhận việc. Thử `RELEASE` và `REJECT`, quan sát delivery count; thử job dài hơn lock duration và dùng `RENEW`.
4. **RabbitMQ prefetch**: quorum queue có `deliveryLimit(5)` + DLX. Chạy 4 consumer với prefetch 250 rồi prefetch 1 trên tập job có vài job chậm; đo thời gian hoàn thành toàn bộ và thời gian chờ của job nhanh.
5. **DB queue**: bảng `jobs` như Phần 7.2 trên PostgreSQL, 5 worker cùng chạy `claim()`. Kiểm chứng không job nào bị nhận hai lần, kill một worker và xác nhận reaper trả job về READY sau khi lease hết hạn.
6. **Temporal**: chạy Temporal dev server (`temporal server start-dev`), cài đặt workflow video ở Phần 8.4 với activity giả lập. Kill worker giữa lúc transcode, restart, xác nhận activity chạy tiếp từ heartbeat cuối và bước download không chạy lại. Gửi signal duyệt, rồi thử để timer 7 ngày (rút ngắn còn 1 phút) hết hạn.
7. **API bất đồng bộ**: viết `POST /reports` trả 202 + Location, `GET /reports/jobs/{id}`, sweeper với ShedLock. Cố ý làm mất message (tắt worker, xóa message trong queue) và xác nhận sweeper đưa job về đúng trạng thái.

---

## Tài liệu tham khảo

- KIP-932: Queues for Kafka: https://cwiki.apache.org/confluence/display/KAFKA/KIP-932%3A+Queues+for+Kafka
- Apache Kafka 4.2.0 Release Announcement (Share Groups production-ready): https://kafka.apache.org/blog/2026/02/17/apache-kafka-4.2.0-release-announcement/
- Spring for Apache Kafka: Kafka Queues (Share Consumer): https://docs.spring.io/spring-kafka/reference/kafka/kafka-queues.html
- Spring for Apache Kafka: Manually committing offsets out of order (`asyncAcks`): https://docs.spring.io/spring-kafka/reference/kafka/receiving-messages/ooo-commits.html
- Confluent: Share Consumers: https://docs.confluent.io/platform/current/clients/share-consumers.html
- Confluent Parallel Consumer (GitHub): https://github.com/confluentinc/parallel-consumer
- Confluent blog: Introducing the Confluent Parallel Consumer: https://www.confluent.io/blog/introducing-confluent-parallel-message-processing-client/
- Uber Engineering: Enabling Seamless Kafka Async Queuing with Consumer Proxy (2021): https://www.uber.com/blog/kafka-async-queuing-with-consumer-proxy/
- Uber Engineering: Introducing uForwarder (2026): https://www.uber.com/blog/introducing-ufowarder/
- DoorDash Engineering: Eliminating Task Processing Outages by Replacing RabbitMQ with Apache Kafka Without Downtime (2020): https://doordash.engineering/2020/09/03/eliminating-task-processing-outages-with-kafka/ (bản lưu: https://careersatdoordash.com/?p=2222)
- DoorDash & Confluent, slide Kafka Summit "Using Kafka to Replace RabbitMQ and Eliminate Task Processing Outages": https://www.slideshare.net/slideshow/doordash-using-kafka-to-replace-rabbitmq-and-eliminate-task-processing-outages/240237983
- RabbitMQ: Consumer Acknowledgements and Publisher Confirms: https://www.rabbitmq.com/docs/confirms
- RabbitMQ: Quorum Queues: https://www.rabbitmq.com/docs/quorum-queues
- RabbitMQ: Configurable Limits and Timeouts (consumer_timeout, delivery limit): https://www.rabbitmq.com/docs/limits
- RabbitMQ Tutorial 2: Work Queues (fair dispatch): https://www.rabbitmq.com/tutorials/tutorial-two-java
- Amazon SQS: Visibility timeout: https://docs.aws.amazon.com/AWSSimpleQueueService/latest/SQSDeveloperGuide/sqs-visibility-timeout.html
- Amazon SQS: FIFO queues và message group ID: https://docs.aws.amazon.com/AWSSimpleQueueService/latest/SQSDeveloperGuide/sqs-fifo-queues.html
- Amazon SQS: Dead-letter queues: https://docs.aws.amazon.com/AWSSimpleQueueService/latest/SQSDeveloperGuide/sqs-dead-letter-queues.html
- Spring Cloud AWS (SQS): https://docs.awspring.io/spring-cloud-aws/docs/current/reference/html/index.html
- Redis Streams: https://redis.io/docs/latest/develop/data-types/streams/
- PostgreSQL `SELECT ... FOR UPDATE SKIP LOCKED`: https://www.postgresql.org/docs/current/sql-select.html#SQL-FOR-UPDATE-SHARE
- JobRunr: https://www.jobrunr.io/
- db-scheduler: https://github.com/kagkarlsson/db-scheduler
- Quartz Scheduler (clustering): https://www.quartz-scheduler.org/documentation/
- Temporal Java SDK developer guide: https://docs.temporal.io/develop/java
- Netflix Tech Blog: How Temporal Powers Reliable Cloud Operations at Netflix: https://netflixtechblog.com/how-temporal-powers-reliable-cloud-operations-at-netflix-73c69ccb5953
- How Stripe uses Temporal: https://temporal.io/stripe
- Temporal case study: Coinbase: https://temporal.io/in-use/coinbase
- AWS Step Functions: https://docs.aws.amazon.com/step-functions/latest/dg/welcome.html
- Azure Architecture Center: Asynchronous Request-Reply pattern: https://learn.microsoft.com/en-us/azure/architecture/patterns/async-request-reply
- Azure Architecture Center: Claim-Check pattern: https://learn.microsoft.com/en-us/azure/architecture/patterns/claim-check
- GitHub Blog: Introducing Resque (2009): https://github.blog/2009-11-03-introducing-resque/
- Shopify job-iteration: https://github.com/Shopify/job-iteration
- Martin Fowler: The LMAX Architecture: https://martinfowler.com/articles/lmax.html
- Bucket4j: https://bucket4j.com/
