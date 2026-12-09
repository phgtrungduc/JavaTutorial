# 09-microservices – Code mẫu Resilience4j, Outbox, Idempotent consumer, Saga

Module này minh họa các pattern "phân tán" trong `01-microservices-spring-cloud.md` và `02-messaging-distributed-transaction.md` mà **không cần Kafka, Redis hay nhiều service thật**:

- **Resilience4j**: bốn chương trình `main` dùng thư viện lõi (không Spring) để thấy rõ từng cơ chế: circuit breaker, retry + backoff + jitter, bulkhead, time limiter. Thêm một test Spring dùng annotation `@Retry` / `@CircuitBreaker` (thứ tự áp dụng, fallback, bẫy self-invocation).
- **Transactional Outbox + polling relay + consumer idempotent**: JPA/H2, broker giả lập trong bộ nhớ có offset và consumer group giống Kafka. Test chứng minh at-least-once (gửi trùng) và chống trùng bằng bảng `processed_message`.
- **Saga orchestration có compensation**: đặt lệnh → giữ tiền → gửi sàn; sàn từ chối thì hoàn tiền. Trạng thái saga lưu trong DB.

## Cách chạy

```bash
# Toàn bộ test (chạy từ thư mục gốc repo)
mvn -q -f 09-microservices/examples/pom.xml test

# Một test class
mvn -q -f 09-microservices/examples/pom.xml test -Dtest=OutboxPatternTest

# Một chương trình main (Resilience4j thuần)
mvn -q -f 09-microservices/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.microservices.resilience.CircuitBreakerDemo
```

- **IntelliJ**: mở `pom.xml` ở thư mục gốc repo, rồi bấm nút Run cạnh `main` hoặc cạnh tên test.
- Các `main` phụ thuộc thư viện Resilience4j nên **không chạy được** bằng `java File.java` (source-file mode). Hãy dùng Maven hoặc IntelliJ.
- **Windows bị lỗi dấu tiếng Việt** trên console: đặt `MAVEN_OPTS=-Dstdout.encoding=UTF-8` trước khi chạy `mvn`.

## Các ví dụ

| File/Class | Minh họa gì | Phần trong file .md | Lệnh chạy |
|---|---|---|---|
| `resilience/CircuitBreakerDemo` (main) | CLOSED → OPEN → HALF_OPEN → CLOSED, in từng call: trạng thái, failure rate, số lần thật sự gọi sàn; lỗi nghiệp vụ được `ignoreExceptions` | 01, Phần 8.1–8.2 | `exec:java -Dexec.mainClass=com.tutorial.microservices.resilience.CircuitBreakerDemo` |
| `resilience/RetryBackoffDemo` (main) | Exponential backoff + jitter (bảng mẫu khoảng chờ); không retry lỗi nghiệp vụ; hết số lần thử | 01, Phần 8.4 | `...resilience.RetryBackoffDemo` |
| `resilience/BulkheadDemo` (main) | 8 request đồng thời, bulkhead 3: 3 qua, 5 bị từ chối; bulkhead của dependency khác vẫn phục vụ | 01, Phần 8.5 | `...resilience.BulkheadDemo` |
| `resilience/TimeLimiterDemo` (main) | Cắt call chậm ở 500 ms; `cancelRunningFuture` interrupt luồng nền | 01, Phần 8.5–8.6 | `...resilience.TimeLimiterDemo` |
| `ResilienceAnnotationTest` (+ `resilience/MarketDataService`) | `@Retry` bọc ngoài `@CircuitBreaker`, fallback, mạch mở thì ngừng gọi sàn, self-invocation làm mất hết | 01, Phần 8.3 | `test -Dtest=ResilienceAnnotationTest` |
| `OutboxPatternTest` (+ package `outbox`) | Ghi order + outbox nguyên tử; relay chết sau khi gửi thì gửi lại (trùng eventId); consumer idempotent; consumer chết trước khi commit offset | 02, Phần 3, 6, 9 | `test -Dtest=OutboxPatternTest` |
| `OutboxSchedulerTest` | Relay chạy tự động bằng `@Scheduled`, Awaitility chờ outbox được đẩy hết | 02, Phần 9.3 | `test -Dtest=OutboxSchedulerTest` |
| `SagaOrchestrationTest` (+ package `saga`) | Happy path; sàn từ chối thì chạy giao dịch bù; không đủ tiền thì REJECTED; compensation idempotent | 02, Phần 7, 8 | `test -Dtest=SagaOrchestrationTest` |

## Thứ tự gợi ý và thí nghiệm "chọc ngoáy" nổi bật nhất

1. **CircuitBreakerDemo**: đổi `minimumNumberOfCalls(5)` thành `1`. Mạch mở ngay ở lỗi đầu tiên (1/1 = 100%).
2. **RetryBackoffDemo**: đổi `randomizationFactor` từ 0.5 về 0. Hết jitter, mọi client sẽ retry cùng một thời điểm (thundering herd).
3. **BulkheadDemo**: đổi `maxWaitDuration` thành 1500 ms. Request phải chờ chỗ trống thay vì bị từ chối ngay.
4. **TimeLimiterDemo**: thay `pool.submit` bằng `CompletableFuture.supplyAsync`. `cancel(true)` không interrupt được thread nữa.
5. **ResilienceAnnotationTest**: chuyển `fallbackMethod` từ `@Retry` sang `@CircuitBreaker`. Retry không còn chạy (client chỉ bị gọi 1 lần). Đã kiểm chứng.
6. **OutboxPatternTest**: trong `OutboxRelay`, thay eventId bằng `UUID.randomUUID()` mỗi lần gửi. Consumer không nhận ra trùng nữa.
7. **SagaOrchestrationTest**: bỏ kiểm tra `RELEASED` trong `CashService.release`. Gọi bù hai lần sẽ hoàn tiền hai lần.

Mỗi file có khối Javadoc đầu file ghi kết quả mong đợi và thêm vài thí nghiệm khác.

## Sơ đồ outbox trong code

```
OrderService.placeOrder()  ── 1 transaction ──▶ INSERT trade_orders + INSERT outbox
OutboxRelay (@Scheduled 200ms, hoặc test gọi tay)
   └─ đọc outbox chưa gửi ─▶ InMemoryBroker.send(topic, key=aggregateId, eventId=outbox.id) ─▶ đánh dấu publishedAt ─▶ commit
OrderStatsConsumer.pollOnce()
   └─ poll từ committed offset ─▶ [1 transaction: kiểm tra processed_message → cập nhật symbol_stats + ghi processed_message] ─▶ commit offset
```

Muốn đổi sang Kafka thật: thay `InMemoryBroker.send` bằng `KafkaTemplate.send(topic, key, payload).get()` (đợi broker ack rồi mới đánh dấu), và thay `pollOnce` bằng `@KafkaListener` với `AckMode.RECORD`/`MANUAL`. Logic chống trùng giữ nguyên. Xem 02, Phần 5.

## Service discovery và API Gateway (chỉ giải thích, không có code chạy)

Hai thứ này cần nhiều process chạy cùng lúc, nên module chỉ tóm tắt để đối chiếu với 01, Phần 4–5:

- **API Gateway (Spring Cloud Gateway)**: một cửa vào duy nhất cho client, chịu trách nhiệm route theo path (`/api/orders/**` → `lb://order-service`), xác thực JWT, rate limit, gắn correlation id. Gateway chạy trên WebFlux/Netty. Cấu hình route bằng YAML: `spring.cloud.gateway.routes[].predicates: Path=/api/orders/**`, `filters: StripPrefix=1`. Với OMS: client app/web chỉ biết `gateway`, còn `order-service`, `cash-service`, `market-data-service` nằm phía sau.
- **Service discovery**:
  - *Client-side* (Eureka + Spring Cloud LoadBalancer): service tự đăng ký với Eureka, client lấy danh sách instance rồi tự chọn (round-robin). `RestClient`/`WebClient` gắn `@LoadBalanced` thì gọi được `http://order-service/...`.
  - *Server-side* (Kubernetes Service): K8s cấp một DNS ổn định `order-service.oms.svc.cluster.local`, kube-proxy cân bằng tải tới các Pod đang Ready (dựa trên readiness probe, xem module 12). Trên K8s thường **không cần Eureka**.
- **Nối với code ở đây**: circuit breaker, retry và time limiter đặt ở phía *client gọi* (ví dụ `order-service` gọi `exchange-gateway`), không đặt ở gateway. Outbox và saga nằm *trong* từng service.

## Ghi chú

- Mỗi Spring test context có H2 riêng (không đặt `spring.datasource.url`, Boot tự sinh tên ngẫu nhiên), nên context có scheduler bật (`OutboxSchedulerTest`) không tranh dữ liệu với các test khác.
- `OutboxRelay.publishPending()` dùng `TransactionTemplate` thay vì `@Transactional`, vì nó được gọi từ `@Scheduled` method trong cùng class (self-invocation).
- Resilience4j 2.2.0 (`resilience4j-spring-boot3`) không nằm trong BOM của Boot nên version được ghi rõ trong `pom.xml`.
