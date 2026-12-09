# 15 — Advanced microservice patterns: code mẫu chạy được

Module này có 16 mô phỏng **Java thuần** (riêng phần outbox dùng H2 in-memory + JDBC) cho 7 file lý thuyết của thư mục. Không cần Kafka, Redis hay Docker: các hạ tầng đó được mô phỏng bằng vài chục dòng code, để bạn **nhìn thấy tận mắt** lỗi xảy ra (mất message, trùng message, zombie ghi đè, cache stale, stampede...) và cách sửa. Mỗi ví dụ là một class có `main` in ra các dòng `[KẾT QUẢ] ...`. Mỗi nhóm có một test JUnit assert đúng hành vi đó, **kể cả hành vi sai** (ví dụ `commitTruocXuLy_crash_matMessage()`).

Đa số mô phỏng dùng **thời gian ảo** (đồng hồ thủ công, mô phỏng sự kiện rời rạc) hoặc **latch/barrier** để ép race xảy ra theo đúng thứ tự xấu nhất, nên kết quả **lặp lại được 100%**. Riêng `HeadOfLineBlockingDemo` đo thời gian thật nên số ms dao động theo máy (test của nó vẫn tất định nhờ dùng latch).

## Cách chạy

```bash
# Toàn bộ test của module (47 test)
mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml test

# Chạy một main
mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.advanced.lease.LeaseFencingDemo
```

- **IntelliJ**: mở `pom.xml` gốc của repo (Open as Project), rồi bấm nút Run cạnh `main` hoặc cạnh class/method test.
- **Source-file mode**: mọi demo trừ hai demo outbox (cần H2) đều tự chứa trong một file, nên chạy trực tiếp được:
  `java 15-advanced-microservice-patterns/examples/src/main/java/com/tutorial/advanced/lease/LeaseFencingDemo.java`
- Nếu console Windows hiện dấu tiếng Việt thành `?`: chạy `chcp 65001` trước, hoặc thêm `-Dstdout.encoding=UTF-8` (với `java ...`) / `set MAVEN_OPTS=-Dstdout.encoding=UTF-8` (với `exec:java`).

## Danh sách ví dụ

Package gốc: `com.tutorial.advanced`. Lệnh chạy: `mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.advanced.<package.Class>`.

| File / Class | Minh họa gì | Liên kết Phần trong file .md | `-Dexec.mainClass=` |
|---|---|---|---|
| `idempotency/IdempotencyKeyStoreDemo` | Idempotency key kiểu Stripe: 4 nhánh (mới / PROCESSING 409 / COMPLETED trả lại response cũ / khác payload 422), nhả key khi lỗi trước side effect, check-then-act đặt trùng 2 lệnh vs `putIfAbsent` (= `SET NX`) | `01-idempotency-va-retry-an-toan.md` Phần 2 (2.3), Phần 3 (3.1, 3.2, 3.5) | `com.tutorial.advanced.idempotency.IdempotencyKeyStoreDemo` |
| `idempotency/RetryBackoffJitterDemo` | Đỉnh sóng retry của 1.000 client: không jitter / full jitter / decorrelated; retry amplification (x4, x27) vs retry budget (x1,1) | `01-...` Phần 8 (8.3, 8.4), Phần 9 (9.1, 9.4) | `com.tutorial.advanced.idempotency.RetryBackoffJitterDemo` |
| `outbox/OutboxRelayDemo` (H2) | Dual-write mất event → outbox cùng transaction → relay crash sau publish gây trùng (at-least-once) → inbox khóa chính khử trùng trong cùng transaction | `02-outbox-inbox-cdc-nang-cao.md` Phần 1 (1.3), Phần 2, Phần 4 (4.3), Phần 6 | `com.tutorial.advanced.outbox.OutboxRelayDemo` |
| `outbox/OutboxWatermarkGapDemo` (H2) | Hai transaction thật: T1 chiếm id=1 nhưng commit muộn, relay `id > lastId` bỏ sót id=1 vĩnh viễn; relay dùng cờ `sent_at IS NULL` thì không | `02-...` Phần 2, mục 2.4 | `com.tutorial.advanced.outbox.OutboxWatermarkGapDemo` |
| `kafka/PartitionKeyOrderingDemo` | MiniKafka: không key thì thứ tự theo tài khoản bị đảo; key = custody giữ thứ tự; tăng 12 → 16 partition khi còn lag làm vỡ thứ tự | `03-kafka-nang-cao-van-hanh.md` Phần 3 (3.2, 3.5) | `com.tutorial.advanced.kafka.PartitionKeyOrderingDemo` |
| `kafka/OffsetCommitSemanticsDemo` | Commit offset trước xử lý + crash = mất; sau xử lý + crash = trùng; consumer idempotent = đúng một lần; rebalance giữa batch = trùng cả batch dở | `03-...` Phần 2 (2.3, 2.4), Phần 5 (5.1) | `com.tutorial.advanced.kafka.OffsetCommitSemanticsDemo` |
| `workqueue/HeadOfLineBlockingDemo` | Một tác vụ 500ms chặn cả queue FIFO; lane theo key thu hẹp HOL (custody chung lane vẫn bị chặn); timeout trên lane giải phóng lane | `04-work-queue-va-head-of-line-blocking.md` Phần 2 (2.3), Phần 3 (3.2, 3.3, 3.4) | `com.tutorial.advanced.workqueue.HeadOfLineBlockingDemo` |
| `lease/LeaseFencingDemo` | Lease TTL 15s, GC pause 20s: zombie ghi đè dữ liệu chủ mới (split-brain); fencing token ở storage chặn được | `05-dong-thoi-phan-tan-partitioning-lease.md` Phần 4 (4.2, 4.3), Phần 5 (5.2, 5.3) | `com.tutorial.advanced.lease.LeaseFencingDemo` |
| `lease/ConsistentHashingDemo` | 4 → 5 instance: modulo di chuyển ~80% key, consistent hashing ~20%; virtual node cân tải; `Math.abs(Integer.MIN_VALUE)` vẫn âm | `05-...` Phần 2 (2.2, 2.3) | `com.tutorial.advanced.lease.ConsistentHashingDemo` |
| `resilience/LoadSheddingDemo` | Quá tải gấp đôi: queue vô hạn làm phần lớn công việc thành công cốc (xong sau khi client timeout); giới hạn L = 8 + 503 sớm giữ goodput ≈ năng lực | `06-resilience-va-chiu-tai.md` Phần 1 (1.2, 1.5), Phần 5 (5.1, 5.3, 5.6) | `com.tutorial.advanced.resilience.LoadSheddingDemo` |
| `resilience/TokenBucketRateLimiterDemo` | Token bucket theo tài khoản: burst 10, nạp 5/giây; bot không làm ảnh hưởng tài khoản khác | `06-...` Phần 6 (6.1, 6.3, 6.6) | `com.tutorial.advanced.resilience.TokenBucketRateLimiterDemo` |
| `resilience/TimeoutBudgetDemo` | Tầng trong retry 3 × 2s vượt timeout 3s của tầng ngoài → 3s công cốc; truyền deadline thì dừng đúng lúc, downstream từ chối request đã quá hạn | `06-...` Phần 2, mục 2.4 | `com.tutorial.advanced.resilience.TimeoutBudgetDemo` |
| `resilience/AdaptiveConcurrencyDemo` | AIMD tự bám năng lực thật thay đổi 40 → 15 → 30 (răng cưa) | `06-...` Phần 5, mục 5.5 | `com.tutorial.advanced.resilience.AdaptiveConcurrencyDemo` |
| `cache/CacheAsideRaceDemo` | Race "stale set" của cache-aside tái hiện tất định bằng latch; sửa bằng put-if-newer theo version | `07-du-lieu-phan-tan-cache-cqrs.md` Phần 4 (4.2, 4.5) | `com.tutorial.advanced.cache.CacheAsideRaceDemo` |
| `cache/CacheStampedeSingleFlightDemo` | 100 thread cùng miss: 100 truy vấn DB vs single-flight 1 truy vấn | `07-...` Phần 5 (5.1, 5.2) | `com.tutorial.advanced.cache.CacheStampedeSingleFlightDemo` |
| `cache/CqrsReadModelDemo` | Projector ngây thơ sai khi event trùng/đến muộn; projector theo version + event full-state đúng; read-your-writes bằng version token | `07-...` Phần 1 (1.4), Phần 2 (2.3, 2.5), Phần 3 (3.4) | `com.tutorial.advanced.cache.CqrsReadModelDemo` |

Test tương ứng (trong `src/test/java/com/tutorial/advanced/...`): `IdempotencyAndRetryTest`, `OutboxInboxTest`, `KafkaSemanticsTest`, `HeadOfLineBlockingTest`, `LeaseAndPartitioningTest`, `ResilienceTest`, `CacheAndCqrsTest`.

> "Lưu offset cùng transaction với state" (file 02 Phần 5) được mô phỏng kỹ trong module `14-du-an-oms/examples` (write-behind + offset của ORS), nên không lặp lại ở đây.

## Thứ tự gợi ý và một thí nghiệm "chọc ngoáy" nổi bật cho mỗi ví dụ

1. **IdempotencyKeyStoreDemo**: bỏ dòng `store.remove(key, claim)` ở nhánh lỗi → retry sau lỗi 503 nhận 409 mãi mãi (đúng sai lầm của CoreGW giữ key 24h).
2. **RetryBackoffJitterDemo**: đổi số tầng thành 4 → tải tầng đáy x81, hiểu vì sao "chỉ retry ở một tầng".
3. **OffsetCommitSemanticsDemo**: đổi `CRASH_AT` và batch size, quan sát số message trùng tối đa = số message giữa hai lần commit.
4. **PartitionKeyOrderingDemo**: drain partition cũ trước khi tăng partition → thứ tự được giữ (cách "drain trước" của 3.5).
5. **OutboxRelayDemo**: đổi thứ tự trong `relayOnce` thành "đánh dấu sent_at rồi mới publish" → crash ở giữa làm MẤT event.
6. **OutboxWatermarkGapDemo**: cho T1 commit trước lượt poll đầu → không mất gì; lỗi này chỉ xuất hiện khi hai transaction chồng lấn.
7. **HeadOfLineBlockingDemo**: đổi 8 lane thành `newFixedThreadPool(8)` → hết HOL nhưng mất thứ tự theo custody.
8. **LeaseFencingDemo**: giảm GC pause xuống 10s (< TTL) → không xung đột; rồi tự hỏi: client có đảm bảo được điều đó không?
9. **ConsistentHashingDemo**: bỏ `mix()` → điểm trên vòng tròn dồn cục, tải lệch.
10. **LoadSheddingDemo**: tăng limit lên 40 → lệnh được nhận chờ 500ms > timeout, công cốc quay lại; chọn limit bằng Little's Law.
11. **TokenBucketRateLimiterDemo**: dùng một bucket chung → bot làm tài khoản thường bị 429.
12. **TimeoutBudgetDemo**: đổi timeout CoreGW thành 7000ms → bản không deadline hết lãng phí (quy tắc 1 của 2.4).
13. **AdaptiveConcurrencyDemo**: đổi hệ số giảm 0.5 thành 0.9 → phản ứng rất chậm khi năng lực tụt.
14. **CacheAsideRaceDemo**: ở bản version, cho writer DEL thay vì put-if-newer → stale set quay lại (cảnh báo của 4.5).
15. **CacheStampedeSingleFlightDemo**: cho loader ném exception → mọi thread đang chờ nhận lỗi ngay, không treo.
16. **CqrsReadModelDemo**: giao stream đúng thứ tự → projector ngây thơ cũng đúng; bug chỉ lộ khi có trùng/đảo.
