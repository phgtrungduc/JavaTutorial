# 15.2. Outbox, Inbox và CDC nâng cao

> Mức độ ưu tiên: ⭐⭐⭐ (vòng senior gần như chắc chắn hỏi khi CV có chữ Kafka/microservices) — Thời gian ôn đề xuất: 7–8 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Ôn nhanh và bài toán dual-write](#phần-1-ôn-nhanh-và-bài-toán-dual-write)
- [Phần 2: Polling publisher chuẩn production](#phần-2-polling-publisher-chuẩn-production)
- [Phần 3: CDC và log-tailing với Debezium](#phần-3-cdc-và-log-tailing-với-debezium)
- [Phần 4: Inbox pattern nâng cao](#phần-4-inbox-pattern-nâng-cao)
- [Phần 5: Effectively-once bằng cách lưu offset cùng transaction](#phần-5-effectively-once-bằng-cách-lưu-offset-cùng-transaction)
- [Phần 6: Ghép Outbox với Inbox và pattern listen to yourself](#phần-6-ghép-outbox-với-inbox-và-pattern-listen-to-yourself)
- [Phần 7: Spring Modulith Event Publication Registry và thư viện outbox](#phần-7-spring-modulith-event-publication-registry-và-thư-viện-outbox)
- [Phần 8: Case study thực tế](#phần-8-case-study-thực-tế)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

File này giả định bạn đã đọc Phần 6 (Inbox cơ bản) và Phần 9 (Outbox cơ bản) của [09.02. Messaging & distributed transaction](../09-microservices/02-messaging-distributed-transaction.md). Sau khi học xong, bạn nên tự kiểm tra:

- [ ] Kể được ít nhất 4 cách "gửi event sau khi ghi DB" và chỉ ra chính xác thời điểm crash nào làm mỗi cách mất event hoặc sinh event ma, kể cả `@TransactionalEventListener(AFTER_COMMIT)` và Kafka transaction đồng bộ với DB transaction ("best effort 1PC").
- [ ] Viết được câu SQL `SELECT ... FOR UPDATE SKIP LOCKED` để nhiều instance relay chạy song song mà không gửi trùng, và giải thích vì sao nó vẫn có thể làm lệch thứ tự event của cùng một aggregate.
- [ ] Giải thích được vì sao relay đọc theo kiểu "lấy các dòng có `id > lastId`" có thể **bỏ sót vĩnh viễn** event khi các transaction commit không theo thứ tự id, và nêu 3 cách xử lý.
- [ ] Biết hai chiến lược dọn bảng outbox (DELETE sau khi gửi và partition theo ngày rồi DROP partition), và chi phí của mỗi chiến lược trên PostgreSQL.
- [ ] Giải thích được Debezium đọc WAL/binlog thế nào, Outbox Event Router SMT làm gì, và ba rủi ro vận hành: replication slot làm đầy đĩa, snapshot ban đầu, schema change.
- [ ] So sánh được polling publisher và CDC theo độ trễ, thứ tự, tải DB, độ phức tạp vận hành.
- [ ] Thiết kế được bảng inbox dùng làm hàng đợi nội bộ, xử lý được message trùng và message đến sai thứ tự (version per aggregate).
- [ ] Giải thích và code được kỹ thuật "lưu offset consumer vào cùng transaction DB với kết quả" bằng `ConsumerSeekAware`, kể cả biến thể write-behind ghi theo lô, và nêu đủ ba giới hạn của nó.
- [ ] Giải thích được vì sao Outbox + Inbox cho "exactly-once effect" giữa hai service, và khi nào nên dùng pattern "listen to yourself".
- [ ] Biết Spring Modulith Event Publication Registry hoạt động như một outbox thế nào, các trạng thái của publication, và cấu hình `completion-mode`.
- [ ] Kể được vài case study có thật (Debezium, Shopify, Zalando, Netflix DBLog, Airbnb SpinalTap, LinkedIn Databus) và rút ra bài học từ chúng.

---

## Phần 1: Ôn nhanh và bài toán dual-write

### 1.1. Ôn nhanh trong 30 giây

Ở file 09.02 ta đã thấy: khi một service vừa phải ghi database vừa phải gửi message lên broker (Kafka, RabbitMQ), ta đang ghi vào **hai hệ thống độc lập** mà không có transaction chung. Hiện tượng này gọi là **dual-write** (ghi kép). Giải pháp chuẩn là **Transactional Outbox**: ghi event vào một bảng `outbox` trong cùng transaction với dữ liệu nghiệp vụ, rồi một tiến trình **relay** chuyển các dòng outbox sang broker. Phía nhận dùng **Inbox** (bảng lưu id các message đã xử lý) để chống trùng.

Nếu chỉ dừng ở đó, bạn trả lời được câu hỏi mức trung cấp. Ở vòng senior, interviewer sẽ đào tiếp: "Relay của anh chạy mấy instance? Hai instance có gửi trùng không? Thứ tự event có giữ được không? Bảng outbox sau một năm to bao nhiêu? Debezium chết thì sao?". File này trả lời từng câu đó.

### 1.2. Bài toán: một hệ thống thanh toán ghi DB và gửi Kafka

Hãy tưởng tượng một payment service xử lý khoảng 2.000 giao dịch mỗi giây vào giờ cao điểm. Mỗi giao dịch thành công cần: (1) ghi bảng `payment` với trạng thái `SUCCEEDED`, (2) gửi event `PaymentSucceeded` lên Kafka để order service chuyển đơn sang "đã thanh toán", notification service gửi email, và accounting service ghi sổ.

Một ngày có khoảng 100 triệu giao dịch. Nếu cách làm có tỷ lệ lỗi chỉ 0,001%, đó vẫn là 1.000 giao dịch mỗi ngày bị lệch giữa payment và order. Khách đã bị trừ tiền mà đơn vẫn "chờ thanh toán", và bộ phận chăm sóc khách hàng sẽ ngập ticket. Vì vậy "hiếm khi lỗi" là không đủ; ta cần cách làm **đúng về mặt cấu trúc**.

### 1.3. Bốn cách làm ngây thơ và chính xác chúng hỏng ở đâu

**Cách A: ghi DB rồi gửi Kafka trong cùng method `@Transactional`.**

```java
@Transactional
public void complete(Payment p) {
    paymentRepo.save(p.succeed());                               // (1) ghi DB, CHƯA commit
    kafkaTemplate.send("payments", p.id(), toEvent(p)).join();   // (2) gửi Kafka, ĐÃ gửi thật
}                                                                // (3) commit DB khi method kết thúc
```

Điểm mấu chốt cần nhìn ra: bước (2) đã đưa message lên Kafka **trước** khi DB commit ở bước (3). Nếu bước (3) thất bại (vi phạm constraint lúc flush, deadlock, DB failover, timeout), DB rollback nhưng message đã nằm trên Kafka. Order service nhận `PaymentSucceeded` cho một payment **không tồn tại**. Đây là **event ma** (ghost event). Ngoài ra, giữ transaction DB mở trong lúc chờ Kafka trả lời làm connection bị chiếm lâu; khi Kafka chậm 5 giây, connection pool cạn và cả service đứng.

**Cách B: gửi Kafka trước rồi mới ghi DB.**

Đảo thứ tự không giải quyết gì, chỉ đổi loại lỗi. Gửi Kafka thành công, sau đó ghi DB lỗi thì vẫn là event ma. Ghi DB xong mà service crash trước khi gửi thì không có gì khác Cách A.

**Cách C: `@TransactionalEventListener(phase = AFTER_COMMIT)`.**

```java
@Transactional
public void complete(Payment p) {
    paymentRepo.save(p.succeed());
    events.publishEvent(new PaymentSucceeded(p.id()));   // chỉ đăng ký, chưa gửi
}

@Component
class PaymentEventForwarder {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    void on(PaymentSucceeded e) {
        kafkaTemplate.send("payments", e.paymentId(), e);  // chạy SAU khi DB commit
    }
}
```

Cách này tốt hơn: event chỉ được gửi khi DB đã commit, nên **không còn event ma**. Nhưng hãy nhìn khoảng thời gian giữa "commit xong" và "Kafka xác nhận đã nhận". Trong khoảng đó có thể xảy ra: pod bị Kubernetes kill khi deploy, JVM bị OOM, Kafka đang bầu leader mới và `send` hết retry, hoặc đơn giản là `send` bất đồng bộ trả về lỗi mà không ai xử lý. Mọi trường hợp đều cho cùng kết quả: payment đã `SUCCEEDED` trong DB nhưng **không ai biết**. Event bị mất, và không có gì trong hệ thống ghi lại rằng nó cần được gửi lại. Thêm một điểm dễ quên: exception ném ra trong listener AFTER_COMMIT **không** làm rollback gì cả (transaction đã commit) và mặc định chỉ được log lại.

**Cách D: Kafka transaction đồng bộ với DB transaction ("best effort 1PC").**

Spring Kafka cho phép một method vừa có transaction DB vừa có transaction Kafka (producer có `transactional.id`). Khi method kết thúc, Spring commit lần lượt hai transaction. Kỹ thuật này được Dave Syer gọi là **Best Efforts 1PC** trong bài viết nổi tiếng "Distributed transactions in Spring, with and without XA": thay vì 2PC thật, ta commit hai tài nguyên liên tiếp và chấp nhận một cửa sổ rủi ro nhỏ giữa hai lần commit.

```
Thứ tự: commit DB trước, Kafka sau           Thứ tự: commit Kafka trước, DB sau
──────────────────────────────────           ──────────────────────────────────
DB COMMIT        ✓                           Kafka COMMIT     ✓ (consumer read_committed thấy)
  💥 crash / Kafka lỗi ở đây                    💥 crash / DB lỗi ở đây
Kafka COMMIT     ✗ → transaction bị abort    DB COMMIT        ✗ → rollback
Kết quả: DB có payment, Kafka không có event  Kết quả: event ma
```

Dù chọn thứ tự nào, cửa sổ giữa hai lần commit vẫn tồn tại. "Best effort" nghĩa đúng là: **thường đúng, nhưng không đảm bảo**. Kafka transaction chỉ đảm bảo nguyên tử **bên trong Kafka** (đọc từ topic A, ghi topic B và commit offset trong cùng một transaction). Nó không biến DB và Kafka thành một khối nguyên tử. (Có một đề xuất KIP-939 để Kafka tham gia 2PC với tài nguyên ngoài, nhưng 2PC luôn kéo theo việc hai hệ thống phải cùng sống thì mới ghi được, tức giảm availability, nên đó không phải lý do để bỏ outbox.)

### 1.4. Giải pháp: chỉ có một nguồn sự thật, mọi thứ khác là "chép lại"

Mẫu số chung của cả bốn cách hỏng: chúng cố gắng **ghi hai nơi**. Giải pháp dứt điểm là chỉ ghi **một nơi** (database) trong một transaction ACID, rồi để một cơ chế khác "chép" từ DB sang broker, một cơ chế có khả năng **thử lại cho tới khi thành công** vì dữ liệu cần gửi đã được lưu bền.

Hình dung đời thường: thay vì vừa ký hợp đồng vừa chạy ra bưu điện gửi thư (và có thể ngã giữa đường), bạn bỏ lá thư vào khay "thư đi" ngay trên bàn làm việc trong lúc ký hợp đồng. Hợp đồng và lá thư cùng nằm trên bàn, hoặc cùng bị xé nếu hủy hợp đồng. Anh bưu tá (relay) đi qua mỗi ngày lấy thư trong khay; nếu hôm nay anh ốm, mai anh lấy, thư không mất.

Có hai cách để "chép" từ DB sang broker, và mỗi cách là một phần lớn của file này:

1. **Polling publisher** (Phần 2): ứng dụng định kỳ query bảng outbox.
2. **Log-tailing / CDC** (Phần 3): đọc transaction log của DB (WAL, binlog).

Cả hai đều cho **at-least-once** (ít nhất một lần): event chắc chắn tới, nhưng có thể tới **hơn một lần**. Vì vậy phía nhận phải chống trùng (Phần 4, 5).

### 1.5. Trade-off

Outbox không miễn phí: mỗi giao dịch thêm một lệnh INSERT (và về sau DELETE hoặc UPDATE), thêm độ trễ từ vài chục mili giây tới vài giây, và thêm một thành phần phải vận hành (relay). Với một hệ thống nhỏ, nơi mất một email thông báo cũng chẳng sao, `@TransactionalEventListener(AFTER_COMMIT)` kèm một job đối soát định kỳ có thể là đủ. Outbox đáng tiền khi event mang **ý nghĩa nghiệp vụ** (tiền, kho, trạng thái đơn) và mất một event là sai dữ liệu.

### 1.6. Ai đang dùng

Pattern này được Chris Richardson đặt tên trên microservices.io ("Transactional outbox"), được Debezium phổ biến cho thế giới Java qua bài blog năm 2019 của Gunnar Morling, và có sẵn trong các framework như MassTransit, NServiceBus (.NET), Spring Modulith (Java). Các case study cụ thể ở Phần 8.

> **Khi phỏng vấn, trả lời gọn như sau:** "Ghi DB và gửi Kafka là dual-write vào hai hệ thống không có transaction chung. Gửi trong transaction thì sinh event ma khi DB rollback; dùng `@TransactionalEventListener(AFTER_COMMIT)` thì hết event ma nhưng vẫn mất event nếu crash ngay sau commit; đồng bộ Kafka transaction với DB transaction chỉ là best effort 1PC, vẫn có cửa sổ giữa hai lần commit. Cách đúng là chỉ ghi vào DB, event nằm trong bảng outbox cùng transaction, rồi relay bằng polling hoặc CDC đẩy sang broker với at-least-once. Phía nhận bắt buộc idempotent."

---

## Phần 2: Polling publisher chuẩn production

### 2.1. Bài toán: relay chạy trên 4 pod

Payment service ở Phần 1 chạy 4 pod để chịu tải. Bạn viết một `@Scheduled` poller đọc bảng outbox. Ngay lập tức có ba câu hỏi:

1. Cả 4 pod đều chạy job này. Làm sao để hai pod không lấy cùng một dòng và gửi trùng?
2. Bảng outbox nhận 2.000 dòng mỗi giây, tức khoảng 170 triệu dòng mỗi ngày. Sau một tuần bảng có hơn một tỷ dòng nếu không dọn. Dọn thế nào mà không làm DB "nghẹt"?
3. Thứ tự: event `PaymentAuthorized` rồi `PaymentCaptured` của cùng một payment có thể bị gửi ngược không?

### 2.2. Cách làm ngây thơ và vì sao hỏng

**Ngây thơ 1: mọi pod cùng `SELECT ... WHERE sent = false`.** Pod 1 và pod 2 đọc cùng lúc, cùng thấy 100 dòng chưa gửi, cùng gửi. Mỗi event lên Kafka hai lần. Phía nhận có idempotent thì không sai, nhưng tải gấp đôi và vô nghĩa.

**Ngây thơ 2: chỉ cho một pod chạy bằng ShedLock.** Đúng, nhưng throughput relay bị giới hạn bởi một pod, và trong lúc pod đó deploy lại thì không ai gửi. Với 2.000 event/giây gửi tuần tự từng cái `.join()`, một pod không theo kịp.

**Ngây thơ 3: nhớ "lastId đã gửi" rồi lấy `WHERE id > :lastId`.** Cách này giống cách đọc một log, rất hấp dẫn vì không phải UPDATE dòng nào. Nhưng nó có một lỗi **mất event vĩnh viễn** cực khó phát hiện, xem 2.4.

### 2.3. `FOR UPDATE SKIP LOCKED`: nhiều relay song song không giẫm chân nhau

**Row lock** (khóa dòng) là cơ chế DB dùng để không cho hai transaction cùng sửa một dòng. `SELECT ... FOR UPDATE` nghĩa là "đọc các dòng này và khóa chúng lại cho tôi tới khi tôi commit". Bình thường, transaction thứ hai gặp dòng đã bị khóa sẽ **đứng chờ**. Thêm `SKIP LOCKED` thì nó **bỏ qua** những dòng đang bị khóa và lấy những dòng khác. PostgreSQL (từ 9.5), MySQL 8.0, Oracle đều hỗ trợ.

Hình dung một quầy thu ngân có 4 nhân viên và một chồng hồ sơ. Không có SKIP LOCKED: cả 4 người cùng với lấy tờ trên cùng, ba người phải đứng chờ. Có SKIP LOCKED: người thứ hai thấy tờ trên cùng đã có người cầm thì lấy tờ tiếp theo.

```
Relay pod 1                          DB (outbox)                     Relay pod 2
───────────                          ───────────                     ───────────
BEGIN
SELECT ... LIMIT 100
FOR UPDATE SKIP LOCKED  ───────────▶ khóa dòng 1..100
                                                                     BEGIN
                                     dòng 1..100 đang khóa → bỏ qua ◀ SELECT ... LIMIT 100
                                     khóa dòng 101..200                FOR UPDATE SKIP LOCKED
gửi 100 event lên Kafka                                              gửi 100 event lên Kafka
UPDATE sent_at = now()                                               UPDATE sent_at = now()
COMMIT  (nhả khóa 1..100)                                            COMMIT
```

Bảng outbox và index cho cách làm này (PostgreSQL):

```sql
CREATE TABLE outbox (
    id             BIGSERIAL    PRIMARY KEY,
    event_id       UUID         NOT NULL UNIQUE,  -- id phía nhận dùng để chống trùng
    aggregate_type VARCHAR(64)  NOT NULL,         -- "Payment" → chọn topic
    aggregate_id   VARCHAR(64)  NOT NULL,         -- dùng làm Kafka key
    event_type     VARCHAR(128) NOT NULL,         -- "PaymentSucceeded"
    payload        JSONB        NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    sent_at        TIMESTAMPTZ                     -- NULL = chưa gửi
);

-- Partial index: chỉ chứa các dòng CHƯA gửi. Bảng có 1 tỷ dòng nhưng index này
-- chỉ có vài nghìn dòng, nên query của relay luôn nhanh.
CREATE INDEX idx_outbox_unsent ON outbox (id) WHERE sent_at IS NULL;
```

**Partial index** (index một phần) là index chỉ chứa những dòng thỏa điều kiện `WHERE`. Đây là chi tiết quan trọng nhất về hiệu năng: nếu không có nó, câu `WHERE sent_at IS NULL ORDER BY id` phải quét qua hàng trăm triệu dòng đã gửi.

Relay viết bằng `JdbcTemplate` và `TransactionTemplate` (không dùng JPA để tránh chi phí persistence context cho một job thuần I/O):

```java
@Component
public class OutboxRelay {

    private static final String CLAIM_SQL = """
        SELECT id, event_id, aggregate_type, aggregate_id, event_type, payload
        FROM outbox
        WHERE sent_at IS NULL
        ORDER BY id
        LIMIT ?
        FOR UPDATE SKIP LOCKED
        """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final KafkaTemplate<String, String> kafka;

    public OutboxRelay(JdbcTemplate jdbc, TransactionTemplate tx, KafkaTemplate<String, String> kafka) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.kafka = kafka;
    }

    @Scheduled(fixedDelay = 200)   // chạy trên MỌI pod, không cần ShedLock
    public void relay() {
        int sent;
        do {
            sent = tx.execute(status -> publishBatch(500));
        } while (sent == 500);     // còn nhiều thì chạy tiếp ngay, không chờ 200ms
    }

    private int publishBatch(int limit) {
        List<OutboxRow> rows = jdbc.query(CLAIM_SQL, OutboxRow.MAPPER, limit);
        if (rows.isEmpty()) return 0;

        // Gửi bất đồng bộ cả lô để tận dụng batching của Kafka producer,
        // rồi chờ TẤT CẢ được broker xác nhận (acks=all) trước khi đánh dấu.
        List<CompletableFuture<?>> futures = rows.stream()
            .map(r -> kafka.send(topicOf(r), r.aggregateId(), r.payload())
                           .thenApply(res -> r))          // key = aggregateId → giữ thứ tự
            .map(f -> (CompletableFuture<?>) f)
            .toList();
        CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new))
                         .orTimeout(10, TimeUnit.SECONDS)
                         .join();   // lỗi → exception → rollback → khóa được nhả, lô sau gửi lại

        jdbc.batchUpdate("UPDATE outbox SET sent_at = now() WHERE id = ?",
            rows, rows.size(), (ps, r) -> ps.setLong(1, r.id()));
        return rows.size();
    }

    private String topicOf(OutboxRow r) {
        return r.aggregateType().toLowerCase() + ".events";
    }
}
```

Hãy đi qua các kịch bản lỗi để thấy vì sao nó là at-least-once:
- **Kafka lỗi giữa lô**: `join()` ném exception, `TransactionTemplate` rollback, `sent_at` vẫn NULL, khóa được nhả. Lần chạy sau lấy lại đúng những dòng đó. Những event trong lô đã lên Kafka trước khi lỗi sẽ bị gửi lại, tức **trùng**.
- **Pod crash sau khi Kafka xác nhận nhưng trước COMMIT**: DB tự rollback khi connection đứt, dòng vẫn chưa gửi, sẽ bị gửi lại. Lại **trùng**.
- **Không bao giờ mất**: dòng chỉ được đánh dấu khi broker đã xác nhận.

> ⚠️ Transaction ở đây được giữ mở trong lúc chờ Kafka (tối đa 10 giây). Với lô nhỏ và Kafka khỏe thì chỉ vài chục mili giây, chấp nhận được. Nếu muốn tách hẳn, dùng kiểu **lease** (thuê): transaction 1 chỉ UPDATE `locked_by = :pod, locked_until = now() + 30s` cho một lô rồi commit; gửi Kafka ngoài transaction; transaction 2 đánh dấu `sent_at`. Dòng có `locked_until` đã hết hạn được pod khác nhặt lại. Phức tạp hơn nhưng không giữ connection.

Cấu hình producer cũng là một phần của tính đúng đắn:

```yaml
spring:
  kafka:
    producer:
      acks: all                     # chỉ coi là gửi xong khi mọi replica trong ISR đã ghi
      properties:
        enable.idempotence: true    # mặc định true từ Kafka 3.0; chống trùng/đảo khi producer retry
        max.in.flight.requests.per.connection: 5   # <= 5 thì idempotent producer vẫn giữ thứ tự
        linger.ms: 5                # gom batch để tăng throughput
```

### 2.4. Lỗ hổng thứ tự commit: vì sao `id > lastId` làm mất event

Đây là câu hỏi phân loại ứng viên senior. Điều cần hiểu: **sequence (hoặc auto-increment) được cấp lúc INSERT, không phải lúc COMMIT**. Hai transaction chạy song song có thể commit theo thứ tự ngược với thứ tự id.

```
Thời gian   Transaction T1                Transaction T2                Relay (đọc id > lastId)
─────────   ──────────────                ──────────────                ───────────────────────
t1          INSERT outbox → id = 101
t2                                        INSERT outbox → id = 102
t3                                        COMMIT
t4                                                                      SELECT id > 100
                                                                        → chỉ thấy 102 (101 chưa commit)
                                                                        gửi 102, lastId = 102
t5          COMMIT (T1 chậm vì làm nhiều
            việc / bị GC pause)
t6                                                                      SELECT id > 102 → không có gì
                                                                        ⇒ id 101 KHÔNG BAO GIỜ được gửi
```

Lỗi này không xuất hiện khi test trên máy dev (chỉ một transaction mỗi lần). Nó xuất hiện dưới tải cao, với tần suất thấp, và không để lại log nào. Lý do Debezium (Phần 3) không bị lỗi này: nó đọc WAL theo **thứ tự commit**, không theo id.

Ba cách xử lý, từ đơn giản tới tinh vi:

**Cách 1: dùng cờ trạng thái thay vì watermark.** Đây là cách ở 2.3: relay lấy mọi dòng `sent_at IS NULL`, không quan tâm id lớn hay nhỏ. Dòng 101 commit muộn thì lượt poll sau vẫn thấy nó vì nó vẫn chưa được đánh dấu. Không bao giờ mất. Cái giá: mỗi dòng bị UPDATE một lần (tạo dead tuple trong PostgreSQL), và thứ tự **giữa các aggregate khác nhau** không được giữ (thường không cần).

**Cách 2: chỉ đọc những dòng "đủ cũ".** Thêm điều kiện `created_at < now() - interval '2 seconds'` với giả định không transaction nào kéo dài quá 2 giây. Đây là **heuristic** (phỏng đoán), không phải đảm bảo: một transaction bị GC pause 3 giây vẫn có thể bị bỏ sót. Chỉ dùng khi bắt buộc phải đọc kiểu watermark và có thêm job đối soát.

**Cách 3 (PostgreSQL): lọc theo transaction id.** PostgreSQL cho mỗi transaction một id (`xid8`, từ PG 13). Hàm `pg_snapshot_xmin(pg_current_snapshot())` trả về id của transaction **cũ nhất còn đang chạy**; mọi transaction có id nhỏ hơn giá trị đó chắc chắn đã kết thúc (commit hoặc rollback). Lưu id transaction vào mỗi dòng outbox và chỉ đọc những dòng có id transaction nhỏ hơn giá trị đó, ta có một watermark an toàn:

```sql
ALTER TABLE outbox ADD COLUMN tx_id xid8 NOT NULL DEFAULT pg_current_xact_id();

-- Chỉ đọc những dòng mà transaction ghi ra chúng chắc chắn đã kết thúc.
-- Dòng 101 ở ví dụ trên có tx_id của T1; khi T1 còn chạy thì xmin <= tx_id(T1),
-- nên mọi dòng có tx_id >= xmin (kể cả 102) bị hoãn tới khi T1 xong.
SELECT * FROM outbox
WHERE id > :lastId
  AND tx_id < pg_snapshot_xmin(pg_current_snapshot())
ORDER BY id;
```

Cách này phức tạp và gắn chặt với PostgreSQL; một transaction dài (ví dụ một báo cáo chạy 10 phút trên cùng DB) sẽ chặn relay. Trong thực tế, nếu cần watermark đúng tuyệt đối, đa số đội chọn CDC luôn.

### 2.5. Giữ thứ tự theo aggregate

**Aggregate** (khái niệm từ DDD) là một cụm dữ liệu được thay đổi như một khối, ví dụ một `Payment` cùng các dòng chi tiết của nó. Thứ tự quan trọng gần như luôn là thứ tự **trong cùng một aggregate**: `PaymentAuthorized` phải tới trước `PaymentCaptured` của cùng payment. Thứ tự giữa payment A và payment B thì hiếm khi quan trọng.

Thứ tự được giữ qua ba chặng, và **chặng nào hỏng thì cả chuỗi hỏng**:

1. **Trong DB**: hai event của cùng payment phải có id tăng dần theo thứ tự commit. Điều này tự đúng nếu mọi transaction thay đổi payment đều khóa dòng payment (UPDATE dòng đó hoặc optimistic lock bằng `@Version`): transaction thứ hai phải chờ transaction thứ nhất commit mới INSERT được outbox, nên id của nó chắc chắn lớn hơn.
2. **Trong relay**: event cũ phải được gửi trước event mới.
3. **Trong Kafka**: dùng `aggregateId` làm **partition key**. Kafka chỉ đảm bảo thứ tự trong một partition, và cùng key luôn vào cùng partition.

Chặng 2 là chỗ SKIP LOCKED gây rắc rối. Pod 1 khóa lô có `P1-Authorized` (id 101), pod 2 bỏ qua lô đó và lấy lô sau có `P1-Captured` (id 650). Pod 2 gửi nhanh hơn, Kafka nhận `Captured` trước `Authorized`. Hai cách sửa:

**Cách a: chỉ lấy event cũ nhất chưa gửi của mỗi aggregate.**

```sql
SELECT o.* FROM outbox o
WHERE o.sent_at IS NULL
  AND NOT EXISTS (                       -- không còn event CŨ HƠN chưa gửi của cùng aggregate
      SELECT 1 FROM outbox older
      WHERE older.aggregate_id = o.aggregate_id
        AND older.sent_at IS NULL
        AND older.id < o.id)
ORDER BY o.id
LIMIT 500
FOR UPDATE SKIP LOCKED;
```

Nếu pod 1 đang giữ `P1-Authorized`, dòng đó vẫn `sent_at IS NULL`, nên pod 2 thấy `P1-Captured` còn "đàn anh" chưa gửi và bỏ qua. Cần thêm index `(aggregate_id, id) WHERE sent_at IS NULL`. Nhược điểm: mỗi lô chỉ gửi được một event cho mỗi aggregate, nên một aggregate "nóng" có hàng nghìn event sẽ đi chậm.

**Cách b: chia việc theo hash.** Mỗi pod chỉ xử lý những aggregate có `hash(aggregate_id) % N = k`. Pod k xử lý tuần tự nên giữ thứ tự. Đây cũng chính là cách Kafka chia partition. Khó ở chỗ phải phân công k cho từng pod và chia lại khi scale; có thể mượn Kafka làm việc đó (đặt N "slot", mỗi slot do một pod giữ qua lock).

Nếu hệ thống không có nhu cầu throughput quá lớn, phương án thực dụng nhất thường là: **một relay chủ động (leader qua ShedLock), gửi theo lô bất đồng bộ**. Một pod gửi theo lô 500 event dễ dàng đạt hàng nghìn event/giây, và thứ tự được giữ tự nhiên.

### 2.6. Dọn bảng outbox

**Cách 1: DELETE sau khi gửi** (thay cho UPDATE `sent_at`). Đơn giản, bảng luôn nhỏ. Nhưng trong PostgreSQL, DELETE không giải phóng chỗ ngay mà để lại **dead tuple** (bản ghi "chết" chờ dọn). Với 2.000 dòng/giây bị INSERT rồi DELETE, **autovacuum** (tiến trình dọn dead tuple chạy nền) phải làm việc liên tục; nếu nó không theo kịp, bảng và index **phình** (bloat) và query của relay chậm dần. Cần tinh chỉnh autovacuum riêng cho bảng outbox (ví dụ `autovacuum_vacuum_scale_factor` thấp). Ngoài ra bạn mất lịch sử event để debug.

**Cách 2: partition theo ngày và DROP partition.** **Partitioning** là chia một bảng logic thành nhiều bảng vật lý con theo một khóa, ở đây là `created_at`. Xóa một partition cũ là thao tác metadata gần như tức thời, không tạo dead tuple.

```sql
CREATE TABLE outbox (
    id          BIGSERIAL,
    event_id    UUID        NOT NULL,
    aggregate_id VARCHAR(64) NOT NULL,
    -- ... các cột khác
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    sent_at     TIMESTAMPTZ,
    PRIMARY KEY (id, created_at)          -- PG bắt buộc PK chứa khóa partition
) PARTITION BY RANGE (created_at);

CREATE TABLE outbox_2026_12_09 PARTITION OF outbox
    FOR VALUES FROM ('2026-12-09') TO ('2026-12-10');

-- Job hằng ngày: chỉ drop khi partition không còn dòng chưa gửi
-- SELECT count(*) FROM outbox_2026_12_02 WHERE sent_at IS NULL;  -- phải = 0
-- ALTER TABLE outbox DETACH PARTITION outbox_2026_12_02;
-- DROP TABLE outbox_2026_12_02;
```

Lưu ý: partition phải được **tạo trước** (job tạo partition cho 7 ngày tới, hoặc dùng extension `pg_partman`); quên tạo thì INSERT lỗi và **cả nghiệp vụ** ngừng. Và luôn kiểm tra còn dòng chưa gửi trước khi drop, vì nếu relay bị kẹt vài ngày, drop partition chính là xóa event chưa gửi.

### 2.7. Chi phí polling và cách giảm

Mỗi pod poll 5 lần/giây là 20 query/giây ngay cả khi không có event nào. Với partial index thì mỗi query rẻ, nên phần lớn hệ thống chấp nhận được. Một số cách tối ưu:
- **Backoff thích ứng**: lô đầy thì chạy tiếp ngay, lô rỗng thì giãn chu kỳ ra (200ms → 1s).
- **Đánh thức bằng `LISTEN/NOTIFY`** của PostgreSQL: transaction nghiệp vụ gọi `NOTIFY outbox` (thông báo chỉ được gửi khi transaction commit), relay `LISTEN` và chạy ngay; vẫn giữ poll chậm làm lưới an toàn vì NOTIFY không bền.

### 2.8. Trade-off và ai đang dùng

Polling publisher là lựa chọn mặc định hợp lý: không thêm hạ tầng, dễ debug bằng SQL, chạy trên mọi DB. Giới hạn của nó là độ trễ (bằng chu kỳ poll), tải lên DB chính, và những cái bẫy về thứ tự ở trên. Kỹ thuật `FOR UPDATE SKIP LOCKED` làm hàng đợi trên PostgreSQL được dùng rộng rãi trong các thư viện job queue như Oban (Elixir) hay pg-boss (Node.js); outbox của Spring Modulith, MassTransit, NServiceBus đều là polling trên bảng DB.

> **Khi phỏng vấn, trả lời gọn như sau:** "Relay polling của tôi chạy trên mọi pod, mỗi pod lấy lô bằng `SELECT ... WHERE sent_at IS NULL ORDER BY id LIMIT n FOR UPDATE SKIP LOCKED` trên partial index, gửi bất đồng bộ cả lô với `acks=all` và idempotent producer, chờ xác nhận rồi mới đánh dấu, nên at-least-once. Tôi không đọc kiểu `id > lastId` vì sequence cấp lúc insert chứ không phải lúc commit, transaction id nhỏ commit muộn sẽ bị bỏ sót vĩnh viễn. Để giữ thứ tự theo aggregate tôi dùng `aggregateId` làm Kafka key và chỉ lấy event cũ nhất chưa gửi của mỗi aggregate, hoặc đơn giản dùng một relay leader. Bảng outbox tôi partition theo ngày và drop partition cũ sau khi kiểm tra không còn dòng chưa gửi."

---

## Phần 3: CDC và log-tailing với Debezium

### 3.1. Bài toán: polling đã tới giới hạn

Hệ thống ở Phần 2 tăng lên 20.000 event/giây vào cao điểm. Relay polling bắt đầu gây ra: CPU DB tăng 15% chỉ vì query outbox và autovacuum; độ trễ p99 từ lúc commit tới lúc event lên Kafka là 1,5 giây; và đội phải tự viết logic thứ tự, cleanup, lease. Câu hỏi: có cách nào lấy thay đổi từ DB **mà không phải query DB**?

### 3.2. Ý tưởng: database vốn đã có một "cuốn sổ" ghi mọi thay đổi theo thứ tự commit

Mọi DB quan hệ nghiêm túc đều ghi lại mọi thay đổi vào một **transaction log** trước khi áp dụng vào file dữ liệu, để phục hồi sau crash và để replicate sang máy replica:
- PostgreSQL gọi là **WAL** (Write-Ahead Log). Để bên ngoài đọc được WAL dưới dạng "dòng X của bảng Y được INSERT với giá trị Z", PostgreSQL cung cấp **logical decoding** (giải mã logic) qua một **output plugin**, mặc định trong Debezium là `pgoutput` có sẵn từ PG 10.
- MySQL gọi là **binlog** (binary log); phải bật `binlog_format=ROW` để log chứa giá trị từng dòng thay vì câu SQL.

**CDC** (Change Data Capture) là kỹ thuật biến các thay đổi đó thành một dòng sự kiện. **Log-tailing** là CDC kiểu "đọc đuôi log", giống lệnh `tail -f`. Ưu điểm cốt lõi: log được ghi theo **đúng thứ tự commit**, và chỉ chứa các transaction **đã commit** khi được giải mã. Lỗ hổng thứ tự ở 2.4 biến mất.

**Debezium** là nền tảng CDC mã nguồn mở (do Red Hat khởi xướng), thường chạy như một **connector** trong **Kafka Connect** (framework của Kafka để chạy các tiến trình chép dữ liệu vào/ra Kafka). Nó cũng có dạng Debezium Server (đẩy sang Kinesis, Pub/Sub, Redis...) và Debezium Engine (nhúng vào ứng dụng Java).

### 3.3. Cơ chế với PostgreSQL, từng bước

```
Payment Service          PostgreSQL                         Debezium (Kafka Connect)          Kafka
───────────────          ──────────                         ────────────────────────          ─────
BEGIN
INSERT payment
INSERT outbox  ───────▶  ghi WAL (LSN 0/1A2B...)
COMMIT                   ghi commit record vào WAL
                         replication slot "debezium"
                         giữ vị trí đã đọc (confirmed LSN)
                                     │  logical decoding (pgoutput)
                                     └────────────────────▶ nhận change event: outbox INSERT
                                                            Outbox Event Router SMT:
                                                              topic  = theo aggregatetype
                                                              key    = aggregateid
                                                              value  = payload
                                                            ──────────────────────────────────▶ payment.events
                                                            sau khi Kafka xác nhận, báo lại
                         ◀──────────────────────────────────  LSN đã xử lý → slot tiến lên
```

Thuật ngữ cần biết:
- **LSN** (Log Sequence Number): vị trí trong WAL, giống "số trang" của cuốn sổ.
- **Replication slot**: một "dấu trang" bền mà PostgreSQL giữ cho một consumer. PostgreSQL cam kết **không xóa** phần WAL mà consumer chưa xác nhận đã đọc. Nhờ đó Debezium chết rồi sống lại vẫn đọc tiếp được từ chỗ cũ, không mất thay đổi nào.
- **Publication**: danh sách bảng mà `pgoutput` sẽ xuất thay đổi.

Vì Debezium gửi lên Kafka rồi mới báo LSN, nếu nó crash giữa hai bước thì khi khởi động lại sẽ đọc lại và gửi lại một số event: lại là **at-least-once**. (Từ Debezium 2.x, một số connector hỗ trợ exactly-once khi chạy trên Kafka Connect có bật exactly-once source support, nhưng hãy coi đó là tối ưu, không phải lý do để bỏ idempotent ở consumer.)

### 3.4. Outbox Event Router SMT

**SMT** (Single Message Transform) là một bước biến đổi nhẹ trên từng message trong Kafka Connect. Nếu không có nó, Debezium sẽ phát ra event "thô" mô tả thay đổi dòng (`before`, `after`, `op`, `source`...) lên topic tên kiểu `dbserver.public.outbox`. Consumer phải tự bóc payload ra. **Outbox Event Router** (`io.debezium.transforms.outbox.EventRouter`) làm việc đó giúp: đọc các cột của dòng outbox và tạo ra một message "sạch".

Bảng outbox theo quy ước mặc định của Debezium:

```sql
CREATE TABLE outbox (
    id            UUID         PRIMARY KEY,   -- thành event id (header "id")
    aggregatetype VARCHAR(255) NOT NULL,      -- dùng để chọn topic
    aggregateid   VARCHAR(255) NOT NULL,      -- thành Kafka key
    type          VARCHAR(255) NOT NULL,      -- loại event
    payload       JSONB                       -- thành Kafka value
);
```

Cấu hình connector (gửi lên REST API của Kafka Connect):

```json
{
  "name": "payment-outbox-connector",
  "config": {
    "connector.class": "io.debezium.connector.postgresql.PostgresConnector",
    "database.hostname": "payment-db",
    "database.port": "5432",
    "database.user": "debezium",
    "database.password": "${file:/secrets/db.properties:password}",
    "database.dbname": "payment",
    "topic.prefix": "payment",
    "plugin.name": "pgoutput",
    "slot.name": "debezium_payment",
    "publication.name": "dbz_payment_outbox",
    "table.include.list": "public.outbox",

    "heartbeat.interval.ms": "10000",
    "heartbeat.action.query": "UPDATE debezium_heartbeat SET ts = now()",

    "transforms": "outbox",
    "transforms.outbox.type": "io.debezium.transforms.outbox.EventRouter",
    "transforms.outbox.route.by.field": "aggregatetype",
    "transforms.outbox.route.topic.replacement": "${routedByValue}.events",
    "transforms.outbox.table.field.event.key": "aggregateid",
    "transforms.outbox.table.fields.additional.placement": "type:header:eventType",
    "transforms.outbox.table.expand.json.payload": "true"
  }
}
```

Với dòng có `aggregatetype = 'payment'`, message sẽ vào topic `payment.events`, key là `aggregateid`, value là `payload`, header `eventType` mang giá trị cột `type`.

Một mẹo nổi tiếng từ chính bài blog Debezium: vì Debezium đọc **log** chứ không đọc **bảng**, ứng dụng có thể INSERT rồi DELETE dòng outbox **ngay trong cùng transaction**. Log vẫn có bản ghi INSERT (Event Router bỏ qua DELETE), còn bảng luôn rỗng, không bao giờ phải dọn. Trên PostgreSQL còn có cách gọn hơn: hàm `pg_logical_emit_message()` ghi một message thẳng vào WAL mà không cần bảng nào, và Debezium có thể bắt được các message này. Gunnar Morling khuyến nghị cách "chỉ ghi log" này trong bài "Revisiting the Outbox Pattern" (2024).

Code ứng dụng gần như không đổi so với outbox polling, chỉ là không có relay:

```java
@Service
public class PaymentService {
    private final PaymentRepository payments;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public PaymentService(PaymentRepository payments, JdbcTemplate jdbc, ObjectMapper mapper) {
        this.payments = payments; this.jdbc = jdbc; this.mapper = mapper;
    }

    @Transactional
    public void complete(UUID paymentId) throws JsonProcessingException {
        Payment p = payments.findById(paymentId).orElseThrow();
        p.succeed();                                       // JPA dirty checking sẽ UPDATE payment

        UUID eventId = UUID.randomUUID();
        String payload = mapper.writeValueAsString(new PaymentSucceeded(eventId, p.getId(), p.getAmount()));
        jdbc.update("""
            INSERT INTO outbox (id, aggregatetype, aggregateid, type, payload)
            VALUES (?, 'payment', ?, 'PaymentSucceeded', ?::jsonb)
            """, eventId, p.getId().toString(), payload);
        // Tùy chọn: xóa ngay trong cùng transaction, WAL vẫn giữ bản ghi INSERT
        jdbc.update("DELETE FROM outbox WHERE id = ?", eventId);
    }
}
```

### 3.5. Rủi ro vận hành: ba thứ làm bạn thức dậy lúc 3 giờ sáng

**Rủi ro 1: replication slot giữ WAL làm đầy đĩa.** Đây là sự cố CDC kinh điển nhất. Replication slot cam kết không xóa WAL chưa được đọc. Khi connector chết (lỗi cấu hình, Kafka Connect bị tắt khi nâng cấp, ai đó xóa connector nhưng quên xóa slot), PostgreSQL tiếp tục **tích WAL vô hạn**. Một DB ghi 50 GB WAL mỗi ngày sẽ đầy đĩa trong vài ngày, và khi đĩa đầy thì **database chính ngừng nhận ghi**, nghĩa là CDC, vốn chỉ là thành phần phụ, đánh sập nghiệp vụ.

Một biến thể tinh vi: connector vẫn sống nhưng bảng outbox nằm trong một DB ít thay đổi, trong khi các DB khác trên cùng server ghi nhiều. Slot không có gì để xác nhận nên không tiến lên, WAL vẫn tích. `heartbeat.interval.ms` kèm `heartbeat.action.query` (ghi một dòng vào bảng heartbeat định kỳ) giải quyết việc này.

Phòng thủ:
- Giám sát độ trễ của slot: `SELECT slot_name, active, pg_size_pretty(pg_wal_lsn_diff(pg_current_wal_lsn(), confirmed_flush_lsn)) FROM pg_replication_slots;`. Cảnh báo khi vượt vài GB hoặc khi `active = false`.
- Đặt trần bằng `max_slot_wal_keep_size` (PG 13+): vượt trần thì PostgreSQL **vô hiệu hóa slot** thay vì đầy đĩa. Đổi lại, connector mất vị trí và phải snapshot lại, nên đây là lựa chọn "mất CDC còn hơn mất DB".
- Quy trình: xóa connector thì phải xóa slot (`pg_drop_replication_slot`).

Với MySQL thì ngược lại: binlog bị xóa theo thời gian giữ (`binlog_expire_logs_seconds`) bất kể connector đã đọc hay chưa. Connector chết lâu hơn thời gian giữ thì **mất vị trí**, phải snapshot lại.

**Rủi ro 2: snapshot ban đầu.** Khi connector khởi động lần đầu, WAL chỉ chứa thay đổi gần đây, không chứa dữ liệu đã có. Debezium mặc định (`snapshot.mode=initial`) chụp toàn bộ bảng trước rồi mới đọc log. Với bảng nghiệp vụ hàng trăm GB, việc này mất hàng giờ, tạo tải lớn và (tùy DB, tùy chế độ) có thể giữ lock. Với outbox thì thường không cần snapshot (event cũ đã được gửi bằng cách khác hoặc không cần), nên cấu hình chế độ chỉ chụp schema, không chụp dữ liệu (tên giá trị cụ thể khác nhau giữa các phiên bản Debezium, hãy tra tài liệu phiên bản bạn dùng). Khi cần chụp lại dữ liệu mà không dừng luồng log, Debezium có **incremental snapshot** kích hoạt qua bảng signal, dựa trên thuật toán watermark của Netflix DBLog (Phần 8).

**Rủi ro 3: schema change.** CDC trên bảng nghiệp vụ biến schema nội bộ thành hợp đồng công khai: đổi tên cột `amount` thành `amount_minor` là mọi consumer vỡ. Đây là lý do nên CDC **bảng outbox** (payload do bạn thiết kế, có version) chứ không CDC thẳng bảng nghiệp vụ. Ngay cả với outbox, thay đổi payload cần quy tắc tương thích (chỉ thêm field optional) và tốt nhất có Schema Registry kiểm soát.

Ngoài ra: Debezium cần user có quyền replication, phải bật `wal_level=logical` (cần restart PostgreSQL), và trên một số dịch vụ DB managed, failover sang replica có thể làm mất slot (PG 17 mới hỗ trợ đồng bộ slot sang standby), sau failover phải kiểm tra lại connector.

### 3.6. So sánh polling và CDC

Tóm tắt sau khi đã hiểu cơ chế của cả hai:

| Tiêu chí | Polling publisher | CDC (Debezium) |
|---|---|---|
| Độ trễ | Bằng chu kỳ poll, thường 100ms tới vài giây | Thường dưới 1 giây |
| Thứ tự | Phải tự xử lý (lỗ hổng commit order, SKIP LOCKED) | Đúng thứ tự commit, tự nhiên |
| Tải lên DB | Query lặp lại, UPDATE/DELETE, autovacuum | Đọc log, rất nhẹ cho bảng |
| Dọn bảng | Phải tự làm (DELETE hoặc partition) | INSERT+DELETE cùng transaction, hoặc `pg_logical_emit_message` |
| Hạ tầng thêm | Không | Kafka Connect, connector, giám sát slot |
| Rủi ro vận hành lớn nhất | Relay kẹt, bảng phình | Slot làm đầy đĩa DB, mất vị trí phải snapshot |
| Cần quyền DB đặc biệt | Không | Replication, `wal_level=logical` |
| Hợp với | Đội nhỏ, throughput vừa, DB managed hạn chế | Throughput cao, đã có Kafka Connect, nhiều service cùng cần |

### 3.7. Ai đang dùng

Debezium được dùng rộng rãi; Shopify công khai kiến trúc CDC dựa trên Debezium đọc binlog từ từng shard MySQL (Phần 8). Trước Debezium, các công ty lớn tự xây CDC: LinkedIn với Databus, Airbnb với SpinalTap, Netflix với DBLog.

> **Khi phỏng vấn, trả lời gọn như sau:** "CDC đọc transaction log của DB, WAL qua logical decoding của PostgreSQL hoặc binlog dạng ROW của MySQL, nên event đi đúng thứ tự commit và không phải query DB. Với outbox, tôi dùng Debezium kèm Outbox Event Router SMT để định tuyến theo `aggregatetype`, lấy `aggregateid` làm key và `payload` làm value; bảng outbox có thể INSERT rồi DELETE ngay trong cùng transaction nên không phải dọn. Rủi ro lớn nhất là replication slot giữ WAL khi connector chết làm đầy đĩa DB chính, nên tôi giám sát lag của slot, bật heartbeat và đặt `max_slot_wal_keep_size`. Ngoài ra phải tính snapshot ban đầu và không CDC thẳng bảng nghiệp vụ để schema nội bộ không thành hợp đồng."

---

## Phần 4: Inbox pattern nâng cao

### 4.1. Bài toán: một ledger service nhận event từ nhiều nguồn

Một ledger service (sổ cái) nhận `PaymentSucceeded`, `RefundIssued`, `ChargebackReceived` từ ba service khác nhau. Mỗi event dẫn tới việc ghi bút toán. Yêu cầu: mỗi event ghi bút toán **đúng một lần**; event có thể tới trùng (outbox là at-least-once); `RefundIssued` của một payment có thể tới **trước** `PaymentSucceeded` (hai topic khác nhau, không có thứ tự chung); và xử lý mỗi event mất 50–200ms vì phải gọi tính phí, đôi khi lâu hơn `max.poll.interval.ms`.

### 4.2. Cách làm ngây thơ và vì sao hỏng

**Ngây thơ 1: kiểm tra "đã có bút toán cho payment này chưa".** Dùng business key làm khóa chống trùng chỉ đúng khi mỗi business key sinh đúng một event. Một payment có thể có nhiều refund một phần, và kiểm tra theo `paymentId` sẽ bỏ nhầm refund thứ hai.

**Ngây thơ 2: dedup bằng cache Redis với TTL 1 giờ.** Ghi vào Redis và ghi bút toán vào DB là hai hệ thống; crash giữa hai bước thì hoặc mất xử lý, hoặc xử lý trùng. Đây chính là dual-write, chỉ ở phía nhận.

**Ngây thơ 3: xử lý ngay trong listener, lỗi thì để Kafka retry.** Một event lỗi chặn cả partition; xử lý lâu làm consumer bị đá khỏi group, gây rebalance, gây xử lý lại, gây chậm hơn, tạo vòng xoáy.

### 4.3. Giải pháp: inbox là "hộp thư đến" bền, cùng DB với nghiệp vụ

Phiên bản cơ bản (đã học ở 09.02 Phần 6) là bảng `processed_message` ghi `message_id` trong cùng transaction với nghiệp vụ. Phiên bản nâng cao tách thành **hai giai đoạn**:

```
Kafka ──▶ [Giai đoạn 1: Receiver]                       [Giai đoạn 2: Processor]
          @KafkaListener                                 @Scheduled worker (nhiều pod)
          INSERT INTO inbox (message_id, ...)            SELECT ... FROM inbox
            ON CONFLICT DO NOTHING                         WHERE status = 'PENDING'
          (trùng → bỏ qua, không lỗi)                      FOR UPDATE SKIP LOCKED
          commit DB → ack Kafka                          xử lý nghiệp vụ + UPDATE inbox
          (rất nhanh, vài ms)                              SET status = 'DONE'  (CÙNG transaction)
```

Giai đoạn 1 chỉ làm một việc rẻ: lưu nguyên message vào DB. Message id có ràng buộc unique, nên message trùng bị DB loại tự động. Commit DB xong mới ack Kafka; crash giữa hai bước thì Kafka giao lại, và lần INSERT thứ hai bị `ON CONFLICT DO NOTHING` bỏ qua. Không bao giờ mất, không bao giờ trùng **trong inbox**.

Giai đoạn 2 xử lý từ inbox như một **hàng đợi nội bộ** (internal queue), chính là kỹ thuật SKIP LOCKED ở Phần 2 nhưng theo chiều ngược lại. Vì cập nhật trạng thái inbox và ghi nghiệp vụ nằm trong **cùng một transaction**, mỗi message được áp dụng đúng một lần.

Lợi ích của việc tách: Kafka consumer không bao giờ bị chậm vì nghiệp vụ, nên không có rebalance do vượt `max.poll.interval.ms`; message lỗi được đánh dấu `FAILED` với số lần thử và thời điểm thử lại, không chặn partition; và bạn có thể xử lý lại bằng một câu UPDATE.

### 4.4. Xử lý message đến sai thứ tự

Có ba chiến lược, chọn tùy ngữ nghĩa nghiệp vụ.

**Chiến lược 1: bỏ qua bản cũ (last-writer-wins theo version).** Áp dụng khi event mang **trạng thái đầy đủ** (state transfer), ví dụ `CustomerUpdated` chứa toàn bộ thông tin khách hàng kèm `version`. Consumer lưu version đã áp dụng cho từng aggregate; event có version nhỏ hơn hoặc bằng thì bỏ qua vì đã có thông tin mới hơn.

```sql
-- Chỉ cập nhật khi version mới lớn hơn. Trả về 0 dòng nếu event cũ → bỏ qua.
UPDATE customer_view
SET name = :name, email = :email, version = :version
WHERE customer_id = :id AND version < :version;
```

**Chiến lược 2: buffer chờ đủ (sequence liên tục).** Áp dụng khi mỗi event là một **thay đổi** (delta) và phải áp dụng đủ, đúng thứ tự, ví dụ các bút toán của một tài khoản. Producer gán `sequence` tăng dần liên tục theo aggregate (1, 2, 3...). Consumer lưu `last_applied_seq` cho từng aggregate. Event có `seq = last + 1` thì áp dụng; `seq > last + 1` thì để lại trong inbox trạng thái `WAITING`; `seq <= last` thì là trùng. Sau khi áp dụng một event, worker kiểm tra xem event kế tiếp có đang chờ không.

**Chiến lược 3: chấp nhận và làm cho nghiệp vụ không phụ thuộc thứ tự.** `RefundIssued` tới trước `PaymentSucceeded`: thay vì từ chối, ledger tạo bản ghi payment ở trạng thái "chưa xác nhận" và ghi refund vào; khi `PaymentSucceeded` tới thì hoàn tất. Cách này phức tạp về nghiệp vụ nhưng không bao giờ bị kẹt.

Chiến lược 2 có một rủi ro phải nói ra khi phỏng vấn: nếu event `seq = 5` bị mất vĩnh viễn (lỗi ở producer), mọi event từ 6 trở đi của aggregate đó **kẹt mãi**. Cần cảnh báo khi một aggregate có event `WAITING` quá lâu, và một cơ chế để người vận hành can thiệp (yêu cầu gửi lại, hoặc bỏ qua có kiểm soát).

### 4.5. Code: inbox hai giai đoạn với sequence per aggregate

```sql
CREATE TABLE inbox (
    message_id     UUID         PRIMARY KEY,      -- eventId do producer sinh, chống trùng
    source         VARCHAR(64)  NOT NULL,
    aggregate_id   VARCHAR(64)  NOT NULL,
    seq            BIGINT       NOT NULL,         -- sequence per aggregate do producer gán
    type           VARCHAR(128) NOT NULL,
    payload        JSONB        NOT NULL,
    status         VARCHAR(16)  NOT NULL DEFAULT 'PENDING',  -- PENDING/DONE/FAILED
    attempts       INT          NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    received_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_inbox_ready ON inbox (aggregate_id, seq) WHERE status = 'PENDING';

CREATE TABLE aggregate_progress (
    aggregate_id     VARCHAR(64) PRIMARY KEY,
    last_applied_seq BIGINT      NOT NULL
);
```

Giai đoạn 1, receiver:

```java
@Component
public class LedgerInboxReceiver {
    private final JdbcTemplate jdbc;

    public LedgerInboxReceiver(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @KafkaListener(topics = {"payment.events", "refund.events"}, groupId = "ledger")
    @Transactional   // DB transaction; container ack offset SAU khi method trả về thành công
    public void receive(ConsumerRecord<String, String> rec,
                        @Header("eventId") String eventId,
                        @Header("seq") long seq,
                        @Header("eventType") String type) {
        int inserted = jdbc.update("""
            INSERT INTO inbox (message_id, source, aggregate_id, seq, type, payload)
            VALUES (?::uuid, ?, ?, ?, ?, ?::jsonb)
            ON CONFLICT (message_id) DO NOTHING
            """, eventId, rec.topic(), rec.key(), seq, type, rec.value());
        if (inserted == 0) {
            // trùng: đã nhận rồi, không làm gì, offset vẫn được commit bình thường
        }
    }
}
```

Giai đoạn 2, processor. Câu query chỉ lấy event **đúng lượt** của mỗi aggregate (`seq = last_applied_seq + 1`), nên tự nhiên vừa giữ thứ tự vừa để event "nhảy cóc" nằm chờ:

```java
@Component
public class LedgerInboxProcessor {

    // Chỉ TÌM ứng viên (không khóa). Khóa thật được lấy từng dòng trong handleOne.
    private static final String CANDIDATES_SQL = """
        SELECT i.message_id FROM inbox i
        LEFT JOIN aggregate_progress p ON p.aggregate_id = i.aggregate_id
        WHERE i.status = 'PENDING'
          AND i.next_attempt_at <= now()
          AND i.seq = COALESCE(p.last_applied_seq, 0) + 1     -- đúng lượt
        ORDER BY i.received_at
        LIMIT 100
        """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final LedgerService ledger;

    public LedgerInboxProcessor(JdbcTemplate jdbc, TransactionTemplate tx, LedgerService ledger) {
        this.jdbc = jdbc; this.tx = tx; this.ledger = ledger;
    }

    @Scheduled(fixedDelay = 100)
    public void process() {
        List<UUID> candidates = jdbc.queryForList(CANDIDATES_SQL, UUID.class);
        // Mỗi message xử lý trong transaction RIÊNG: một message lỗi không kéo cả lô rollback.
        for (UUID messageId : candidates) {
            try {
                tx.executeWithoutResult(s -> handleOne(messageId));
            } catch (Exception e) {
                markFailed(messageId, e);   // transaction riêng: tăng attempts, đặt next_attempt_at (backoff)
            }
        }
    }

    private void handleOne(UUID messageId) {
        // Khóa lại đúng dòng; nếu pod khác đã lấy thì bỏ qua
        List<InboxRow> rows = jdbc.query("""
            SELECT * FROM inbox WHERE message_id = ? AND status = 'PENDING'
            FOR UPDATE SKIP LOCKED
            """, InboxRow.MAPPER, messageId);
        if (rows.isEmpty()) return;
        InboxRow row = rows.get(0);

        ledger.apply(row);   // ghi bút toán — CÙNG transaction

        int advanced = jdbc.update("""
            INSERT INTO aggregate_progress (aggregate_id, last_applied_seq) VALUES (?, ?)
            ON CONFLICT (aggregate_id) DO UPDATE SET last_applied_seq = EXCLUDED.last_applied_seq
            WHERE aggregate_progress.last_applied_seq = EXCLUDED.last_applied_seq - 1
            """, row.aggregateId(), row.seq());
        if (advanced == 0) {
            // Không còn đúng lượt (worker khác đã đi trước) → rollback toàn bộ, kể cả bút toán
            throw new IllegalStateException("Out of turn: " + row.aggregateId() + "#" + row.seq());
        }
        jdbc.update("UPDATE inbox SET status = 'DONE' WHERE message_id = ?", messageId);
        // commit: bút toán + tiến độ + trạng thái inbox cùng thành công hoặc cùng rollback
    }
}
```

Đi qua kịch bản: aggregate `ACC-1` đã áp dụng tới seq 3. Inbox nhận seq 5 trước, rồi seq 4. Lượt poll đầu, query chỉ chọn những dòng có `seq = 4`; seq 5 không khớp nên nằm chờ. Khi seq 4 tới và được áp dụng, `last_applied_seq = 4`, lượt sau seq 5 khớp và được xử lý. Nếu seq 4 bị giao trùng, INSERT ở receiver bị bỏ qua. Nếu `ledger.apply` lỗi, mọi thay đổi rollback, dòng được đánh dấu FAILED với lịch thử lại, và các seq sau của **riêng** `ACC-1` chờ, các tài khoản khác vẫn chạy.

Mệnh đề `WHERE` trong `ON CONFLICT DO UPDATE` là lưới an toàn: tiến độ chỉ tăng đúng một bước. Nếu hai worker bằng cách nào đó cùng áp dụng cho một aggregate, một trong hai cập nhật 0 dòng, ném exception và rollback cả bút toán của nó. Lưu ý thêm: nếu `ledger.apply` lỗi vĩnh viễn (dữ liệu sai), dòng sẽ FAILED mãi và chặn aggregate đó; cần giới hạn số lần thử, chuyển sang trạng thái cần người xử lý và cảnh báo.

### 4.6. Trade-off và giới hạn

Inbox hai giai đoạn thêm một lần ghi DB cho mỗi message và thêm độ trễ của worker. Bảng inbox cũng phải dọn (partition theo ngày như outbox). Đổi lại, bạn có chống trùng tuyệt đối trong phạm vi DB, tách nhận và xử lý, retry có kiểm soát mà không chặn Kafka. Với consumer đơn giản (xử lý nhanh, không cần thứ tự giữa các topic), phiên bản cơ bản một giai đoạn ở 09.02 là đủ; đừng over-engineer.

Giới hạn cốt lõi: inbox chỉ bảo vệ những gì nằm **trong DB đó**. Nếu xử lý message bao gồm gọi API bên ngoài (gửi SMS, gọi cổng thanh toán), lời gọi đó không rollback được. Bạn cần idempotency key ở API đối tác hoặc đẩy lời gọi đó qua outbox.

### 4.7. Ai đang dùng

NServiceBus Outbox thực chất là một inbox + outbox: nó lưu id message đến để chống trùng và lưu message gửi đi trong cùng transaction. MassTransit có `InboxState` trong Transactional Outbox dùng Entity Framework. Phía Java, Spring Modulith (Phần 7) và Namastack Outbox tập trung vào phía gửi; phía nhận thường tự viết như trên.

> **Khi phỏng vấn, trả lời gọn như sau:** "Inbox nâng cao của tôi có hai giai đoạn: listener chỉ INSERT message vào bảng inbox với message id unique bằng `ON CONFLICT DO NOTHING`, commit rồi mới ack Kafka, nên trùng bị loại ở DB và consumer không bao giờ chậm. Worker riêng lấy message từ inbox bằng `FOR UPDATE SKIP LOCKED` và xử lý nghiệp vụ cùng transaction với việc đánh dấu DONE. Với sai thứ tự: event mang trạng thái đầy đủ thì bỏ bản có version cũ; event dạng delta thì gán sequence per aggregate, chỉ xử lý `seq = last + 1`, bản nhảy cóc nằm chờ, kèm cảnh báo khi chờ quá lâu vì một seq bị mất sẽ chặn cả aggregate. Lời gọi ra ngoài không nằm trong transaction nên vẫn cần idempotency key hoặc outbox."

---

## Phần 5: Effectively-once bằng cách lưu offset cùng transaction

### 5.1. Bài toán: hệ thống throughput cao giữ state trong RAM

Một hệ thống đặt lệnh chứng khoán có một service tính **số dư khả dụng** của từng tài khoản. Nó consume topic `order.events` với khoảng 50.000 event/giây vào phiên mở cửa (lệnh đặt, khớp một phần, hủy). Mỗi event thay đổi số dư của một tài khoản. Để trả lời truy vấn số dư trong vài micro giây, service giữ toàn bộ số dư **trong RAM** và chỉ ghi xuống DB để bền vững.

Nếu dùng inbox ở Phần 4 cho từng event: 50.000 INSERT inbox + 50.000 UPDATE số dư + 50.000 commit mỗi giây. DB không chịu nổi. Nếu dùng Kafka transaction (exactly-once của Kafka Streams), thì kết quả phải ghi ra **Kafka**, nhưng ở đây kết quả cần nằm trong DB quan hệ để các hệ thống khác truy vấn.

### 5.2. Cách làm ngây thơ và vì sao hỏng

**Ngây thơ 1: auto commit offset, ghi DB theo lô định kỳ.** Kafka tự commit offset mỗi 5 giây (`enable.auto.commit=true`), một thread khác flush số dư xuống DB mỗi giây. Hai mốc thời gian không liên quan nhau:
- Offset commit tới 1.000, DB chỉ mới flush tới event 800, crash. Khởi động lại, đọc DB (trạng thái sau event 800), Kafka cho đọc từ 1.001. **Mất** 200 event.
- DB flush tới 1.000, offset mới commit tới 800, crash. Khởi động lại, áp dụng lại 801–1.000 lên trạng thái đã chứa chúng. Số dư bị trừ **hai lần**.

**Ngây thơ 2: commit offset thủ công ngay sau khi flush DB.** Vẫn là hai hệ thống: crash giữa "flush DB xong" và "commit offset" thì xử lý trùng.

### 5.3. Giải pháp: offset là một phần của dữ liệu, lưu cùng transaction

Ý tưởng then chốt: thay vì để Kafka nhớ "tôi đã đọc tới đâu", hãy để **DB nhớ**, trong **cùng transaction** với kết quả xử lý. Khi đó "kết quả đã ghi" và "đã đọc tới đâu" luôn khớp nhau tuyệt đối, vì chúng commit cùng nhau hoặc rollback cùng nhau. Khi khởi động (hoặc khi được giao partition sau rebalance), consumer đọc offset từ DB và **seek** (nhảy) tới `offset đã lưu + 1`, bỏ qua offset Kafka đang giữ.

Đây không phải mẹo dân gian: tài liệu Javadoc của `KafkaConsumer` có hẳn một mục "Storing Offsets Outside Kafka" mô tả đúng kỹ thuật này. Kết quả đạt được thường gọi là **effectively-once**: mỗi event có thể được **đọc** nhiều lần, nhưng **ảnh hưởng** của nó lên DB chỉ xuất hiện đúng một lần.

```
Consumer                                  DB (một transaction)                 Kafka
────────                                  ────────────────────                 ─────
khởi động / được giao partition P0
SELECT next_offset FROM consumer_offset ─▶ next_offset = 1001
seek(P0, 1001) ─────────────────────────────────────────────────────────────▶ đọc từ 1001
xử lý 1001..1500 trong RAM
BEGIN
  UPDATE account_balance ... (500 thay đổi gom lại)
  UPDATE consumer_offset SET next_offset = 1501 WHERE topic/partition = P0
COMMIT  ──────────────────────────────────▶ cả hai cùng bền
💥 crash ở bất kỳ đâu
khởi động lại: đọc next_offset → 1501 (nếu đã COMMIT) hoặc 1001 (nếu chưa)
→ state trong DB luôn khớp đúng với offset đó, không mất, không trùng
```

Bảng lưu offset:

```sql
CREATE TABLE consumer_offset (
    consumer_group VARCHAR(128) NOT NULL,
    topic          VARCHAR(255) NOT NULL,
    partition_no   INT          NOT NULL,
    next_offset    BIGINT       NOT NULL,   -- offset tiếp theo cần đọc
    PRIMARY KEY (consumer_group, topic, partition_no)
);
```

### 5.4. Biến thể write-behind: gom thay đổi, ghi theo lô

**Write-behind** (ghi phía sau) là kiểu cache mà ứng dụng cập nhật RAM ngay, còn việc ghi xuống DB được gom lại và thực hiện sau theo lô. Kết hợp với offset trong DB:

1. Consumer đọc một loạt event, áp dụng vào state trong RAM, đánh dấu các tài khoản bị thay đổi là "dirty".
2. Mỗi 200ms (hoặc mỗi 5.000 event), mở **một** transaction: ghi số dư của mọi tài khoản dirty (một tài khoản bị 30 event thay đổi chỉ ghi một lần), và ghi `next_offset` cho mỗi partition. Commit.
3. 50.000 event/giây giờ chỉ còn 5 transaction/giây, mỗi transaction vài nghìn dòng `batchUpdate`.

Điều kiện quan trọng nhất: **offset được lưu phải là offset mà mọi event trước nó đều đã được phản ánh trong dữ liệu được lưu cùng lúc.** Nếu consumer xử lý tuần tự trên một thread thì tự nhiên đúng. Nhưng nếu bạn chia event ra nhiều worker thread (ví dụ theo `accountId % 8`) để tăng tốc, worker A có thể xong offset 1.005 trong khi worker B còn đang làm 1.003. Bạn chỉ được lưu `next_offset = 1003`, tức **dải offset liên tiếp** đã xong, không phải offset lớn nhất đã xong.

```java
/** Theo dõi dải offset liên tiếp đã xử lý xong của MỘT partition. */
final class ContiguousOffsetTracker {
    private long nextCommittable;                       // mọi offset < giá trị này đã xong
    private final TreeSet<Long> doneAhead = new TreeSet<>();  // các offset xong "vượt lên trước"

    ContiguousOffsetTracker(long startOffset) { this.nextCommittable = startOffset; }

    synchronized void markDone(long offset) {
        if (offset == nextCommittable) {
            nextCommittable++;
            // "kéo" dải liên tiếp đi tiếp nếu các offset kế đã xong từ trước
            while (doneAhead.remove(nextCommittable)) nextCommittable++;
        } else if (offset > nextCommittable) {
            doneAhead.add(offset);
        }
        // offset < nextCommittable: trùng, bỏ qua
    }

    synchronized long committable() { return nextCommittable; }
    synchronized int gapSize() { return doneAhead.size(); }  // dùng để giám sát
}
```

Ví dụ: bắt đầu từ 1.000. Xong 1.000 → committable 1.001. Xong 1.002, 1.003 → nằm trong `doneAhead`, committable vẫn 1.001. Xong 1.001 → committable nhảy lên 1.004. Nếu 1.001 không bao giờ xong (worker treo), committable **đứng yên** mãi: đây là giới hạn "offset không liên tục làm dừng commit" ở 5.6, và `gapSize()` tăng dần là tín hiệu để cảnh báo.

### 5.5. Code với Spring Kafka `ConsumerSeekAware` và JDBC

Ví dụ dưới đây xử lý tuần tự trên listener thread (đơn giản nhất và đủ cho đa số trường hợp, vì mỗi partition vốn đã được giao cho đúng một thread). `ConsumerSeekAware` là interface của Spring Kafka cho phép listener được báo khi nhận/mất partition và nhận một `ConsumerSeekCallback` để seek.

```java
@Component
public class BalanceProjector implements ConsumerSeekAware {

    private static final String GROUP = "balance-projector";
    private static final Duration FLUSH_INTERVAL = Duration.ofMillis(200);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    // State trong RAM. Giả định container concurrency = 1 (một listener thread) cho đơn giản;
    // nếu nhiều thread, phải tách state theo partition và đồng bộ hóa truy cập.
    private final Map<String, Long> balances = new HashMap<>();
    private final Set<String> dirty = new HashSet<>();
    private final Map<TopicPartition, Long> nextOffsets = new HashMap<>();
    private long lastFlushNanos = System.nanoTime();

    public BalanceProjector(JdbcTemplate jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc; this.tx = tx;
    }

    /** Được gọi khi container được giao partition (lúc khởi động và sau mỗi rebalance). */
    @Override
    public void onPartitionsAssigned(Map<TopicPartition, Long> assignments,
                                     ConsumerSeekCallback callback) {
        for (TopicPartition tp : assignments.keySet()) {
            Long saved = jdbc.query("""
                SELECT next_offset FROM consumer_offset
                WHERE consumer_group = ? AND topic = ? AND partition_no = ?
                """, rs -> rs.next() ? rs.getLong(1) : null, GROUP, tp.topic(), tp.partition());
            long start = saved != null ? saved : 0L;   // chưa có thì đọc từ đầu (hoặc theo chính sách)
            nextOffsets.put(tp, start);
            callback.seek(tp.topic(), tp.partition(), start);  // BỎ QUA offset Kafka đang giữ
        }
        // State trong RAM phải khớp với offset vừa seek: nạp lại từ DB
        // (thực tế chỉ nạp các tài khoản thuộc partition được giao).
        reloadBalancesFromDb(assignments.keySet());
    }

    /** Trước khi mất partition: flush nốt để consumer mới không phải xử lý lại nhiều. */
    @Override
    public void onPartitionsRevoked(Collection<TopicPartition> partitions) {
        flush();
        partitions.forEach(nextOffsets::remove);
        // Xóa state của các partition bị thu hồi khỏi RAM (bỏ qua chi tiết cho ngắn)
    }

    @KafkaListener(topics = "order.events", groupId = GROUP, batch = "true")
    public void onBatch(List<ConsumerRecord<String, String>> records) {
        for (ConsumerRecord<String, String> rec : records) {
            OrderEvent e = OrderEvent.parse(rec.value());
            balances.merge(e.accountId(), e.balanceDelta(), Long::sum);   // áp dụng trong RAM
            dirty.add(e.accountId());
            nextOffsets.put(new TopicPartition(rec.topic(), rec.partition()), rec.offset() + 1);
        }
        if (System.nanoTime() - lastFlushNanos >= FLUSH_INTERVAL.toNanos()) {
            flush();
        }
    }

    private void flush() {
        if (dirty.isEmpty()) return;
        List<String> accounts = List.copyOf(dirty);
        // MỘT transaction: số dư của mọi tài khoản dirty + offset của mọi partition
        tx.executeWithoutResult(s -> {
            jdbc.batchUpdate("""
                INSERT INTO account_balance (account_id, balance) VALUES (?, ?)
                ON CONFLICT (account_id) DO UPDATE SET balance = EXCLUDED.balance
                """, accounts, 1000, (ps, acc) -> {
                    ps.setString(1, acc);
                    ps.setLong(2, balances.get(acc));   // ghi giá trị TUYỆT ĐỐI, không phải delta
                });
            nextOffsets.forEach((tp, off) -> jdbc.update("""
                INSERT INTO consumer_offset (consumer_group, topic, partition_no, next_offset)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (consumer_group, topic, partition_no)
                DO UPDATE SET next_offset = EXCLUDED.next_offset
                """, GROUP, tp.topic(), tp.partition(), off));
        });
        // Chỉ xóa dirty khi commit thành công. Nếu tx ném exception, KHÔNG được nuốt nó:
        // để exception lan ra, container dừng/khởi động lại consumer, onPartitionsAssigned
        // nạp lại state + offset từ DB → quay về điểm nhất quán cuối cùng.
        dirty.clear();
        lastFlushNanos = System.nanoTime();
    }

    private void reloadBalancesFromDb(Collection<TopicPartition> partitions) {
        // SELECT account_id, balance FROM account_balance WHERE ... → balances.put(...)
    }
}
```

Một số điểm cần giải thích:

- **Ghi giá trị tuyệt đối, không ghi delta.** `balance = EXCLUDED.balance` thay vì `balance = balance + ?`. Nếu vì lý do nào đó một lô bị áp dụng lại, giá trị tuyệt đối vẫn đúng. Đây là một lớp phòng thủ thứ hai.
- **Offset Kafka thì sao?** Container vẫn có thể commit offset lên Kafka như bình thường; nó không ảnh hưởng tính đúng đắn vì ta luôn seek theo DB, nhưng giữ nó giúp các công cụ giám sát consumer lag (Burrow, Kafka UI) vẫn hiển thị đúng.
- **Lỗi khi flush.** Đây là chỗ nguy hiểm nhất (xem 5.6). Khi transaction lỗi, state trong RAM đã "đi trước" DB. Cách an toàn duy nhất là vứt state RAM và quay về điểm nhất quán trong DB, rồi đọc lại Kafka từ offset đã lưu.
- **Cấu hình container:** `ackMode` không quan trọng cho tính đúng đắn; `max.poll.records` nên đủ lớn (ví dụ 2.000) để batch listener hiệu quả.

Kỹ thuật này không bắt buộc phải dùng offset Kafka. Nếu nguồn dữ liệu có **sequence của riêng nó** (ví dụ feed từ sở giao dịch đánh số từng message, hoặc LSN của CDC), bạn lưu sequence nguồn đó vào DB theo cùng cách và khi khởi động yêu cầu nguồn phát lại từ sequence tiếp theo.

### 5.6. Ba giới hạn phải nói ra khi phỏng vấn

**Giới hạn 1: side effect ra ngoài không nằm trong transaction.** Transaction chỉ bao số dư và offset. Nếu xử lý một event còn phải **publish** `BalanceChanged` sang Kafka cho service khác, hoặc gọi API, những việc đó không rollback được. Crash sau khi publish nhưng trước khi flush: lần chạy lại sẽ publish lần nữa. Giải pháp: ghi các event đi ra vào **bảng outbox trong cùng transaction flush** (Phần 6), rồi relay gửi đi; phía nhận chống trùng. Nói cách khác, kỹ thuật này cho effectively-once **cho DB của bạn**, còn ranh giới ra ngoài vẫn là at-least-once.

**Giới hạn 2: lô lỗi bị bỏ qua âm thầm là mất dữ liệu.** Một lỗi rất dễ mắc khi viết write-behind:

```java
try {
    flush();
} catch (Exception e) {
    log.error("flush failed", e);   // ❌ nuốt lỗi, chạy tiếp
}
```

Lần flush sau thành công sẽ ghi `next_offset` mới, vượt qua những event của lô lỗi. Nếu lô lỗi chứa thay đổi của tài khoản không bị thay đổi lại trong lô sau, thay đổi đó **mất vĩnh viễn**, và offset đã đi qua nên không bao giờ được đọc lại. Quy tắc: lỗi flush phải dẫn tới **rewind** (nạp lại từ DB, seek lại) hoặc **dừng hẳn**, không bao giờ "log rồi chạy tiếp". Tương tự, một event không parse được (poison pill) phải được đưa vào bảng/ topic lỗi một cách **tường minh** (và offset của nó được tính là "đã xử lý"), không được âm thầm vứt.

**Giới hạn 3: offset không liên tục làm dừng commit.** Như ở 5.4, khi xử lý song song, một event treo (worker kẹt, gọi DB bị lock) giữ chặt dải liên tục. Các event sau vẫn được xử lý trong RAM nhưng không lưu được offset; nếu kẹt lâu, RAM chứa ngày càng nhiều thay đổi chưa bền, và một lần crash sẽ phải xử lý lại rất nhiều. Cần timeout cho từng event, giám sát `gapSize`, và cảnh báo khi offset đã lưu đứng yên trong khi Kafka vẫn có message mới.

Thêm hai giới hạn nhỏ hơn: state RAM phải nạp lại khi rebalance (khởi động chậm nếu state lớn), và mỗi partition chỉ được một thread xử lý tại một thời điểm, nên nếu có zombie consumer (consumer cũ chưa biết mình đã mất partition) cùng flush thì có thể ghi đè. Có thể chống bằng cách thêm điều kiện `WHERE next_offset <= ?` (không cho offset đi lùi) hoặc một cột generation/epoch.

### 5.7. Trade-off

So với inbox từng event: throughput cao hơn hàng chục lần, không có bảng dedup phình to (offset chính là dedup). Đổi lại: chỉ áp dụng khi đích là **một DB duy nhất** mà bạn kiểm soát, logic rebalance và recovery phức tạp, và debug khó hơn. So với Kafka Streams exactly-once: Kafka Streams lưu state trong RocksDB + changelog topic và commit offset bằng Kafka transaction, rất mạnh nếu đích là Kafka; kỹ thuật ở đây dành cho khi đích là DB quan hệ.

### 5.8. Ai đang dùng

Ý tưởng "lưu vị trí đọc cùng với kết quả" xuất hiện ở nhiều hệ thống nổi tiếng: Javadoc `KafkaConsumer` mô tả nó; Kafka Connect HDFS sink connector của Confluent đạt exactly-once bằng cách mã hóa offset vào chính tên file được ghi ra HDFS; Apache Flink lưu offset Kafka trong checkpoint cùng với state của job. Các hệ thống tài chính, trading xử lý dòng sự kiện có đánh số thường giữ state trong RAM và ghi bền theo lô kèm số thứ tự đã xử lý tới.

> **Khi phỏng vấn, trả lời gọn như sau:** "Khi đích là một DB quan hệ, tôi đạt effectively-once mà không cần Kafka transaction bằng cách lưu offset consumer vào bảng trong cùng transaction với kết quả xử lý. Khi được giao partition, `ConsumerSeekAware.onPartitionsAssigned` đọc offset từ DB và seek tới đó, nạp lại state, nên kết quả và vị trí đọc luôn khớp. Với throughput cao tôi giữ state trong RAM, gom thay đổi và ghi theo lô, chỉ lưu dải offset liên tiếp đã xử lý xong. Giới hạn: side effect ra ngoài không nằm trong transaction nên phải đi qua outbox; lỗi flush phải rewind chứ không được log rồi chạy tiếp vì sẽ mất dữ liệu; và một event treo làm offset đứng yên, phải giám sát."

---

## Phần 6: Ghép Outbox với Inbox và pattern listen to yourself

### 6.1. Bài toán: hai service, một luồng tiền

Order service đặt lệnh và cần payment service trừ tiền, rồi order service cập nhật trạng thái theo kết quả. Mạng có thể đứt bất kỳ lúc nào, mỗi service có thể crash bất kỳ lúc nào, Kafka giao at-least-once. Yêu cầu: tiền bị trừ **đúng một lần**, đơn hàng phản ánh đúng kết quả.

### 6.2. Vì sao từng mảnh riêng lẻ không đủ

Chỉ có outbox ở order service: event `OrderPlaced` chắc chắn tới payment service, nhưng có thể tới **hai lần**; không có inbox thì trừ tiền hai lần. Chỉ có inbox ở payment service: không trừ trùng, nhưng nếu order service gửi bằng cách dual-write, event có thể **không bao giờ tới**. Và nếu payment service sau khi trừ tiền gửi `PaymentCompleted` bằng dual-write thì đến lượt chiều về bị mất.

### 6.3. Giải pháp: mỗi ranh giới service có một cặp outbox–inbox

```
Order Service                     Kafka                  Payment Service
─────────────                     ─────                  ───────────────
TX1: INSERT order
     INSERT outbox(OrderPlaced)
relay ──────────────────────────▶ orders.events ───────▶ TX2: INSERT inbox(eventId)  ← trùng thì dừng
                                                              trừ tiền
                                                              INSERT outbox(PaymentCompleted)
                                  payments.events ◀─────── relay
TX3: INSERT inbox(eventId) ◀────────────────────────────
     UPDATE order SET status=PAID
```

Hãy đọc mỗi transaction như một "bước nguyên tử": TX2 chứa ba việc (đánh dấu đã nhận, trừ tiền, tạo event đi) và chúng cùng thành công hoặc cùng thất bại. Không có thời điểm nào crash mà để lại trạng thái "đã trừ tiền nhưng chưa có event báo lại". Kafka vẫn giao trùng, relay vẫn gửi trùng, nhưng **hiệu ứng** lên dữ liệu của mỗi service chỉ xảy ra một lần. Đây là **exactly-once effect** (hiệu ứng đúng một lần) xây trên nền **at-least-once delivery + idempotent processing**. Câu nói hay dùng: "exactly-once delivery là bất khả, exactly-once processing là do bạn thiết kế".

Code payment service, gộp inbox và outbox trong một transaction:

```java
@Component
public class OrderPlacedHandler {
    private final InboxRepository inbox;      // tryInsert dùng ON CONFLICT DO NOTHING
    private final AccountService accounts;
    private final OutboxWriter outbox;

    public OrderPlacedHandler(InboxRepository inbox, AccountService accounts, OutboxWriter outbox) {
        this.inbox = inbox; this.accounts = accounts; this.outbox = outbox;
    }

    @KafkaListener(topics = "orders.events", groupId = "payment-service")
    @Transactional
    public void on(OrderPlaced e) {
        if (inbox.tryInsert("payment-service", e.eventId()) == 0) return;   // đã xử lý

        PaymentResult r = accounts.debit(e.accountId(), e.amount(), e.orderId());
        outbox.write("payment", e.orderId(), r.success() ? "PaymentCompleted" : "PaymentRejected",
                     new PaymentOutcome(UUID.randomUUID(), e.orderId(), r));
        // commit: inbox + trừ tiền + outbox nguyên tử
    }
}
```

Chi tiết tinh tế: `eventId` của event đi ra được sinh mới (`UUID.randomUUID()`) **bên trong** transaction, và chỉ được lưu một lần vì transaction chỉ commit một lần. Nếu sinh id ngoài transaction rồi retry, bạn có thể tạo hai event khác id cho cùng một kết quả. Một số hệ thống còn sinh id đi ra một cách tất định (deterministic) từ id vào, ví dụ UUID v5 của `eventId + "payment"`, để ngay cả khi logic bị chạy lại thì id vẫn như cũ.

### 6.4. Pattern "listen to yourself"

**Bài toán khác:** một service cần cập nhật DB của mình **và** thông báo cho service khác, nhưng bạn không muốn (hoặc không thể) có bảng outbox, ví dụ DB là một NoSQL không có transaction nhiều bảng.

**Listen to yourself** đảo ngược thứ tự: service **chỉ ghi event lên Kafka** (một lần ghi, nên không có dual-write), rồi **chính nó** cũng là một consumer của topic đó và cập nhật DB của mình khi nhận event, giống như mọi service khác.

```
Client ──▶ Order Service (API) ── publish OrderPlaced ──▶ Kafka orders.events
                                                              │
                     ┌────────────────────────────────────────┼─────────────────┐
                     ▼                                        ▼                 ▼
           Order Service (consumer)                   Payment Service    Notification
           INSERT order vào DB của mình (idempotent)
```

Kafka trở thành nguồn sự thật; DB của order service chỉ là một **view** dựng lại từ event. Đây gần với Event Sourcing (xem 09.02 Phần 10).

**Khi nào dùng:** khi DB không hỗ trợ transaction đủ mạnh cho outbox; khi bạn đã theo hướng event-first và chấp nhận Kafka là nguồn sự thật; khi luồng nghiệp vụ vốn đã bất đồng bộ (client nhận "đã tiếp nhận" và theo dõi trạng thái sau).

**Vì sao thường không nên dùng:** mất **read-your-own-writes** (đọc được ngay thứ mình vừa ghi): API trả về 202 nhưng GET ngay sau đó chưa thấy đơn vì consumer chưa kịp xử lý. Khó kiểm tra ràng buộc nghiệp vụ trước khi chấp nhận: muốn kiểm tra "số dư đủ không" hoặc "mã đơn trùng không" thì phải đọc DB, nhưng DB có thể chưa phản ánh các event vừa publish, nên hai request song song cùng qua được kiểm tra. Gunnar Morling, trong "Revisiting the Outbox Pattern", nhận xét pattern này có cùng mức nhất quán với outbox nhưng mất read-your-own-writes và làm khó các ràng buộc unique, và ông không khuyến nghị nó như lựa chọn mặc định.

### 6.5. Trade-off

Outbox + inbox ở mọi ranh giới là cách chắc chắn nhất nhưng nặng nhất: mỗi bước thêm hai bảng, hai lần ghi, độ trễ cộng dồn qua mỗi hop. Thực tế không phải event nào cũng cần; event thông báo (gửi email) có thể chịu mất hoặc trùng. Hãy áp dụng chặt chẽ cho các luồng tiền, kho, trạng thái pháp lý.

### 6.6. Ai đang dùng

NServiceBus Outbox chính là sự kết hợp này trong một cơ chế: chống trùng message vào và lưu message ra trong cùng transaction với dữ liệu nghiệp vụ. MassTransit Transactional Outbox (EF Core) cũng có cả `InboxState` và `OutboxMessage`. Các framework saga trong Java như Eventuate Tram (của Chris Richardson) xây trên outbox + chống trùng message.

> **Khi phỏng vấn, trả lời gọn như sau:** "Exactly-once delivery giữa hai service là không đạt được, nhưng exactly-once effect thì được: phía gửi dùng outbox để event chắc chắn được gửi, phía nhận ghi message id vào inbox, làm nghiệp vụ và ghi outbox cho event tiếp theo, tất cả trong một transaction. Mỗi bước là nguyên tử nên trùng ở tầng truyền không thành trùng ở dữ liệu. Listen to yourself là biến thể chỉ ghi lên Kafka rồi tự consume để cập nhật DB, dùng khi DB không có transaction cho outbox hoặc hệ thống event-first, nhưng mất read-your-own-writes và khó kiểm tra ràng buộc, nên tôi không chọn mặc định."

---

## Phần 7: Spring Modulith Event Publication Registry và thư viện outbox

### 7.1. Bài toán: không muốn tự viết relay, retry, cleanup

Ở Phần 2 ta viết relay, partial index, retry, cleanup, giám sát. Mỗi service tự viết lại một bản là lãng phí và dễ sai. Bên .NET có MassTransit; bên Java có gì?

### 7.2. Spring Modulith Event Publication Registry hoạt động thế nào

**Spring Modulith** là dự án của Spring để xây "modular monolith" (một ứng dụng chia module rõ ràng). Một phần của nó là **Event Publication Registry**: một bảng lưu lại mỗi lần một application event được publish cho một listener giao dịch, trong **cùng transaction** với nghiệp vụ.

Cơ chế từng bước:
1. Code nghiệp vụ gọi `ApplicationEventPublisher.publishEvent(new OrderCompleted(...))` trong một method `@Transactional`.
2. Với mỗi listener được đánh dấu là listener giao dịch (mặc định là `@TransactionalEventListener`, và `@ApplicationModuleListener` cũng thuộc loại này), Spring Modulith ghi một bản ghi **publication** vào bảng registry, trong transaction hiện tại. Nếu transaction rollback, bản ghi cũng biến mất.
3. Sau khi commit, listener được gọi. `@ApplicationModuleListener` là viết tắt của `@Async` + `@Transactional(propagation = REQUIRES_NEW)` + `@TransactionalEventListener`, tức listener chạy trên thread khác, trong transaction riêng.
4. Listener chạy thành công thì publication được đánh dấu hoàn thành. Listener lỗi hoặc ứng dụng crash thì publication vẫn **chưa hoàn thành** và có thể được gửi lại.

Đây chính là outbox, chỉ khác là "người nhận" là một listener trong cùng ứng dụng. Muốn đẩy event ra Kafka, Spring Modulith có **externalization**: đánh dấu event bằng `@Externalized` và thêm `spring-modulith-events-kafka`, Spring Modulith tự có một listener gửi event ra broker, và việc gửi này cũng được registry theo dõi.

```java
// build.gradle: implementation "org.springframework.modulith:spring-modulith-starter-jdbc"
//               implementation "org.springframework.modulith:spring-modulith-events-kafka"

@Externalized("order.events::#{#this.orderId()}")   // topic::key (SpEL trên event)
public record OrderCompleted(UUID eventId, String orderId, long amount) {}

@Service
public class OrderService {
    private final OrderRepository orders;
    private final ApplicationEventPublisher events;

    public OrderService(OrderRepository orders, ApplicationEventPublisher events) {
        this.orders = orders; this.events = events;
    }

    @Transactional
    public void complete(String orderId) {
        Order o = orders.findById(orderId).orElseThrow();
        o.complete();
        events.publishEvent(new OrderCompleted(UUID.randomUUID(), o.getId(), o.getAmount()));
        // Registry ghi publication cho listener nội bộ và cho externalization vào bảng,
        // trong CÙNG transaction này.
    }
}

@Component
class LoyaltyListener {
    @ApplicationModuleListener     // chạy async sau commit, transaction riêng
    void on(OrderCompleted e) {
        // cộng điểm thưởng; lỗi → publication còn dang dở, có thể resubmit
    }
}
```

Cấu hình quan trọng (Spring Modulith 1.3+ / 2.x):

```yaml
spring:
  modulith:
    events:
      republish-outstanding-events-on-restart: true   # khởi động lại thì gửi lại publication dang dở
      completion-mode: DELETE      # UPDATE (mặc định, giữ lại + completion date), DELETE, ARCHIVE
      jdbc:
        schema-initialization:
          enabled: true            # tự tạo bảng (production nên dùng Flyway/Liquibase)
```

Các API vận hành (module `spring-modulith-events-api`): `IncompleteEventPublications` để gửi lại các publication chưa hoàn thành (ví dụ những cái cũ hơn một khoảng `Duration`); `CompletedEventPublications` để xóa các publication đã hoàn thành cũ hơn một khoảng thời gian. Từ Spring Modulith 2.0, publication có các trạng thái rõ ràng (`PUBLISHED`, `PROCESSING`, `COMPLETED`, `FAILED`, `RESUBMITTED`, và `ABANDONED` từ 2.2), có Staleness Monitor đánh dấu `FAILED` cho publication kẹt quá lâu, và `FailedEventPublications.resubmit(...)` để gửi lại.

```java
@Component
class PublicationMaintenance {
    private final IncompleteEventPublications incomplete;
    private final CompletedEventPublications completed;

    PublicationMaintenance(IncompleteEventPublications incomplete, CompletedEventPublications completed) {
        this.incomplete = incomplete; this.completed = completed;
    }

    @Scheduled(fixedDelay = 60_000)
    @SchedulerLock(name = "publicationMaintenance")   // chỉ một pod làm
    void run() {
        incomplete.resubmitIncompletePublicationsOlderThan(Duration.ofMinutes(5));
        completed.deletePublicationsOlderThan(Duration.ofDays(7));
    }
}
```

### 7.3. Giới hạn cần biết của Spring Modulith registry

- **Thứ tự**: listener `@Async` chạy song song, nên thứ tự giữa các event không được đảm bảo như relay tuần tự. Với externalization, có tùy chọn `spring.modulith.events.externalization.serialize-externalization=true` để gửi lần lượt từng event.
- **Resubmit có thể gây trùng**: nếu listener thực ra đã chạy xong nhưng chưa kịp đánh dấu hoàn thành, resubmit sẽ chạy lại. Listener phải idempotent, như mọi outbox.
- **Resubmit khi có nhiều pod**: nếu mỗi pod đều resubmit cùng lúc thì một publication bị gửi nhiều lần; đó là lý do ví dụ trên có ShedLock, và các phiên bản mới có thêm trạng thái để giảm việc này.
- **Bảng registry phình**: với `completion-mode: UPDATE` (mặc định) phải tự xóa định kỳ.

### 7.4. Thư viện chuyên dụng: Namastack Outbox và lựa chọn khác

**Namastack Outbox** là một thư viện transactional outbox mã nguồn mở (Apache 2.0) cho Spring Boot, có starter JPA và JDBC, hỗ trợ Java và Kotlin. Từ Spring Modulith 2.1, có thể đặt `spring.modulith.events.externalization.mode=outbox` để Spring Modulith **giao việc externalization** cho Namastack (`spring-modulith-starter-namastack`, hiện chỉ cho DB quan hệ) hoặc JobRunr (`spring-modulith-starter-jobrunr`). Nghĩa là bạn vẫn viết code theo kiểu `publishEvent` của Spring, còn phần relay ra broker do thư viện outbox chuyên dụng đảm nhận. Đây là thư viện còn mới; trước khi dùng cho production, hãy đánh giá độ trưởng thành và đọc tài liệu phiên bản cụ thể.

Ngoài ra còn Eventuate Tram (outbox + CDC riêng, đi kèm framework saga) và lựa chọn "tự viết + Debezium" phổ biến trong các công ty đã có Kafka Connect.

### 7.5. Ai đang dùng

Spring Modulith là dự án chính thức của hệ sinh thái Spring (VMware/Broadcom), và tài liệu của nó mô tả registry chính xác như một cơ chế "đảm bảo listener được gọi". Bên .NET, tương đương gần nhất là MassTransit Transactional Outbox và NServiceBus Outbox.

> **Khi phỏng vấn, trả lời gọn như sau:** "Spring Modulith Event Publication Registry là một outbox có sẵn: khi publish application event trong transaction, nó ghi một publication cho mỗi listener giao dịch vào bảng trong cùng transaction, sau commit mới gọi listener, thành công thì đánh dấu hoàn thành, lỗi hoặc crash thì còn dang dở để resubmit. Kết hợp `@Externalized` và `spring-modulith-events-kafka` thì đẩy được event ra Kafka. Tôi cấu hình `completion-mode`, job dọn publication cũ và resubmit chỉ trên một pod, và vẫn giữ consumer idempotent vì đây vẫn là at-least-once. Từ 2.1 có thể giao externalization cho thư viện outbox chuyên dụng như Namastack."

---

## Phần 8: Case study thực tế

Phần này chỉ dùng những bài viết công khai. Hãy kể chúng ngắn gọn khi phỏng vấn để cho thấy bạn biết các công ty thật đã gặp vấn đề gì.

### 8.1. Debezium: bài blog định hình outbox cho thế giới Java (2019)

Bài "Reliable Microservices Data Exchange With the Outbox Pattern" của Gunnar Morling trên blog Debezium (tháng 2/2019) trình bày bảng outbox với các cột `id`, `aggregatetype`, `aggregateid`, `type`, `payload`, ví dụ với order service và shipment service, và ý tưởng INSERT rồi DELETE ngay trong cùng transaction vì Debezium đọc log. Bài viết dẫn tới Outbox Event Router SMT chính thức của Debezium. Năm 2024, chính tác giả viết "Revisiting the Outbox Pattern", trả lời các phê phán thường gặp (tải DB, độ phức tạp, độ trễ), khuyến nghị cách chỉ ghi vào log bằng `pg_logical_emit_message()` trên PostgreSQL, bàn về KIP-939 (Kafka tham gia 2PC) và vì sao nó không làm outbox lỗi thời.

**Bài học**: outbox qua CDC là cách làm chủ lưu; hãy dùng outbox để publish event được thiết kế, không CDC thẳng bảng nội bộ.

### 8.2. Shopify: CDC trên monolith chia shard (2021)

Bài "Capturing Every Change From Shopify's Sharded Monolith" (Shopify Engineering, 2021) kể việc thay hệ thống trích xuất dữ liệu cũ tên Longboat, vốn là CDC **kiểu query** (chạy batch dựa trên cột `updated_at`, dữ liệu trễ ít nhất một giờ, bỏ sót hard delete và các trạng thái trung gian), bằng CDC **kiểu log**: Debezium đọc binlog MySQL, mỗi shard một connector, chạy trên Kafka Connect. Theo bài viết, hệ thống có khoảng 150 connector, trung bình khoảng 65.000 record/giây trong dịp Black Friday Cyber Monday 2020 (đỉnh khoảng 100.000), p99 độ trễ từ MySQL tới Kafka dưới 10 giây. Các khó khăn họ nêu: snapshot giữ read lock gây tranh chấp, bảng quá lớn để snapshot, thay đổi schema làm vỡ consumer, record lớn vượt giới hạn 1 MB của Kafka.

**Bài học**: CDC kiểu query (polling theo `updated_at`) bỏ sót delete và trạng thái trung gian; snapshot và schema change là rủi ro vận hành thật, đúng như Phần 3.5.

### 8.3. Zalando: outbox với DynamoDB Streams và Lambda (2022)

Bài "Utilizing Amazon DynamoDB and AWS Lambda for Asynchronous Event Publication" (Zalando Engineering, 2022) mô tả một service thanh toán lưu dữ liệu trong DynamoDB và cần phát event thay đổi lên Nakadi (message bus nội bộ của Zalando). Họ dùng DynamoDB Streams làm vai trò outbox: mỗi thay đổi item kích hoạt một AWS Lambda dựng event (kèm phần diff) và gửi lên Nakadi; gửi lỗi thì retry với exponential backoff, vẫn lỗi thì vào SQS dead letter queue, và một Kubernetes CronJob định kỳ gửi lại. Bài viết nói rõ thứ tự event **không được đảm bảo**, và đề cập Zalando đã có một cài đặt transactional outbox cho PostgreSQL được quản lý tập trung qua Kubernetes operator.

**Bài học**: "outbox" là ý tưởng, không bắt buộc là bảng SQL; với DB có change stream (DynamoDB Streams, MongoDB change streams), chính change stream là relay. Hãy nói rõ đảm bảo thứ tự của giải pháp.

### 8.4. Netflix DBLog: snapshot mà không dừng luồng log (2019)

Netflix công bố DBLog (blog Netflix Tech Blog cuối năm 2019, sau đó là paper "DBLog: A Watermark Based Change-Data-Capture Framework" trên arXiv năm 2020). Vấn đề họ giải quyết chính là rủi ro snapshot ở Phần 3.5: làm sao lấy toàn bộ dữ liệu hiện có mà không khóa bảng và không dừng việc đọc log. DBLog chụp dữ liệu theo từng **chunk**, chèn hai watermark (thấp và cao) vào log bằng cách ghi vào một bảng watermark, và trộn kết quả chunk với các sự kiện log nằm giữa hai watermark để không ghi đè thay đổi mới hơn. Debezium về sau cài đặt **incremental snapshot** dựa trên thuật toán này.

**Bài học**: snapshot ban đầu là bài toán khó thật, đủ để Netflix viết paper; khi phỏng vấn, nhắc incremental snapshot cho thấy bạn hiểu chiều sâu vận hành.

### 8.5. Airbnb SpinalTap và LinkedIn Databus: CDC trước thời Debezium

**Airbnb SpinalTap** (bài "Capturing Data Evolution in a Service-Oriented Architecture", Airbnb Engineering, 2018; mã nguồn mở trên GitHub) là dịch vụ CDC đọc binlog MySQL để phát thay đổi dữ liệu cho các service khác trong bối cảnh Airbnb chuyển từ monolith sang kiến trúc hướng dịch vụ (SOA). Bài viết nhấn mạnh các yêu cầu quen thuộc: không mất thay đổi, giữ thứ tự, và chịu được lỗi/failover của nguồn.

**LinkedIn Databus** (mã nguồn mở, paper "All Aboard the Databus!" tại SoCC 2012) là một trong những hệ thống CDC quy mô lớn đầu tiên được công bố: bắt thay đổi từ Oracle và MySQL, dùng một relay giữ bộ đệm thay đổi gần đây và một "bootstrap service" để consumer mới hoặc tụt quá xa có thể bắt kịp mà không phải đọc lại DB gốc, chính là bài toán snapshot dưới một tên khác.

**Bài học**: các bài toán của CDC (thứ tự, snapshot/bootstrap, consumer tụt lại) đã lặp lại suốt hơn một thập kỷ; Debezium là sản phẩm chung hóa những gì các công ty lớn từng tự xây.

---

## Góc nhìn từ .NET

Nếu bạn từng dùng MassTransit hoặc NServiceBus, bạn đã dùng outbox/inbox mà có thể không để ý:

- **MassTransit Transactional Outbox (EF Core)**: cấu hình `AddEntityFrameworkOutbox<TDbContext>(o => { o.UsePostgres(); o.UseBusOutbox(); })`. Nó thêm các bảng `InboxState`, `OutboxMessage`, `OutboxState` vào `DbContext`. Khi bạn `Publish` trong một request, message được lưu vào `OutboxMessage` cùng `SaveChanges`, và một **delivery service** chạy nền gửi chúng đi; đây là polling publisher ở Phần 2. Phía consumer, `InboxState` chống trùng theo message id, giống inbox ở Phần 4. Trong Java, phần gần nhất là Spring Modulith registry cho phía gửi, phía nhận thường tự viết.
- **NServiceBus Outbox**: bật bằng `endpointConfiguration.EnableOutbox()`. Khi xử lý một message, NServiceBus lưu message id và mọi message gửi đi trong cùng transaction với dữ liệu nghiệp vụ, rồi mới thực sự gửi; nhận trùng thì phát lại các message đi đã lưu thay vì xử lý lại. Đây chính là "outbox + inbox trong một" ở Phần 6.
- **DotNetCore.CAP**: thư viện mã nguồn mở theo đúng mô hình outbox + bảng `published`/`received`.
- **`TransactionScope` và MSDTC**: bên .NET từng có thói quen dùng `TransactionScope` để "gộp" SQL Server và MSMQ vào một distributed transaction (2PC qua MSDTC). Kafka không tham gia được, và trong cloud MSDTC thường không có; đó cũng là lý do bên Java không có "cách tắt" và outbox là con đường chuẩn.
- **CDC**: SQL Server có sẵn tính năng Change Data Capture (bảng `cdc.*`), và Debezium có connector cho SQL Server đọc từ đó.
- **Kafka offset trong DB**: với Confluent.Kafka (.NET), bạn làm cùng kỹ thuật ở Phần 5 bằng cách đăng ký `SetPartitionsAssignedHandler` và trả về `TopicPartitionOffset` đọc từ DB, tương đương `ConsumerSeekAware.onPartitionsAssigned`.

Điểm khác lớn nhất về văn hóa: bên .NET, outbox thường được "bật lên" như một tính năng của framework messaging; bên Java, đa số đội tự ghép (Spring Kafka + bảng outbox + Debezium), nên interviewer Java kỳ vọng bạn hiểu từng mảnh.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Dual-write problem là gì? Cho ví dụ cụ thể.**
<details><summary>Đáp án</summary>

Dual-write là việc một thao tác nghiệp vụ phải ghi vào hai hệ thống độc lập (ví dụ PostgreSQL và Kafka) mà không có transaction chung, nên có thể một bên thành công còn bên kia thất bại.

Ví dụ: method `@Transactional` lưu payment rồi `kafkaTemplate.send(...)`. Event lên Kafka trước khi DB commit; nếu commit lỗi thì có event ma. Ngược lại, gửi sau commit thì crash giữa hai bước làm mất event. Xem Phần 1.3.

Điểm cộng: nêu được rằng đổi thứ tự hai bước chỉ đổi loại lỗi chứ không hết lỗi.

</details>

**Q2. `@TransactionalEventListener(AFTER_COMMIT)` có giải quyết được dual-write không?**
<details><summary>Đáp án</summary>

Giải quyết được một nửa: không còn event ma vì chỉ gửi khi DB đã commit. Nhưng vẫn mất event nếu ứng dụng crash, bị kill hoặc Kafka lỗi trong khoảng sau commit và trước khi broker xác nhận, vì không có bản ghi bền nào nói rằng event cần được gửi lại.

Ngoài ra exception trong listener AFTER_COMMIT không làm rollback gì và mặc định chỉ được log. Xem Phần 1.3, Cách C.

Điểm cộng: biết Spring Modulith biến chính cơ chế này thành bền vững bằng cách ghi publication vào bảng trong transaction (Phần 7).

</details>

**Q3. Transactional Outbox đảm bảo exactly-once hay at-least-once? Vì sao?**
<details><summary>Đáp án</summary>

At-least-once. Relay (poller hay Debezium) luôn gửi lên broker trước rồi mới ghi nhận "đã gửi" (UPDATE `sent_at` hoặc xác nhận LSN). Crash giữa hai bước thì lần sau gửi lại.

Không thể đảo thứ tự vì đánh dấu trước rồi gửi sau thì crash giữa chừng là mất event. Do đó consumer phải idempotent, dùng `eventId` do producer sinh để chống trùng.

Điểm cộng: phân biệt exactly-once delivery (không đạt được) và exactly-once effect (đạt được bằng inbox/idempotent).

</details>

**Q4. Vì sao Kafka message key nên là `aggregateId`?**
<details><summary>Đáp án</summary>

Kafka chỉ đảm bảo thứ tự trong một partition, và message cùng key luôn vào cùng partition (với partitioner mặc định và số partition không đổi). Dùng `aggregateId` làm key thì mọi event của một payment đi vào một partition, được consumer đọc đúng thứ tự.

Thứ tự giữa các aggregate khác nhau thường không cần, nên đây là mức thứ tự "vừa đủ" mà vẫn scale được theo partition. Xem Phần 2.5.

Điểm cộng: nhắc rằng tăng số partition làm thay đổi ánh xạ key → partition, có thể làm lệch thứ tự tạm thời.

</details>

### Trung cấp

**Q5. Viết câu SQL để nhiều instance relay chạy song song mà không gửi trùng. Nó có giữ thứ tự không?**
<details><summary>Đáp án</summary>

`SELECT ... FROM outbox WHERE sent_at IS NULL ORDER BY id LIMIT 500 FOR UPDATE SKIP LOCKED`, kèm partial index `WHERE sent_at IS NULL`. Mỗi instance khóa một lô khác nhau, instance khác bỏ qua dòng đang bị khóa thay vì chờ.

Nó không giữ thứ tự trong cùng aggregate: instance 1 đang giữ event cũ của payment P1, instance 2 lấy event mới của P1 ở lô sau và có thể gửi trước. Sửa bằng điều kiện `NOT EXISTS` event cũ hơn chưa gửi của cùng aggregate, chia việc theo hash aggregate, hoặc dùng một relay leader. Xem Phần 2.3, 2.5.

Điểm cộng: nói về partial index và việc tối ưu gửi bất đồng bộ cả lô rồi chờ tất cả xác nhận.

</details>

**Q6. Relay đọc `WHERE id > lastSentId`. Có vấn đề gì?**
<details><summary>Đáp án</summary>

Sequence được cấp lúc INSERT chứ không phải lúc COMMIT. Transaction T1 lấy id 101 nhưng commit sau T2 lấy id 102. Relay đọc lúc T1 chưa commit, chỉ thấy 102, đặt `lastSentId = 102`, và 101 không bao giờ được gửi.

Cách xử lý: dùng cờ `sent_at IS NULL` thay vì watermark; hoặc chỉ đọc dòng đủ cũ (heuristic); hoặc trên PostgreSQL lưu `pg_current_xact_id()` và chỉ đọc dòng có transaction id nhỏ hơn `pg_snapshot_xmin(pg_current_snapshot())`; hoặc dùng CDC vì log theo thứ tự commit. Xem Phần 2.4.

Điểm cộng: nói được lỗi này không tái hiện khi test đơn luồng, chỉ xuất hiện dưới tải, không có log.

</details>

**Q7. Debezium đọc thay đổi từ PostgreSQL như thế nào? Replication slot là gì và vì sao nguy hiểm?**
<details><summary>Đáp án</summary>

Debezium dùng logical decoding của PostgreSQL (plugin `pgoutput`, cần `wal_level=logical`) để đọc WAL dưới dạng thay đổi từng dòng, theo thứ tự commit. Replication slot là "dấu trang" bền mà PostgreSQL giữ cho Debezium: nó không xóa phần WAL mà slot chưa xác nhận.

Nguy hiểm: connector chết hoặc bị xóa mà slot còn đó thì WAL tích lại vô hạn, có thể đầy đĩa và làm DB chính ngừng ghi. Phòng thủ: giám sát lag của slot qua `pg_replication_slots`, cảnh báo khi `active = false`, đặt `max_slot_wal_keep_size`, bật heartbeat, và xóa slot khi gỡ connector. Xem Phần 3.5.

Điểm cộng: biết trường hợp DB có bảng outbox ít thay đổi trong khi server ghi nhiều, cần `heartbeat.action.query` để slot tiến lên.

</details>

**Q8. Outbox Event Router SMT làm gì? Vì sao không CDC thẳng bảng `orders`?**
<details><summary>Đáp án</summary>

Event Router biến change event thô của bảng outbox (có `before`, `after`, `op`...) thành message sạch: topic chọn theo `aggregatetype`, key là `aggregateid`, value là `payload`, có thể đưa `type` vào header.

CDC thẳng bảng nghiệp vụ biến schema nội bộ thành hợp đồng công khai: đổi tên cột là vỡ consumer; và event mang ý nghĩa "dòng đổi" chứ không phải "chuyện nghiệp vụ đã xảy ra". Outbox cho phép thiết kế event có chủ đích và có version. Xem Phần 3.4, 3.5.

Điểm cộng: nhắc mẹo INSERT rồi DELETE dòng outbox trong cùng transaction, hoặc `pg_logical_emit_message()`.

</details>

**Q9. Inbox xử lý message đến sai thứ tự thế nào?**
<details><summary>Đáp án</summary>

Tùy loại event. Event mang trạng thái đầy đủ thì gắn `version` và chỉ áp dụng khi version mới lớn hơn (`UPDATE ... WHERE version < :v`), bản cũ bị bỏ qua. Event dạng delta thì producer gán sequence liên tục theo aggregate; consumer chỉ xử lý `seq = last_applied + 1`, bản nhảy cóc nằm chờ trong inbox. Hoặc thiết kế nghiệp vụ chịu được sai thứ tự (tạo bản ghi tạm).

Với cách buffer, phải cảnh báo khi một aggregate chờ quá lâu, vì một seq bị mất sẽ chặn mọi seq sau. Xem Phần 4.4.

Điểm cộng: nêu rằng việc chặn chỉ ảnh hưởng một aggregate, các aggregate khác vẫn chạy.

</details>

### Senior

**Q10. Thiết kế: service tính số dư nhận 50.000 event/giây từ Kafka, giữ state trong RAM, kết quả phải nằm trong PostgreSQL, không được mất hay trùng. Không dùng Kafka transaction.**
<details><summary>Đáp án</summary>

Lưu offset vào bảng `consumer_offset` trong cùng transaction với kết quả. Khi được giao partition, `ConsumerSeekAware.onPartitionsAssigned` đọc offset từ DB, seek tới đó, nạp lại state của partition đó từ DB. Listener batch áp dụng thay đổi vào RAM, đánh dấu dirty; mỗi 200ms một transaction ghi giá trị tuyệt đối của các tài khoản dirty bằng `batchUpdate` và ghi `next_offset`. 50.000 event/giây còn vài transaction/giây.

Nếu xử lý song song nhiều thread thì chỉ lưu dải offset liên tiếp đã xong. Lỗi flush phải rewind (bỏ state RAM, nạp lại, seek) hoặc dừng, không được log rồi chạy tiếp. Side effect ra ngoài (publish `BalanceChanged`) ghi vào outbox trong cùng transaction flush. Chống zombie consumer bằng điều kiện không cho offset đi lùi hoặc epoch. Xem Phần 5.

Điểm cộng: nêu rằng container vẫn có thể commit offset lên Kafka để giám sát lag, và nguồn có sequence riêng (feed sở giao dịch) cũng dùng được cách này.

</details>

**Q11. Bảng outbox nhận 170 triệu dòng mỗi ngày trên PostgreSQL. Bạn thiết kế và vận hành thế nào?**
<details><summary>Đáp án</summary>

Partition theo ngày (`PARTITION BY RANGE (created_at)`, PK gồm cả `created_at`), tạo trước partition cho các ngày tới bằng job hoặc `pg_partman`, drop partition cũ sau khi kiểm tra không còn dòng `sent_at IS NULL`. Partial index trên dòng chưa gửi để query relay luôn nhỏ. Relay gửi theo lô bất đồng bộ với idempotent producer.

Nếu tải DB thành vấn đề, chuyển sang Debezium: INSERT rồi DELETE trong cùng transaction hoặc `pg_logical_emit_message`, bảng luôn rỗng, nhưng phải vận hành Kafka Connect và giám sát replication slot. Nếu chọn DELETE sau khi gửi thì phải tinh chỉnh autovacuum cho bảng đó. Giám sát: số dòng chưa gửi, tuổi của dòng chưa gửi cũ nhất. Xem Phần 2.6, 3.

Điểm cộng: nhắc rằng quên tạo partition làm INSERT lỗi và dừng cả nghiệp vụ, nên cần cảnh báo cho việc đó.

</details>

**Q12. Order service và payment service: làm sao đảm bảo tiền chỉ bị trừ một lần và đơn phản ánh đúng kết quả, khi mạng và service có thể chết bất kỳ lúc nào?**
<details><summary>Đáp án</summary>

Mỗi ranh giới dùng cặp outbox–inbox. Order service lưu đơn và `OrderPlaced` vào outbox cùng transaction. Payment service, trong một transaction: ghi `eventId` vào inbox (trùng thì dừng), trừ tiền, ghi `PaymentCompleted`/`PaymentRejected` vào outbox. Order service nhận kết quả, cũng qua inbox, cập nhật trạng thái.

Mỗi bước nguyên tử nên trùng ở tầng truyền không thành trùng ở dữ liệu: exactly-once effect trên nền at-least-once. Event đi ra được sinh id bên trong transaction (hoặc tất định từ id vào). Nếu payment gọi cổng thanh toán bên ngoài thì lời gọi đó không nằm trong transaction, phải dùng idempotency key của đối tác. Thêm timeout và bù trừ theo saga cho trường hợp không có phản hồi. Xem Phần 6.

Điểm cộng: nhắc tới NServiceBus Outbox như ví dụ đóng gói sẵn của đúng mô hình này.

</details>

**Q13. Khi nào bạn chọn polling, khi nào chọn Debezium, khi nào chọn Spring Modulith?**
<details><summary>Đáp án</summary>

Spring Modulith registry khi ứng dụng Spring Boot muốn outbox nhanh, chủ yếu cho listener nội bộ hoặc externalization vừa phải, đội không muốn vận hành thêm hạ tầng. Polling tự viết khi cần kiểm soát thứ tự, định dạng, routing, throughput vừa, DB managed không cho bật logical replication. Debezium khi throughput cao, cần độ trễ thấp và thứ tự commit chính xác, tổ chức đã có Kafka Connect và người vận hành, nhiều service dùng chung nền tảng CDC.

Tiêu chí quyết định: độ trễ chấp nhận được, thứ tự, tải DB, năng lực vận hành của đội, quyền trên DB. Xem bảng 3.6.

Điểm cộng: nói được rằng chuyển từ polling sang CDC sau này không đổi code ghi outbox, nên có thể bắt đầu đơn giản.

</details>

**Q14. Sau một sự cố, đội phát hiện một số đơn đã thanh toán nhưng order service không bao giờ nhận event. Bạn điều tra những gì?**
<details><summary>Đáp án</summary>

Đi theo từng chặng. Phía gửi: code có thật sự ghi outbox trong cùng transaction không (có ai `send` trực tiếp hoặc ghi outbox ở `REQUIRES_NEW` không). Relay: có đọc kiểu `id > lastId` (lỗ hổng commit order) không; có partition nào bị drop khi còn dòng chưa gửi không; có `catch` nuốt lỗi rồi vẫn đánh dấu đã gửi không. Debezium: slot có bị vô hiệu do `max_slot_wal_keep_size` rồi snapshot lại với chế độ bỏ qua dữ liệu không; binlog MySQL có bị xóa khi connector chết không.

Kafka: `acks` có phải `all` không, retention có xóa message trước khi consumer đọc không. Phía nhận: có lô lỗi bị log rồi bỏ qua không; inbox có ghi nhận nhưng xử lý thất bại và nằm `FAILED` không; DLT có message không. Cuối cùng, dựng job đối soát so sánh payment `SUCCEEDED` với trạng thái đơn để phát hiện sớm.

Điểm cộng: đề xuất chỉ số "tuổi của dòng outbox chưa gửi cũ nhất" và job đối soát như lưới an toàn thường trực.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

**1. "Dùng Kafka transaction là có exactly-once giữa DB và Kafka."**
- (a) *Sai*: "Tôi bật `transactional.id` và để Spring đồng bộ với `@Transactional`, nên DB và Kafka nguyên tử."
- (b) *Vì sao sai*: Kafka transaction chỉ nguyên tử trong Kafka. Đồng bộ với DB transaction là best effort 1PC: hai lần commit liên tiếp, crash giữa chúng thì lệch.
- (c) *Đúng*: "Kafka transaction cho exactly-once trong luồng đọc-xử lý-ghi Kafka; với DB tôi dùng outbox, hoặc lưu offset cùng transaction DB."

**2. "Relay đánh dấu đã gửi rồi mới gửi để tránh trùng."**
- (a) *Sai*: UPDATE `sent_at` trước, rồi gửi Kafka.
- (b) *Vì sao sai*: crash sau khi đánh dấu và trước khi gửi là mất event vĩnh viễn. Trùng thì chữa được, mất thì không.
- (c) *Đúng*: gửi, chờ `acks=all` xác nhận, rồi mới đánh dấu; consumer idempotent.

**3. "SKIP LOCKED giải quyết mọi chuyện khi scale relay."**
- (a) *Sai*: "Nhiều pod cùng chạy SKIP LOCKED, vừa không trùng vừa đúng thứ tự."
- (b) *Vì sao sai*: không trùng thì đúng, nhưng hai event của cùng aggregate có thể nằm ở hai lô do hai pod gửi, làm đảo thứ tự.
- (c) *Đúng*: thêm điều kiện chỉ lấy event cũ nhất chưa gửi của mỗi aggregate, chia việc theo hash, hoặc một relay leader.

**4. Đọc outbox theo watermark id.**
- (a) *Sai*: "Relay nhớ id lớn nhất đã gửi, lần sau đọc `id > lastId`, khỏi phải UPDATE."
- (b) *Vì sao sai*: sequence cấp lúc insert, transaction id nhỏ commit muộn bị vượt qua và mất vĩnh viễn.
- (c) *Đúng*: dùng cờ trạng thái, hoặc lọc theo `pg_snapshot_xmin`, hoặc CDC.

**5. "Debezium là thành phần phụ, chết cũng không sao."**
- (a) *Sai*: "Connector chết thì event đến trễ thôi, DB không ảnh hưởng."
- (b) *Vì sao sai*: replication slot giữ WAL; connector chết lâu làm đầy đĩa và DB chính ngừng ghi.
- (c) *Đúng*: giám sát lag slot, cảnh báo slot không active, `max_slot_wal_keep_size`, heartbeat, xóa slot khi gỡ connector.

**6. Dùng offset Kafka làm id chống trùng.**
- (a) *Sai*: "Inbox lưu `topic-partition-offset` làm message id."
- (b) *Vì sao sai*: relay gửi lại cùng một event sẽ tạo message mới ở offset khác; dedup theo offset coi đó là hai message.
- (c) *Đúng*: dùng `eventId` do producer sinh và lưu trong outbox. (Offset chỉ dùng được khi lưu offset cùng transaction như Phần 5, và khi đó trùng từ relay vẫn phải được xử lý bằng thao tác idempotent hoặc eventId.)

**7. Write-behind nuốt lỗi flush.**
- (a) *Sai*: `catch (Exception e) { log.error(...); }` rồi xử lý tiếp lô sau.
- (b) *Vì sao sai*: lần flush sau lưu offset vượt qua lô lỗi; thay đổi của lô đó mất vĩnh viễn, không bao giờ đọc lại.
- (c) *Đúng*: lỗi flush thì bỏ state RAM, nạp lại từ DB, seek về offset đã lưu; hoặc dừng consumer và cảnh báo.

**8. Lưu offset lớn nhất đã xử lý khi xử lý song song.**
- (a) *Sai*: "Worker nào xong thì cập nhật `next_offset = max(offset) + 1`."
- (b) *Vì sao sai*: offset nhỏ hơn có thể chưa xong; crash thì nó bị bỏ qua.
- (c) *Đúng*: chỉ lưu dải offset liên tiếp đã xong, giám sát kích thước khoảng trống.

**9. "Inbox làm cho mọi xử lý thành exactly-once."**
- (a) *Sai*: "Có inbox rồi nên gọi API gửi SMS trong handler cũng chỉ một lần."
- (b) *Vì sao sai*: inbox chỉ bảo vệ thay đổi trong cùng DB transaction; lời gọi ra ngoài không rollback được, retry sẽ gọi lại.
- (c) *Đúng*: dùng idempotency key với API đối tác, hoặc ghi yêu cầu gọi vào outbox để một worker riêng thực hiện.

**10. Bắt `DataIntegrityViolationException` rồi tiếp tục transaction trên PostgreSQL.**
- (a) *Sai*: insert inbox, bắt lỗi trùng, rồi chạy tiếp các lệnh khác trong cùng transaction.
- (b) *Vì sao sai*: PostgreSQL đánh dấu transaction là aborted sau lỗi, mọi lệnh sau đều lỗi.
- (c) *Đúng*: `INSERT ... ON CONFLICT DO NOTHING` và kiểm tra số dòng.

**11. Follow-up: "Listen to yourself có tốt hơn outbox không?"**
- (a) *Sai*: "Tốt hơn vì không cần bảng outbox, chỉ ghi một nơi."
- (b) *Vì sao sai*: cùng mức nhất quán nhưng mất read-your-own-writes và khó kiểm tra ràng buộc trước khi chấp nhận lệnh.
- (c) *Đúng*: chỉ chọn khi DB không hỗ trợ transaction cho outbox hoặc hệ thống event-first chấp nhận Kafka là nguồn sự thật.

**12. Follow-up: "Spring Modulith registry có giữ thứ tự và chống trùng không?"**
- (a) *Sai*: "Có registry rồi nên listener chạy đúng một lần, đúng thứ tự."
- (b) *Vì sao sai*: listener `@ApplicationModuleListener` chạy async song song; resubmit có thể chạy lại listener đã thực ra hoàn thành.
- (c) *Đúng*: listener idempotent, resubmit chỉ trên một pod, cân nhắc `serialize-externalization` nếu cần thứ tự khi đẩy ra broker.

---

## Bài tập thực hành

1. **Tái hiện dual-write**: viết method `@Transactional` lưu entity rồi `kafkaTemplate.send(...).join()`, sau đó ép commit thất bại (vi phạm unique constraint lúc flush). Dùng Testcontainers (PostgreSQL + Kafka) xác nhận có event ma. Đổi sang `@TransactionalEventListener(AFTER_COMMIT)` và dùng breakpoint/`System.exit` ngay sau commit để thấy event bị mất.
2. **Relay SKIP LOCKED**: cài relay ở Phần 2.3, chạy 3 instance (3 thread với 3 `TransactionTemplate`) trên 100.000 dòng outbox. Đếm số message trên Kafka (phải bằng 100.000 nếu không có lỗi). Sau đó tạo 1.000 event cho 10 aggregate và kiểm tra thứ tự theo aggregate trên consumer; sửa bằng điều kiện `NOT EXISTS` và đo lại.
3. **Lỗ hổng commit order**: viết relay kiểu `id > lastId`, chạy hai transaction song song trong đó transaction có id nhỏ `Thread.sleep(2000)` trước khi commit. Chứng minh event bị mất. Sửa bằng cột `xid8` và `pg_snapshot_xmin`.
4. **Debezium**: dựng docker-compose với PostgreSQL (`wal_level=logical`), Kafka, Kafka Connect + Debezium. Cấu hình Outbox Event Router như Phần 3.4. Sau đó dừng connector, sinh nhiều ghi, và theo dõi `pg_replication_slots` để thấy WAL bị giữ lại. Thử `max_slot_wal_keep_size`.
5. **Inbox hai giai đoạn**: cài Phần 4.5, gửi các event của một aggregate theo thứ tự 1, 3, 2, 2, 4 và xác nhận kết quả cuối áp dụng đúng 1, 2, 3, 4 một lần.
6. **Offset trong DB**: cài `BalanceProjector` ở Phần 5.5. Chạy producer 1 triệu event delta, kill consumer ngẫu nhiên vài lần (`kill -9`), sau cùng so sánh tổng số dư trong DB với tổng delta đã gửi; phải khớp tuyệt đối. Sau đó cố tình nuốt lỗi flush và quan sát dữ liệu lệch.
7. **Spring Modulith**: thêm `spring-modulith-starter-jdbc`, publish một event với `@ApplicationModuleListener` ném exception, quan sát bảng publication, rồi dùng `IncompleteEventPublications` để resubmit sau khi sửa lỗi.

---

## Tài liệu tham khảo

- Bài nền của repo — Messaging & distributed transaction (Outbox/Inbox cơ bản): [../09-microservices/02-messaging-distributed-transaction.md](../09-microservices/02-messaging-distributed-transaction.md)
- Chris Richardson — Pattern: Transactional outbox: https://microservices.io/patterns/data/transactional-outbox.html
- Chris Richardson — Pattern: Polling publisher / Transaction log tailing: https://microservices.io/patterns/data/polling-publisher.html , https://microservices.io/patterns/data/transaction-log-tailing.html
- Gunnar Morling — Reliable Microservices Data Exchange With the Outbox Pattern (Debezium blog, 2019): https://debezium.io/blog/2019/02/19/reliable-microservices-data-exchange-with-the-outbox-pattern/
- Gunnar Morling — Revisiting the Outbox Pattern (2024): https://www.morling.dev/blog/revisiting-the-outbox-pattern/
- Debezium documentation — Outbox Event Router: https://debezium.io/documentation/reference/stable/transformations/outbox-event-router.html
- Debezium documentation — PostgreSQL connector: https://debezium.io/documentation/reference/stable/connectors/postgresql.html
- PostgreSQL documentation — Logical Decoding, Replication Slots: https://www.postgresql.org/docs/current/logicaldecoding.html
- PostgreSQL documentation — `SELECT ... FOR UPDATE SKIP LOCKED`: https://www.postgresql.org/docs/current/sql-select.html
- PostgreSQL documentation — Transaction ID and snapshot functions (`pg_current_xact_id`, `pg_snapshot_xmin`): https://www.postgresql.org/docs/current/functions-info.html
- Apache Kafka — `KafkaConsumer` Javadoc, mục "Storing Offsets Outside Kafka": https://kafka.apache.org/documentation/
- Spring for Apache Kafka — Seeking to a Specific Offset (`ConsumerSeekAware`): https://docs.spring.io/spring-kafka/reference/
- Spring Modulith — Working with Application Events (Event Publication Registry): https://docs.spring.io/spring-modulith/reference/events.html
- Namastack Outbox: https://github.com/namastack/namastack-outbox
- Dave Syer — Distributed transactions in Spring, with and without XA (JavaWorld, 2009): https://www.infoworld.com/article/2077963/distributed-transactions-in-spring--with-and-without-xa.html
- Shopify Engineering — Capturing Every Change From Shopify's Sharded Monolith (2021): https://shopify.engineering/capturing-every-change-shopify-sharded-monolith
- Zalando Engineering — Utilizing Amazon DynamoDB and AWS Lambda for Asynchronous Event Publication (2022): https://engineering.zalando.com/posts/2022/02/transactional-outbox-with-aws-lambda-and-dynamodb.html
- Netflix — DBLog: A Watermark Based Change-Data-Capture Framework (arXiv): https://arxiv.org/abs/2010.12597
- Airbnb SpinalTap (mã nguồn): https://github.com/airbnb/SpinalTap
- LinkedIn Databus (mã nguồn): https://github.com/linkedin/databus
- MassTransit — Transactional Outbox: https://masstransit.io/documentation/patterns/transactional-outbox
- NServiceBus — Outbox: https://docs.particular.net/nservicebus/outbox/
- Sách: "Designing Data-Intensive Applications" (Martin Kleppmann) — chương 11 Stream Processing; "Microservices Patterns" (Chris Richardson) — chương 3
