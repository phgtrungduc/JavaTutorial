# 15.6. Resilience và chịu tải: khi hệ thống bị quá tải hoặc phụ thuộc bị chậm

> Mức độ ưu tiên: ⭐⭐⭐ (vòng senior gần như chắc chắn hỏi, thường dưới dạng tình huống sự cố) — Thời gian ôn đề xuất: 7–8 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Cascading failure và cạn thread pool](#phần-1-cascading-failure-và-cạn-thread-pool)
- [Phần 2: Timeout đúng cách và timeout budget](#phần-2-timeout-đúng-cách-và-timeout-budget)
- [Phần 3: Circuit breaker nâng cao](#phần-3-circuit-breaker-nâng-cao)
- [Phần 4: Bulkhead và chia connection pool theo downstream](#phần-4-bulkhead-và-chia-connection-pool-theo-downstream)
- [Phần 5: Load shedding và backpressure](#phần-5-load-shedding-và-backpressure)
- [Phần 6: Rate limiting phân tán](#phần-6-rate-limiting-phân-tán)
- [Phần 7: Graceful degradation và fallback](#phần-7-graceful-degradation-và-fallback)
- [Phần 8: Bảo vệ khi khởi động, scale và shutdown](#phần-8-bảo-vệ-khi-khởi-động-scale-và-shutdown)
- [Phần 9: Kiểm chứng bằng chaos engineering và load test](#phần-9-kiểm-chứng-bằng-chaos-engineering-và-load-test)
- [Phần 10: Case study từ các công ty lớn](#phần-10-case-study-từ-các-công-ty-lớn)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

> 📌 **Kiến thức nền cần có trước**: các trạng thái của circuit breaker, annotation `@CircuitBreaker`/`@Retry`/`@Bulkhead`, thứ tự áp dụng của Resilience4j, retry với exponential backoff và jitter đã được trình bày ở [09-microservices/01, Phần 8](../09-microservices/01-microservices-spring-cloud.md). Chủ đề retry an toàn (idempotency key, retry storm, retry budget) nằm ở [01-idempotency-va-retry-an-toan.md](01-idempotency-va-retry-an-toan.md). File này **không nhắc lại** những phần đó mà đi sâu vào các vấn đề chỉ lộ ra khi chạy production: tính toán dung lượng, cấu hình sai đơn vị, pool dùng chung, quá tải và cách hệ thống "tự cứu mình".

## Checklist kiến thức cần nắm

Sau khi học xong file này, bạn nên tự kiểm tra xem mình đã làm được những việc sau chưa:

- [ ] Giải thích được bằng số liệu vì sao một dependency **chậm** nguy hiểm hơn một dependency **chết**, dùng Little's Law (`L = λ × W`).
- [ ] Tự tính được số thread hoặc số connection cần cho một luồng gọi khi biết throughput và latency, và biết timeout giới hạn "trường hợp xấu nhất" như thế nào.
- [ ] Phân biệt được connect timeout, connection acquire timeout, read/socket timeout, response timeout và timeout tổng của cả lời gọi.
- [ ] Giải thích được timeout budget và deadline propagation, biết gRPC truyền deadline qua header `grpc-timeout` ra sao.
- [ ] Nhận ra được bẫy `new ReadTimeoutHandler(20000)` của Netty (đơn vị mặc định là **giây**) và cấu hình đúng timeout cho WebClient, RestClient, OpenFeign.
- [ ] Cấu hình được circuit breaker chỉ đếm lỗi hạ tầng bằng `record-exceptions`, `ignore-exceptions`, `record-failure-predicate`, `record-result-predicate`.
- [ ] Biết vì sao nên có một circuit breaker riêng cho từng downstream, và khi nào dùng API lập trình (`CircuitBreakerRegistry`, `Decorators`) thay cho annotation.
- [ ] Phân biệt được fallback hợp lý với fallback nguy hiểm (che giấu lỗi ở thao tác ghi).
- [ ] So sánh được `SemaphoreBulkhead` với `ThreadPoolBulkhead`, và giải thích được vì sao bulkhead lớn hơn tài nguyên thật là vô nghĩa.
- [ ] Mô tả được sự cố "pool dùng chung cạn → timeout → breaker của downstream khỏe bị mở", và cách chia pool theo downstream bằng Reactor Netty `ConnectionProvider` hoặc Apache HttpClient 5.
- [ ] Giải thích được load shedding, criticality, queue có giới hạn, adaptive concurrency limit (Vegas, Gradient2), CoDel và adaptive LIFO.
- [ ] So sánh được token bucket, leaky bucket, fixed window, sliding window log, sliding window counter; tự viết được token bucket bằng Redis + Lua.
- [ ] Biết đặt rate limit ở gateway hay ở service, theo user hay theo tenant, và trả về 429 hay 503.
- [ ] Thiết kế được graceful degradation: feature flag, stale cache, static fallback.
- [ ] Giải thích được thundering herd khi restart, JVM warm-up, slow start, readiness vs liveness, graceful shutdown.
- [ ] Kể được các công cụ chaos engineering và load test, biết thế nào là game day.
- [ ] Kể đúng được ít nhất 3 case study thật: Netflix (Hystrix → concurrency-limits), Amazon Builders' Library, Google SRE, Stripe, Facebook "Fail at Scale", sự cố AWS us-east-1 tháng 12/2021, sự cố Slack ngày 22/02/2022.

---

## Phần 1: Cascading failure và cạn thread pool

### 1.1. Bài toán: một service phụ chậm làm sập cả trang thanh toán

Hình dung một hệ thống thương mại điện tử có service `checkout-api` chạy Spring Boot MVC trên Tomcat. Mỗi request thanh toán gọi ba service khác:

```
                        ┌──▶ pricing-service         (p99 = 40 ms)
Client ──▶ checkout-api ┼──▶ inventory-service       (p99 = 30 ms)
  400 req/s  (Tomcat    └──▶ recommendation-service  (p99 = 50 ms, chỉ để gợi ý "mua kèm")
           200 thread)
```

Một buổi tối có flash sale, `recommendation-service` bị chậm do database của nó bị khóa bảng. Nó **không chết**: vẫn nhận kết nối, vẫn trả lời, chỉ là mỗi request mất 5 giây thay vì 50 ms. Mười phút sau, toàn bộ trang thanh toán không truy cập được, dù pricing và inventory hoàn toàn khỏe. Một tính năng "gợi ý mua kèm" không ai quan tâm lắm đã làm mất doanh thu của cả buổi flash sale.

Đây chính là **cascading failure** (lỗi lan dây chuyền): lỗi ở một thành phần lan ngược lên những thành phần gọi nó, rồi lan tiếp sang những phần không liên quan. Phần 8.1 của file microservices đã kể hiện tượng này. Ở đây ta sẽ làm điều mà interviewer senior muốn thấy: **tính bằng số** để hiểu chính xác vì sao nó xảy ra và cần bao nhiêu tài nguyên để chịu được.

### 1.2. Công cụ tính toán: Little's Law

**Little's Law** là một định luật của lý thuyết hàng đợi, phát biểu rất đơn giản:

```
L = λ × W

L = số request đang nằm trong hệ thống cùng một lúc (concurrency, "đang xử lý dở")
λ = tốc độ request đi vào (throughput, request/giây)
W = thời gian trung bình mỗi request nằm trong hệ thống (latency, giây)
```

> 💡 **Hình dung đời thường**: một quán cà phê mỗi phút có 2 khách bước vào (λ = 2/phút), mỗi khách ngồi trung bình 30 phút (W = 30). Vậy lúc nào trong quán cũng có khoảng 2 × 30 = 60 khách (L = 60). Nếu bỗng nhiên khách ngồi lâu gấp đôi (60 phút) mà lượng khách vào không đổi, quán cần 120 chỗ ngồi. Quán chỉ có 80 ghế thì 40 người phải đứng chờ ở cửa, và hàng chờ ngày càng dài.

Định luật này đúng cho mọi hệ thống ổn định, không cần biết phân phối của request. Trong backend, "chỗ ngồi" chính là **thread** của Tomcat, **connection** trong pool của HTTP client hay của DB.

### 1.3. Áp số vào bài toán

**Lúc bình thường.** `checkout-api` nhận 400 req/s. Giả sử mỗi request gọi tuần tự ba downstream, tổng latency khoảng 120 ms (0,12 giây).

```
Số thread Tomcat đang bận = 400 × 0,12 = 48 thread   (trên tổng 200, còn dư nhiều)
Số call đang chờ recommendation = 400 × 0,05 = 20
```

**Khi recommendation chậm 5 giây và không có timeout.** Latency mỗi request thành khoảng 5,07 giây.

```
Số thread cần = 400 × 5,07 ≈ 2028 thread
Số thread có  = 200
```

Hệ thống cần gấp 10 lần số thread đang có. Diễn biến theo thời gian:
1. Sau khoảng 0,5 giây (200 thread / 400 req/s), cả 200 thread đều đang đứng chờ recommendation.
2. Lúc này `checkout-api` chỉ phục vụ được tối đa 200 / 5,07 ≈ 39 req/s. 361 req/s còn lại phải xếp hàng trong **accept queue** của Tomcat (`server.tomcat.accept-count`, mặc định 100), rồi tràn ra ngoài: client bị timeout hoặc bị từ chối kết nối.
3. Những request **không hề cần** recommendation, ví dụ `GET /orders/123` hay cả `/actuator/health`, cũng không có thread để chạy. Health check fail, load balancer rút instance ra, tải dồn sang các instance còn lại, và chúng sập theo y hệt.
4. Các service gọi `checkout-api` (ví dụ API gateway, mobile BFF) cũng bắt đầu bị giữ thread. Lỗi lan lên trên.

**Khi recommendation chết hẳn (connection refused).** Một lần kết nối bị từ chối chỉ mất khoảng 1 ms.

```
Số thread bị giữ vì recommendation = 400 × 0,001 = 0,4 thread
```

Gần như không tốn gì. Request vẫn trả về nhanh, chỉ thiếu phần gợi ý. Đây là con số giải thích câu nói nổi tiếng: **"dependency chậm nguy hiểm hơn dependency chết"**. Cái chết "sạch sẽ" trả lại tài nguyên ngay; sự chậm chạp giữ tài nguyên của bạn làm con tin.

### 1.4. Cách làm ngây thơ và vì sao hỏng

**Ngây thơ 1: "Tăng thread pool lên 2000 là xong."** Mỗi platform thread của Java chiếm stack mặc định khoảng 1 MB (bộ nhớ ảo, phần thực dùng ít hơn) cùng chi phí context switch. Quan trọng hơn: 2000 thread đang chờ sẽ mở 2000 kết nối tới recommendation-service vốn đang ốm, làm nó càng chậm hơn. Bạn chỉ đẩy điểm sập lùi lại vài giây.

**Ngây thơ 2: "Chuyển sang virtual thread (Java 21) thì không lo cạn thread."** Đúng là virtual thread rẻ, có thể có hàng trăm nghìn cái. Nhưng Little's Law vẫn đúng: 2028 request đang dở dang vẫn cần 2028 **connection** tới recommendation, 2028 khối bộ nhớ chứa request, và chúng vẫn dồn sang một service đang ốm. Nút thắt chỉ dời từ thread pool sang connection pool, heap, hoặc chính downstream. Virtual thread giải quyết chi phí của việc *chờ*, không giải quyết việc *chờ quá lâu*.

**Ngây thơ 3: "Thêm retry cho chắc."** Retry khi downstream chậm làm `W` còn lớn hơn và nhân `λ` vào downstream lên. Xem [01-idempotency-va-retry-an-toan.md](01-idempotency-va-retry-an-toan.md) về retry storm.

### 1.5. Giải pháp: giới hạn W và giới hạn L

Little's Law gợi ý trực tiếp hai đòn bẩy:

1. **Giới hạn W bằng timeout.** Nếu đặt timeout 300 ms cho recommendation, thì trường hợp xấu nhất mỗi request giữ thread thêm tối đa 0,3 giây. Số thread bị recommendation chiếm tối đa là 400 × 0,3 = 120. Vẫn còn 80 thread cho phần còn lại. Hệ thống chậm đi nhưng sống sót. (Phần 2)
2. **Giới hạn L bằng bulkhead.** Cho recommendation tối đa 20 call đồng thời. Call thứ 21 bị từ chối ngay, chuyển sang fallback "không có gợi ý". Dù recommendation chậm đến đâu, nó không chiếm quá 20 thread. (Phần 4)
3. **Cắt hẳn W về gần 0 bằng circuit breaker.** Khi tỉ lệ call chậm vượt ngưỡng, breaker mở, mọi call bị từ chối trong vài micro giây. Tình huống "chậm" được biến thành tình huống "chết sạch sẽ", vốn rẻ hơn nhiều. (Phần 3)
4. **Giảm λ đi vào khi quá tải bằng load shedding.** Nếu chính `checkout-api` nhận quá nhiều, từ chối sớm phần vượt quá thay vì nhận hết rồi chết. (Phần 5)

```
               ┌──────── Load shedding: giảm λ đầu vào ────────┐
Client ──▶ [checkout-api]                                      │
               │  Bulkhead: chặn L cho từng downstream          │
               │  Timeout: chặn W                               │
               │  Circuit breaker: biến "chậm" thành "fail fast"│
               └──▶ recommendation-service (đang chậm)          │
```

### 1.6. Ai đang dùng

Tài liệu gốc của Hystrix (Netflix) mô tả đúng kịch bản này: một dependency trong hàng chục dependency bị latency cao có thể làm bão hòa toàn bộ thread của ứng dụng trong vài giây, và đó là lý do Netflix tạo ra Hystrix với ý tưởng cô lập mỗi dependency. Chương "Addressing Cascading Failures" của cuốn Google SRE coi việc cạn tài nguyên (thread, memory, file descriptor) là nguyên nhân hàng đầu của cascading failure.

> **Khi phỏng vấn, trả lời gọn như sau:** "Theo Little's Law, số request đang dở dang bằng throughput nhân latency. Với 400 req/s và downstream chậm từ 50 ms lên 5 giây, tôi cần khoảng 2000 thread trong khi Tomcat chỉ có 200, nên sau nửa giây toàn bộ thread bị giữ và cả những endpoint không liên quan cũng chết. Dependency chết thì connection refused trong 1 ms, gần như không tốn thread, nên chậm nguy hiểm hơn chết. Cách xử lý là chặn W bằng timeout, chặn L bằng bulkhead cho từng downstream, dùng circuit breaker có slow-call threshold để biến chậm thành fail fast, và load shedding ở cửa vào. Virtual thread không giải quyết được vì nút thắt chỉ chuyển sang connection pool và downstream."

---

## Phần 2: Timeout đúng cách và timeout budget

### 2.1. Bài toán: "đã đặt timeout rồi mà sao vẫn treo?"

Một team cấu hình WebClient gọi pricing-service như sau, với ý định "timeout 20 giây":

```java
// ❌ CẤU HÌNH SAI, gặp rất nhiều trong code thật
HttpClient httpClient = HttpClient.create()
        .doOnConnected(conn -> conn
                .addHandlerLast(new ReadTimeoutHandler(20000))    // tưởng là 20000 ms
                .addHandlerLast(new WriteTimeoutHandler(20000)));
```

Hôm pricing-service gặp sự cố, các request treo hàng giờ liền. Nguyên nhân: constructor `ReadTimeoutHandler(int timeoutSeconds)` của Netty nhận đơn vị **giây**. `20000` nghĩa là 20000 giây, tức khoảng 5,5 giờ. Code chạy, không có cảnh báo gì, review cũng khó phát hiện vì con số "trông giống mili giây".

Cùng file đó, một dòng khác lại dùng mili giây:

```java
.option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 2000)   // đơn vị là ms, ghi rõ trong tên
```

Bài học đầu tiên: **mỗi thư viện, mỗi property có đơn vị khác nhau**. HikariCP `connectionTimeout` tính bằng ms, Netty `ReadTimeoutHandler(int)` tính bằng giây, Spring Boot property kiểu `Duration` chấp nhận `2s`/`500ms`. Luôn dùng kiểu có đơn vị rõ ràng (`Duration`, `TimeUnit`) thay vì số trần.

```java
// ✅ ĐÚNG: ghi rõ đơn vị
new ReadTimeoutHandler(2000, TimeUnit.MILLISECONDS)
```

### 2.2. Có bao nhiêu loại timeout trong một lời gọi HTTP?

Một lời gọi HTTP từ service A sang B đi qua nhiều giai đoạn, mỗi giai đoạn có thể bị kẹt theo cách riêng:

```
 A muốn gọi B
   │
   ├─(1) Lấy connection từ pool ......... connection acquire / request timeout
   │      (pool đang hết connection rảnh thì phải đứng chờ)
   ├─(2) Mở TCP (+ TLS) nếu cần ......... connect timeout
   │      (B không tồn tại, firewall nuốt gói SYN)
   ├─(3) Gửi request
   ├─(4) Chờ byte đầu tiên của response .. response timeout
   ├─(5) Đọc từng đoạn body ............. read / socket timeout
   │      (khoảng lặng tối đa GIỮA hai lần nhận dữ liệu)
   └─(6) Toàn bộ thao tác, kể cả retry ... call timeout / deadline tổng
```

Giải thích từng loại:

- **Connection acquire timeout** (Apache HttpClient gọi là `connectionRequestTimeout`, Reactor Netty gọi là `pendingAcquireTimeout`): thời gian tối đa đứng chờ để mượn được một connection từ pool. Loại này **hay bị quên nhất** và là thủ phạm của sự cố ở Phần 4.4. Reactor Netty mặc định chờ tới 45 giây.
- **Connect timeout**: thời gian tối đa để bắt tay TCP. Trong cùng data center, kết nối thường mất dưới 1 ms, nên đặt 200 ms đến 1 giây là đủ. Không có connect timeout, nếu firewall lặng lẽ "nuốt" gói SYN, hệ điều hành có thể thử lại SYN nhiều lần và lời gọi treo khá lâu (trên Linux, cỡ hàng chục giây đến vài phút tùy cấu hình `tcp_syn_retries`).
- **Read / socket timeout**: khoảng thời gian **im lặng** tối đa giữa hai lần nhận dữ liệu. Đây là điểm nhiều người hiểu sai: socket timeout 2 giây **không** có nghĩa là cả response phải về trong 2 giây. Một server "nhỏ giọt" mỗi 1,5 giây gửi một byte có thể giữ kết nối vô hạn mà không chạm timeout.
- **Response timeout**: ở Reactor Netty, `responseTimeout` là khoảng thời gian tối đa giữa các lần đọc ở tầng mạng kể từ khi gửi xong request; ở Apache HttpClient 5 là `responseTimeout`. Ý nghĩa cụ thể khác nhau giữa thư viện, nên phải đọc Javadoc.
- **Call timeout / deadline tổng**: giới hạn cho cả lời gọi bao gồm mọi lần retry. Đây là con số thật sự bảo vệ bạn theo Little's Law. Với WebClient, dùng `Mono.timeout(...)`; với code đồng bộ, dùng `TimeLimiter` của Resilience4j hoặc `CompletableFuture.orTimeout(...)`.

> 💡 **Hình dung đời thường**: bạn gọi điện cho tổng đài. "Connect timeout" là đổ chuông bao lâu thì cúp. "Read timeout" là nhân viên im lặng bao lâu thì cúp. "Call timeout" là cả cuộc gọi không được quá 10 phút, dù nhân viên vẫn đang nói đều đều. Chỉ có loại thứ ba chặn được người nói chuyện lan man.

### 2.3. Cấu hình đúng cho WebClient, RestClient, OpenFeign

**WebClient (Reactor Netty)**:

```java
@Configuration
public class PricingClientConfig {

    @Bean
    WebClient pricingWebClient(WebClient.Builder builder) {
        HttpClient httpClient = HttpClient.create()
                // (2) connect timeout: đơn vị ms, ghi rõ trong tên option
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 500)
                // (4)(5) thời gian tối đa giữa các lần đọc sau khi gửi request
                .responseTimeout(Duration.ofMillis(800));

        return builder
                .baseUrl("http://pricing-service")
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .build();
    }
}

@Service
public class PricingGateway {
    private final WebClient client;
    public PricingGateway(WebClient pricingWebClient) { this.client = pricingWebClient; }

    public Mono<PriceDto> getPrice(String sku) {
        return client.get().uri("/prices/{sku}", sku)
                .retrieve()
                .bodyToMono(PriceDto.class)
                // (6) deadline tổng cho cả lời gọi: kể cả body nhỏ giọt cũng bị cắt
                .timeout(Duration.ofSeconds(1));
    }
}
```

**RestClient (Spring Framework 6.1+) với Apache HttpClient 5**:

```java
@Bean
RestClient inventoryRestClient(RestClient.Builder builder) {
    PoolingHttpClientConnectionManager cm = PoolingHttpClientConnectionManagerBuilder.create()
            .setDefaultConnectionConfig(ConnectionConfig.custom()
                    .setConnectTimeout(Timeout.ofMilliseconds(500))   // (2)
                    .setSocketTimeout(Timeout.ofMilliseconds(800))    // (5) khoảng lặng giữa 2 gói
                    .build())
            .setMaxConnTotal(50)
            .setMaxConnPerRoute(50)
            .build();

    CloseableHttpClient httpClient = HttpClients.custom()
            .setConnectionManager(cm)
            .setDefaultRequestConfig(RequestConfig.custom()
                    .setConnectionRequestTimeout(Timeout.ofMilliseconds(100)) // (1) chờ mượn connection
                    .setResponseTimeout(Timeout.ofMilliseconds(800))          // (4)
                    .build())
            .build();

    return builder
            .baseUrl("http://inventory-service")
            .requestFactory(new HttpComponentsClientHttpRequestFactory(httpClient))
            .build();
}
```

Ghi chú: các method trên thuộc API của Apache HttpClient 5.2+. Spring Boot từ 3.4 cũng có property chung cho HTTP client đồng bộ (nhóm `spring.http.client.*`), nhưng tên property đã thay đổi qua các bản 3.4, 3.5 và 4.0, nên trong code quan trọng hãy cấu hình tường minh như trên hoặc kiểm tra đúng tài liệu của phiên bản bạn dùng.

**OpenFeign (Spring Cloud OpenFeign 4.x)**:

```yaml
spring:
  cloud:
    openfeign:
      client:
        config:
          default:                 # áp dụng cho mọi Feign client
            connect-timeout: 500   # đơn vị: ms
            read-timeout: 2000     # đơn vị: ms
          pricing-service:         # ghi đè riêng cho client tên "pricing-service"
            read-timeout: 800
```

Lưu ý: hai property của Feign là **số nguyên mili giây**. Viết `read-timeout: 2s` sẽ lỗi binding.

**Spring Cloud Gateway** (route timeout): `spring.cloud.gateway.httpclient.connect-timeout` (ms, số nguyên) và `spring.cloud.gateway.httpclient.response-timeout` (kiểu `Duration`, ví dụ `5s`); có thể ghi đè từng route qua metadata `connect-timeout`, `response-timeout`. Các bản Spring Cloud Gateway mới (2025.x) chuyển property sang tiền tố `spring.cloud.gateway.server.webflux.*`, nhớ kiểm tra phiên bản.

### 2.4. Timeout budget: tầng ngoài phải lớn hơn tổng tầng trong

**Bài toán.** Chuỗi gọi như sau, mỗi team tự chọn timeout "cho an toàn":

```
Mobile app ──(timeout 10s)──▶ Gateway ──(3s)──▶ order-service ──(2s, retry 3 lần)──▶ inventory
```

Khi inventory chậm, order-service mất tới 2 × 3 = 6 giây (chưa tính backoff) cho một lời gọi. Nhưng gateway đã bỏ cuộc sau 3 giây và trả 504 cho app. Ba giây sau đó, order-service vẫn hì hục retry, đốt thread và đốt tải của inventory cho một kết quả **không còn ai chờ**. Google SRE gọi đây là lãng phí điển hình trong cascading failure.

**Quy tắc 1: timeout tầng ngoài ≥ tổng (timeout × số lần thử + backoff) của tầng trong**, cộng thêm thời gian xử lý của chính tầng đó. Nếu không thỏa được, giảm số lần retry ở tầng trong hoặc chỉ retry ở một tầng.

**Quy tắc 2: chọn giá trị timeout từ số liệu, không chọn bừa.** Bài "Timeouts, retries, and backoff with jitter" của Amazon Builders' Library gợi ý: xác định tỉ lệ "timeout oan" (false timeout) chấp nhận được, ví dụ 0,1%, rồi đặt timeout bằng percentile latency tương ứng (p99.9) của downstream, có cộng thêm biên.

**Quy tắc 3: truyền deadline xuống thay vì để mỗi tầng tự đặt.** Đây là **deadline propagation**:

```
Gateway nhận request lúc t=0, deadline = t + 2000 ms
  │  header: X-Request-Deadline: <epoch ms của t+2000>
  ▼
order-service (tại t=300 ms): còn 1700 ms. Gọi inventory với timeout = min(800, 1700 - 50)
  │  header: X-Request-Deadline giữ nguyên
  ▼
inventory (tại t=1950 ms): còn 50 ms, không đủ để làm gì có ích ⇒ trả lỗi ngay, không chạm DB
```

Các bước cụ thể:
1. Tầng ngoài cùng (gateway) quy định deadline tuyệt đối cho request.
2. Mỗi tầng đọc deadline, tính thời gian còn lại, và dùng `min(timeout riêng, thời gian còn lại - biên an toàn)` cho lời gọi tiếp theo.
3. Nếu thời gian còn lại ≤ 0 khi request vừa đến, tầng đó **bỏ qua ngay** thay vì xử lý một việc mà caller đã bỏ cuộc. Amazon gọi những request như vậy là công việc vô ích, và chương "Handling Overload" của Google SRE cũng khuyên kiểm tra deadline trước khi xử lý.

**gRPC có sẵn cơ chế này.** Client đặt deadline, thư viện chuyển thành header `grpc-timeout` gửi cùng request. Trong gRPC Java, deadline được gắn vào `io.grpc.Context`; khi server gọi tiếp một gRPC khác trong cùng context, deadline được truyền tự động.

```java
// Client đặt deadline 800 ms cho cả lời gọi
PriceReply reply = pricingStub
        .withDeadlineAfter(800, TimeUnit.MILLISECONDS)
        .getPrice(PriceRequest.newBuilder().setSku(sku).build());
// Hết hạn ⇒ StatusRuntimeException với Status.DEADLINE_EXCEEDED

// Phía server: kiểm tra trước khi làm việc nặng
Deadline deadline = Context.current().getDeadline();
if (deadline != null && deadline.isExpired()) {
    responseObserver.onError(Status.DEADLINE_EXCEEDED.asRuntimeException());
    return;
}
```

**HTTP/REST không có chuẩn chung**, nên bạn tự định nghĩa header (ví dụ `X-Request-Deadline` chứa epoch millis) kèm một filter đọc vào và một interceptor cho RestClient/WebClient ghi ra. Vì mỗi máy có đồng hồ lệch nhau một chút, một số hệ thống truyền "thời gian còn lại" (như `grpc-timeout`) thay vì thời điểm tuyệt đối.

```java
// Interceptor cho RestClient: ghi đè timeout theo deadline còn lại (minh họa ý tưởng)
public class DeadlineInterceptor implements ClientHttpRequestInterceptor {
    @Override
    public ClientHttpResponse intercept(HttpRequest req, byte[] body,
                                        ClientHttpRequestExecution exec) throws IOException {
        Long deadline = DeadlineHolder.get();          // đặt bởi một servlet Filter ở đầu request
        if (deadline != null) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 50) {                      // còn quá ít, không đáng gọi
                throw new DeadlineExceededException("deadline exceeded before calling " + req.getURI());
            }
            req.getHeaders().set("X-Request-Deadline", String.valueOf(deadline));
        }
        return exec.execute(req, body);
    }
}
```

### 2.5. Trade-off và giới hạn

- Timeout quá ngắn gây "timeout oan" khi downstream chỉ hơi chậm (GC pause, cold cache). Nếu kết hợp retry, timeout oan biến thành gấp đôi tải.
- Timeout quá dài thì không bảo vệ được gì (Little's Law).
- Timeout ở phía client **không dừng** công việc ở phía server. Server vẫn chạy câu SQL đến cùng. Vì vậy server cũng cần timeout riêng (query timeout, `@Transactional(timeout=...)`) và cơ chế kiểm tra deadline.
- Deadline propagation đòi hỏi mọi service cùng tuân thủ một quy ước, rất khó áp dụng cho hệ thống nhiều ngôn ngữ nếu không có framework chung (gRPC, service mesh).

### 2.6. Ai đang dùng

gRPC (xuất phát từ hệ thống RPC nội bộ Stubby của Google) coi deadline là khái niệm bắt buộc; tài liệu chính thức của gRPC khuyên luôn đặt deadline. Amazon Builders' Library có bài riêng về timeout, retry và jitter. Service mesh như Envoy/Istio cho phép đặt timeout và retry ở tầng hạ tầng, không cần sửa code.

> **Khi phỏng vấn, trả lời gọn như sau:** "Tôi phân biệt connect timeout, connection acquire timeout, read timeout là khoảng lặng giữa hai gói, và deadline tổng cho cả lời gọi kể cả retry; chỉ deadline tổng mới chặn được server trả nhỏ giọt. Tôi chọn giá trị theo p99.9 latency của downstream chứ không chọn bừa. Timeout tầng ngoài phải lớn hơn tổng thời gian thử của tầng trong, tốt nhất là truyền deadline xuống như gRPC làm với header grpc-timeout, để tầng dưới bỏ qua việc mà caller đã bỏ cuộc. Tôi cũng cẩn thận với đơn vị: `ReadTimeoutHandler(20000)` của Netty là 20000 giây chứ không phải mili giây, nên luôn dùng `Duration` hoặc `TimeUnit` tường minh."

---

## Phần 3: Circuit breaker nâng cao

### 3.1. Bài toán: breaker mở vì khách hàng nhập sai

Một payment-service gọi core-banking-service để trừ tiền. Team cấu hình breaker theo kiểu mặc định:

```java
@CircuitBreaker(name = "coreBanking", fallbackMethod = "debitFallback")
public DebitResult debit(DebitCommand cmd) {
    return coreBankingClient.debit(cmd);   // Feign: 4xx/5xx đều ném FeignException
}
```

Một buổi sáng có chương trình khuyến mãi, rất nhiều khách đặt lệnh vượt số dư. Core-banking trả `422 INSUFFICIENT_BALANCE` cho 60% request, hoàn toàn đúng nghiệp vụ. Nhưng Feign ném `FeignException` cho mọi status ≥ 400, Resilience4j mặc định coi **mọi exception** là lỗi, tỉ lệ lỗi vượt 50%, breaker mở. Trong 60 giây tiếp theo (`waitDurationInOpenState` mặc định), **cả những khách có đủ tiền** cũng không thanh toán được. Core-banking vẫn khỏe mạnh, nó chỉ đang nói "không" một cách lịch sự.

Tệ hơn nữa, `debitFallback` được viết với tham số `Throwable`, nên nó nuốt luôn cả lỗi 422 và trả cho người dùng câu "hệ thống đang bận", thay vì "số dư không đủ".

### 3.2. Nguyên tắc: breaker chỉ đếm lỗi hạ tầng

Circuit breaker trả lời câu hỏi "**downstream có đang khỏe không?**". Vậy chỉ những lỗi nói lên sức khỏe của downstream mới được tính:

| Loại kết quả | Ví dụ | Tính vào breaker? |
|---|---|---|
| Lỗi hạ tầng | connection refused, timeout, `IOException`, 500, 502, 503, 504 | **Có** |
| Lỗi nghiệp vụ / lỗi do caller | 400, 404, 409, 422, số dư không đủ, validation | **Không** (ignore) |
| Bị downstream chủ động hạn chế | 429 Too Many Requests | Tùy: thường không tính là "hỏng", nhưng nên giảm tải (backoff) |
| Lỗi do chính caller | pool của caller cạn, deadline đã hết trước khi gọi | **Không** (xem Phần 4.4) |

Resilience4j có bốn cơ chế để phân loại (đã kiểm tra trong `CommonCircuitBreakerConfigurationProperties` của Resilience4j):

- `record-exceptions`: danh sách exception được tính là lỗi. Khi đã khai báo danh sách này, **mọi exception khác được tính là thành công**.
- `ignore-exceptions`: danh sách exception không tính là lỗi cũng không tính là thành công, như thể call đó không tồn tại.
- `record-failure-predicate`: một class `Predicate<Throwable>`, cho phép quyết định theo nội dung exception (ví dụ đọc HTTP status bên trong).
- `record-result-predicate`: một class `Predicate<Object>` áp dụng cho **giá trị trả về** khi không có exception. Dùng khi client không ném exception mà trả về `ResponseEntity` có status 503.

```java
// Quyết định theo nội dung exception, không chỉ theo kiểu
public class InfraFailurePredicate implements Predicate<Throwable> {
    @Override
    public boolean test(Throwable t) {
        if (t instanceof RetryableException) return true;       // Feign bọc lỗi I/O, timeout vào đây
        if (t instanceof FeignException fe) {
            return fe.status() >= 500;                          // 4xx là lỗi nghiệp vụ, không tính
        }
        if (t instanceof WebClientResponseException w) {
            return w.getStatusCode().is5xxServerError();
        }
        if (t instanceof HttpServerErrorException) return true;  // 5xx từ RestClient/RestTemplate
        if (t instanceof ResourceAccessException) return true;   // I/O, timeout từ RestClient/RestTemplate
        return t instanceof IOException || t instanceof TimeoutException;
    }
}

// Áp dụng cho giá trị trả về (khi client cấu hình không ném exception)
public class Http5xxResultPredicate implements Predicate<Object> {
    @Override
    public boolean test(Object result) {
        return result instanceof ResponseEntity<?> r && r.getStatusCode().is5xxServerError();
    }
}
```

```yaml
resilience4j:
  circuitbreaker:
    instances:
      coreBanking:
        sliding-window-type: TIME_BASED
        sliding-window-size: 30                    # 30 giây gần nhất
        minimum-number-of-calls: 50
        failure-rate-threshold: 50
        slow-call-duration-threshold: 1s
        slow-call-rate-threshold: 60
        wait-duration-in-open-state: 15s
        permitted-number-of-calls-in-half-open-state: 5
        max-wait-duration-in-half-open-state: 10s  # kẹt ở HALF_OPEN quá 10s thì quay về OPEN
        record-failure-predicate: com.example.resilience.InfraFailurePredicate
        record-result-predicate: com.example.resilience.Http5xxResultPredicate
        ignore-exceptions:
          - com.example.payment.InsufficientBalanceException
          - com.example.common.DeadlineExceededException
```

Với cấu hình này, 60% request bị 422 không làm thay đổi tỉ lệ lỗi. Chỉ khi core-banking trả 5xx, timeout hoặc mất kết nối, breaker mới phản ứng.

Ở phía fallback, cũng phải phân loại. Lỗi nghiệp vụ phải đi thẳng ra cho người dùng, chỉ lỗi hạ tầng mới được xử lý bằng fallback:

```java
// Fallback chỉ nhận đúng loại exception mình muốn xử lý.
// Lỗi nghiệp vụ (InsufficientBalanceException) không khớp ⇒ được ném tiếp ra ngoài.
private DebitResult debitFallback(DebitCommand cmd, CallNotPermittedException ex) {
    throw new ServiceUnavailableException("Core banking tạm thời không khả dụng", ex);
}
```

### 3.3. Mỗi downstream một breaker

Nếu dùng chung một breaker `externalCalls` cho mọi downstream, khi pricing hỏng, breaker mở và chặn luôn lời gọi tới inventory đang khỏe. Quy tắc: **một breaker cho mỗi downstream**, và với downstream lớn có endpoint đặc tính rất khác nhau (một endpoint đọc cache 5 ms, một endpoint báo cáo 3 giây), cân nhắc **một breaker cho mỗi nhóm endpoint**.

Một sắc thái nữa: breaker của Resilience4j nằm **trong bộ nhớ của từng instance**. 30 pod của `checkout-api` có 30 breaker độc lập, mỗi cái tự học tình trạng downstream. Điều này thường tốt (không cần đồng bộ), nhưng có hệ quả:
- Khi downstream có 10 instance và chỉ 1 instance hỏng, breaker ở cấp "service" thấy tỉ lệ lỗi chỉ 10%, không mở. Việc loại bỏ instance hỏng là nhiệm vụ của **outlier detection** ở load balancer (Envoy có tính năng outlier detection, loại host trả 5xx liên tiếp ra khỏi pool tạm thời), không phải của circuit breaker cấp service.
- Ở HALF_OPEN, 30 pod mỗi pod cho 5 call thử, tổng cộng 150 call thử dồn vào một downstream vừa mới hồi phục. Nên giữ `permitted-number-of-calls-in-half-open-state` nhỏ khi có nhiều replica.

### 3.4. API lập trình thay vì annotation

Annotation `@CircuitBreaker` chạy qua AOP proxy nên dính self-invocation (xem [04-spring-core/02, Phần 4](../04-spring-core/02-aop-proxy-transaction.md)). Ngoài ra annotation khó dùng khi **tên breaker phải tính lúc runtime**, ví dụ mỗi tenant hoặc mỗi đối tác thanh toán một breaker. Khi đó dùng trực tiếp `CircuitBreakerRegistry` mà Spring Boot starter đã tạo sẵn:

```java
@Service
public class PartnerPaymentGateway {

    private final CircuitBreakerRegistry cbRegistry;
    private final RetryRegistry retryRegistry;
    private final PartnerClient client;

    public PartnerPaymentGateway(CircuitBreakerRegistry cbRegistry,
                                 RetryRegistry retryRegistry,
                                 PartnerClient client) {
        this.cbRegistry = cbRegistry;
        this.retryRegistry = retryRegistry;
        this.client = client;
    }

    public PaymentStatus queryStatus(String partnerCode, String txId) {
        // Một breaker cho mỗi đối tác; dùng cấu hình chung tên "partner" khai báo trong YAML (configs.partner)
        CircuitBreaker cb = cbRegistry.circuitBreaker("partner-" + partnerCode, "partner");
        Retry retry = retryRegistry.retry("partner-" + partnerCode, "partner");

        Supplier<PaymentStatus> call = () -> client.queryStatus(partnerCode, txId);

        // Decorators (module resilience4j-all): thứ tự đọc từ trong ra ngoài
        return Decorators.ofSupplier(call)
                .withCircuitBreaker(cb)          // bọc trong
                .withRetry(retry)                // bọc ngoài breaker
                .withFallback(List.of(CallNotPermittedException.class),
                              ex -> PaymentStatus.UNKNOWN_RETRY_LATER)   // chỉ fallback khi mạch mở
                .get();
    }
}
```

Lợi ích của cách viết này: không phụ thuộc proxy, nhìn code là thấy thứ tự bọc, dễ unit test (truyền registry giả), và breaker động vẫn được export metric qua Micrometer vì nằm trong registry. Bản thân `CircuitBreaker` cũng có các hàm tĩnh như `CircuitBreaker.decorateSupplier(cb, supplier)` và method `cb.executeSupplier(supplier)` nếu bạn không cần `Decorators`.

### 3.5. Fallback hợp lý và fallback nguy hiểm

Fallback là "kế hoạch B" khi lời gọi thất bại. Câu hỏi để phân biệt: **nếu người dùng biết sự thật, họ có thấy bị lừa không?**

**Fallback hợp lý** (thao tác đọc, dữ liệu không quan trọng tuyệt đối):
- Gợi ý sản phẩm lỗi ⇒ trả danh sách "bán chạy" tĩnh.
- Không lấy được số lượng tồn kho chính xác ⇒ hiển thị "còn hàng" dựa trên cache 5 phút trước, và kiểm tra lại lúc đặt hàng.
- Không lấy được ảnh đại diện ⇒ dùng ảnh mặc định.

**Fallback nguy hiểm**:
- `debit()` lỗi ⇒ trả "SUCCESS" để "không làm phiền người dùng". Tiền chưa trừ nhưng đơn đã giao.
- Kiểm tra hạn mức rủi ro lỗi ⇒ mặc định "cho phép". Một sự cố nhỏ thành lỗ hổng tài chính.
- Kiểm tra quyền lỗi ⇒ mặc định "có quyền" (fail open ở chỗ phải fail closed).
- Fallback gọi sang một service khác cũng đang chịu tải: sự cố lan sang service thứ hai.

Với thao tác ghi, lựa chọn đúng thường là: báo lỗi rõ ràng (503 kèm `Retry-After`), hoặc ghi nhận yêu cầu vào trạng thái `PENDING` / vào hàng đợi để xử lý khi downstream hồi phục, cùng với cơ chế idempotency để xử lý lại an toàn.

### 3.6. Trade-off và giới hạn

- Breaker cần đủ lưu lượng để có ý nghĩa thống kê. Endpoint 1 request/phút với `minimum-number-of-calls: 50` gần như không bao giờ mở.
- Breaker mở là **mất chức năng** trong `waitDurationInOpenState`. Đặt quá dài thì hồi phục chậm; quá ngắn thì "flapping" (đóng mở liên tục).
- Breaker không thay được timeout: trong lúc breaker đang tích lũy thống kê, từng call chậm vẫn giữ thread. Phải có timeout trước.

### 3.7. Ai đang dùng

Pattern circuit breaker được Michael Nygard phổ biến trong cuốn *Release It!*. Netflix Hystrix là hiện thực nổi tiếng nhất, nay ở chế độ bảo trì; Resilience4j là lựa chọn được Spring Cloud Circuit Breaker hỗ trợ. Envoy có cả "circuit breaking" (giới hạn số connection/request đang chờ, thực chất gần với bulkhead) lẫn outlier detection.

> **Khi phỏng vấn, trả lời gọn như sau:** "Circuit breaker trả lời câu hỏi downstream có khỏe không, nên tôi chỉ cho nó đếm lỗi hạ tầng như timeout, 5xx, mất kết nối; lỗi nghiệp vụ như 422 số dư không đủ phải nằm trong ignore-exceptions, nếu không khuyến mãi đông khách là breaker mở và chặn cả người có tiền. Resilience4j cho phép phân loại bằng record-exceptions, ignore-exceptions, record-failure-predicate và record-result-predicate cho giá trị trả về. Mỗi downstream một breaker; khi tên breaker động hoặc cần tránh self-invocation tôi dùng CircuitBreakerRegistry và Decorators thay annotation. Fallback chỉ dùng cho thao tác đọc; thao tác ghi thì báo lỗi rõ hoặc đưa vào trạng thái chờ, không bao giờ giả vờ thành công."

---

## Phần 4: Bulkhead và chia connection pool theo downstream

### 4.1. Nhắc nhanh: hai loại bulkhead của Resilience4j

**Bulkhead** (vách ngăn tàu thủy) giới hạn số call **đồng thời** tới một downstream để nó không chiếm hết tài nguyên chung. Resilience4j có hai loại, và chọn sai loại là lỗi khá phổ biến:

- **`SemaphoreBulkhead`**: chỉ là một bộ đếm. Call vẫn chạy trên thread của người gọi (thread Tomcat, virtual thread, hay event loop). Khi đã đủ `max-concurrent-calls`, call mới chờ tối đa `max-wait-duration` (nên để `0` hoặc rất nhỏ) rồi bị từ chối bằng `BulkheadFullException`. Rẻ, đơn giản, hợp với cả code đồng bộ lẫn virtual thread.
- **`ThreadPoolBulkhead`**: mỗi downstream có một thread pool riêng cùng một hàng đợi có giới hạn (`core-thread-pool-size`, `max-thread-pool-size`, `queue-capacity`, `keep-alive-duration`). Call được đẩy sang pool đó và trả về `CompletableFuture`. Ưu điểm: thread gọi có thể bỏ đi sau timeout (kết hợp `TimeLimiter`), cô lập mạnh hơn. Nhược điểm: tốn thread, mất ThreadLocal (MDC, security context, transaction) khi chuyển thread, và chỉ áp dụng cho method trả `CompletionStage`.

```yaml
resilience4j:
  bulkhead:                       # SemaphoreBulkhead
    instances:
      recommendation:
        max-concurrent-calls: 20
        max-wait-duration: 0ms    # đầy thì từ chối ngay, không xếp hàng
  thread-pool-bulkhead:           # ThreadPoolBulkhead
    instances:
      reportExport:
        core-thread-pool-size: 4
        max-thread-pool-size: 8
        queue-capacity: 20        # hàng đợi CÓ GIỚI HẠN; đầy thì BulkheadFullException
        keep-alive-duration: 30s
```

> 💡 **Liên hệ .NET**: `SemaphoreBulkhead` giống `ConcurrencyLimiter` của `System.Threading.RateLimiting` (Polly v8 dùng nó cho chiến lược concurrency limiter). .NET gần như không có khái niệm `ThreadPoolBulkhead` vì `async/await` không giữ thread khi chờ I/O.

### 4.2. Bài toán: bulkhead "trên giấy"

Một service được cấu hình như sau (số liệu điển hình của cấu hình kiểu "đặt to cho chắc"):

```
Tomcat: server.tomcat.threads.max = 1000
Bulkhead cho downstream "ledger": max-concurrent-calls = 2000
Connection pool của HTTP client (dùng chung cho mọi downstream): max 200 connection
```

Hỏi: bulkhead 2000 bảo vệ được gì? Trả lời: **không gì cả**.
- Chỉ có tối đa 1000 thread Tomcat, nên không bao giờ có quá 1000 call đồng thời tới ledger. Bulkhead 2000 không bao giờ "đầy", nó chưa từng từ chối call nào.
- Giới hạn thật sự là pool 200 connection. Call thứ 201 không bị bulkhead từ chối ngay mà phải **đứng chờ trong pool** cho đến khi hết connection acquire timeout. Nghĩa là thay vì "fail fast", ta có "fail slow", đúng thứ bulkhead sinh ra để tránh.

Nguyên tắc: **bulkhead phải là giới hạn nhỏ nhất trên đường đi của call**, để nó là chỗ từ chối đầu tiên và từ chối nhanh. Thứ tự hợp lý:

```
bulkhead của downstream X  <  connection pool dành cho X  <  số thread xử lý request
```

### 4.3. Tính size bằng Little's Law

Giả sử `checkout-api` có số liệu đo được như sau (mỗi instance):

| Downstream | Lưu lượng gọi (λ) | p99 latency | Timeout |
|---|---|---|---|
| pricing | 400 call/s | 40 ms | 300 ms |
| inventory | 400 call/s | 30 ms | 300 ms |
| recommendation | 400 call/s | 50 ms | 200 ms |

Tính số connection đồng thời cần cho pricing:

```
Lúc bình thường (theo p99):   L = 400 × 0,04 = 16
Nhân hệ số dự phòng (x2):     ≈ 32  ⇒ chọn pool 32–40 connection
Trường hợp xấu nhất (W = timeout): 400 × 0,3 = 120
```

Có hai cách chọn, và đây là quyết định thiết kế cần giải thích được:
- **Size theo p99 có dự phòng (≈ 32–40)**: khi pricing chậm, pool đầy, bulkhead từ chối bớt phần vượt quá. Ta **chủ động mất một phần request** để bảo vệ thread của mình và không dồn thêm tải vào pricing đang ốm. Đây là lựa chọn thường được khuyên.
- **Size theo timeout (120)**: không từ chối request nào khi pricing chậm, nhưng chấp nhận giữ tới 120 thread, và đẩy gấp 3–4 lần số request đồng thời vào pricing đúng lúc nó yếu nhất.

Tương tự, recommendation (không quan trọng) nên được size chặt: 400 × 0,05 × 1,5 ≈ 30, kèm fallback "không có gợi ý".

Cuối cùng cộng lại để kiểm tra tổng: 40 (pricing) + 40 (inventory) + 30 (recommendation) = 110 call đồng thời tối đa ra ngoài, dưới mức 200 thread Tomcat, còn chỗ cho các endpoint khác.

### 4.4. Bài toán khó hơn: một pool dùng chung làm breaker mở oan

Đây là sự cố rất khó chẩn đoán trong production, vì mọi metric đều "nói dối":

```
                         ┌─ pool dùng chung: 100 connection ─┐
checkout-api ──────────▶ │  pricing  inventory  recommendation│
                         └────────────────────────────────────┘
```

Diễn biến từng bước:
1. Recommendation chậm lên 5 giây. Các call tới recommendation giữ connection lâu, dần dần chiếm cả 100 connection của pool chung.
2. Call tới **pricing** (đang hoàn toàn khỏe) không mượn được connection, phải chờ trong pool. Sau `pendingAcquireTimeout` (Reactor Netty) hoặc `connectionRequestTimeout` (Apache HttpClient), call bị ném exception kiểu "không lấy được connection" hoặc `TimeoutException`.
3. Breaker của pricing đang `record-exceptions: TimeoutException`. Nó ghi nhận một loạt "lỗi". Tỉ lệ lỗi vượt ngưỡng, **breaker của pricing mở**.
4. Dashboard hiện: "pricing circuit OPEN, pricing error rate 70%". Team pricing bị gọi dậy lúc 2 giờ sáng, xem log của pricing-service thì thấy... không có request nào lỗi, vì request thậm chí chưa tới được pricing.
5. Trong khi đó thủ phạm thật (recommendation) có khi breaker còn chưa mở vì nó không lỗi, chỉ chậm.

Có ba sửa đổi, nên làm cả ba:
1. **Chia pool theo downstream.** Recommendation có chậm đến đâu cũng chỉ làm cạn pool của chính nó.
2. **Không tính lỗi "không lấy được connection" vào breaker của downstream.** Đó là lỗi của chính caller. Đưa exception đó vào `ignore-exceptions` (hoặc loại trừ trong `record-failure-predicate`) và theo dõi nó bằng metric riêng của pool.
3. **Đặt bulkhead ≤ pool size** để bị từ chối ở bulkhead (`BulkheadFullException`, rõ nghĩa, tức thì) thay vì ở pool (chậm, mơ hồ).

### 4.5. Cấu hình pool riêng cho từng downstream

**Reactor Netty (WebClient)**: mỗi downstream một `ConnectionProvider` riêng.

```java
@Configuration
public class DownstreamClients {

    private WebClient buildClient(WebClient.Builder builder, String name, String baseUrl,
                                  int maxConnections, Duration responseTimeout) {
        ConnectionProvider provider = ConnectionProvider.builder(name)   // tên dùng cho metric
                .maxConnections(maxConnections)
                .pendingAcquireMaxCount(maxConnections)          // hàng chờ mượn connection CÓ GIỚI HẠN
                .pendingAcquireTimeout(Duration.ofMillis(50))    // chờ mượn tối đa 50 ms (mặc định 45 s!)
                .maxIdleTime(Duration.ofSeconds(20))             // nhỏ hơn idle timeout của server/LB
                .evictInBackground(Duration.ofSeconds(30))
                .metrics(true)                                   // export metric pool qua Micrometer
                .build();

        HttpClient http = HttpClient.create(provider)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 300)
                .responseTimeout(responseTimeout);

        return builder.clone()                                   // clone để không làm bẩn builder dùng chung
                .baseUrl(baseUrl)
                .clientConnector(new ReactorClientHttpConnector(http))
                .build();
    }

    @Bean WebClient pricingClient(WebClient.Builder b) {
        return buildClient(b, "pricing", "http://pricing-service", 40, Duration.ofMillis(300));
    }

    @Bean WebClient recommendationClient(WebClient.Builder b) {
        return buildClient(b, "recommendation", "http://recommendation-service", 30, Duration.ofMillis(200));
    }
}
```

Giải thích các tham số quan trọng:
- `maxConnections`: số connection tối đa của pool này. Mặc định Reactor Netty là `max(số CPU × 2, 16)`, dùng chung cho mọi host nếu bạn không tạo provider riêng.
- `pendingAcquireMaxCount`: số request được phép **xếp hàng** chờ connection. Vượt quá thì bị từ chối ngay. Đây là "queue có giới hạn" mà Phần 5 sẽ bàn.
- `pendingAcquireTimeout`: thời gian chờ tối đa trong hàng. Giá trị mặc định 45 giây là quá dài cho API trả lời trong vài trăm ms.
- `maxIdleTime`: đóng connection rảnh trước khi server hoặc load balancer ở giữa tự đóng nó, tránh lỗi "connection reset" khi dùng lại connection đã chết.

Ngoài ra, `ConnectionProvider.Builder` còn có `forRemoteHost(SocketAddress, spec -> ...)` để cấu hình riêng theo từng host trong cùng một provider.

**Apache HttpClient 5 (RestClient, Feign dùng `feign-hc5`)**: dùng giới hạn theo **route** (một route ≈ một host:port đích).

```java
PoolingHttpClientConnectionManager cm = PoolingHttpClientConnectionManagerBuilder.create()
        .setMaxConnTotal(150)          // tổng toàn pool
        .setMaxConnPerRoute(20)        // mặc định cho mỗi host chưa cấu hình riêng
        .setDefaultConnectionConfig(ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofMilliseconds(300))
                .setSocketTimeout(Timeout.ofMilliseconds(500))
                .build())
        .build();

// Giới hạn riêng cho từng downstream
cm.setMaxPerRoute(new HttpRoute(new HttpHost("http", "pricing-service", 80)), 40);
cm.setMaxPerRoute(new HttpRoute(new HttpHost("http", "inventory-service", 80)), 40);
cm.setMaxPerRoute(new HttpRoute(new HttpHost("http", "recommendation-service", 80)), 30);
```

Lưu ý: mặc định của `PoolingHttpClientConnectionManager` trong HttpClient 5 rất nhỏ (tổng 25, mỗi route 5). Nhiều sự cố "service chậm vô lý dưới tải" chỉ là do quên tăng con số này. Ngược lại, khi có service discovery phía client, mỗi instance của downstream là một route riêng, nên `maxPerRoute` × số instance mới là giới hạn thực tế cho cả downstream.

Cách triệt để nhất để chia pool vẫn là **mỗi downstream một bean client riêng**, mỗi bean một connection manager riêng. `maxPerRoute` hữu ích khi buộc phải dùng chung một client.

### 4.6. Trade-off và giới hạn

- Nhiều pool nhỏ tốn tổng số connection lớn hơn một pool chung (mất khả năng "mượn" chỗ trống của nhau). Đó là cái giá của cô lập.
- Số liệu sizing thay đổi theo thời gian (tính năng mới, traffic tăng). Cần dashboard metric pool (đang dùng, đang chờ, thời gian chờ) và xem lại định kỳ. Đây là động lực của adaptive concurrency ở Phần 5.
- Khi scale số pod, tổng số connection vào downstream = pool mỗi pod × số pod. 50 pod × 40 = 2000 connection có thể vượt khả năng của downstream (hoặc của DB phía sau nó).

### 4.7. Ai đang dùng

Hystrix của Netflix mặc định dùng thread pool riêng cho mỗi dependency (thread isolation), chính là bulkhead dạng thread pool. Bài "Fail at Scale" của Facebook mô tả việc mỗi client theo dõi số request đang bay tới từng service và đánh lỗi ngay khi vượt giới hạn, để một service không độc chiếm tài nguyên của client. Envoy có "circuit breaking" theo cluster với các ngưỡng `max_connections`, `max_pending_requests`, `max_requests`: về bản chất là bulkhead ở tầng proxy.

> **Khi phỏng vấn, trả lời gọn như sau:** "Bulkhead chỉ có tác dụng khi nó là giới hạn nhỏ nhất trên đường đi; đặt bulkhead 2000 trong khi Tomcat có 1000 thread và pool HTTP chỉ 200 thì nó không bao giờ từ chối gì, giới hạn thật nằm ở pool và call phải chờ chậm thay vì fail fast. Tôi size bằng Little's Law: throughput nhân p99 latency rồi nhân hệ số dự phòng, và cộng lại để chắc tổng nhỏ hơn số thread. Tôi chia connection pool theo downstream, vì pool dùng chung bị downstream chậm chiếm hết, khiến call tới downstream khỏe timeout khi chờ connection và breaker của nó mở oan. Lỗi không lấy được connection là lỗi của caller, tôi ignore khỏi breaker và theo dõi bằng metric pool riêng."

---

## Phần 5: Load shedding và backpressure

### 5.1. Bài toán: nhận hết thì chết hết

Một service `order-api` có năng lực thật sự là khoảng 1000 req/s (đo bằng load test). Lúc flash sale, traffic vọt lên 3000 req/s. Service không có cơ chế từ chối nào, nên:

1. Request được nhận hết, xếp hàng trong accept queue, trong executor queue, trong pool DB.
2. Latency của mọi request tăng từ 50 ms lên 10 giây vì phải chờ hàng.
3. Client (app, gateway) timeout sau 3 giây và **retry**. Lưu lượng thật đi vào giờ là 3000 request mới cộng với các lần retry.
4. Server vẫn cặm cụi xử lý những request mà client đã bỏ đi từ lâu. Mỗi giây server làm xong 1000 việc, nhưng phần lớn là việc vô ích: kết quả không còn ai nhận.
5. Số request thành công mà người dùng thực sự nhận được (Amazon gọi là **goodput**, phân biệt với throughput) rơi xuống gần 0, dù CPU vẫn chạy 100%.

> 💡 **Hình dung đời thường**: một phòng khám chỉ khám được 100 người/ngày nhưng phát 300 số thứ tự. Bệnh nhân số 250 chờ đến tối, bỏ về, mai quay lại lấy số mới. Bác sĩ khám cả ngày nhưng một nửa số lần gọi tên là gọi người đã về. Cách tốt hơn: phát đủ 100 số, người thứ 101 được báo ngay "hôm nay hết chỗ, mai quay lại" để họ đi làm việc khác.

**Load shedding** (cắt bớt tải) là chủ động từ chối phần request vượt quá năng lực, **càng sớm càng tốt và càng rẻ càng tốt**, để phần còn lại được phục vụ với latency bình thường.

### 5.2. Cách làm ngây thơ và vì sao hỏng

- **Queue vô hạn** (`Executors.newFixedThreadPool` dùng `LinkedBlockingQueue` không giới hạn): mọi thứ được nhận, latency tăng vô hạn, cuối cùng OutOfMemoryError. Queue không làm tăng năng lực, nó chỉ chuyển "từ chối" thành "chờ lâu rồi vẫn thất bại".
- **Autoscaling là đủ**: pod mới cần 30 giây đến vài phút để khởi động và warm-up (Phần 8). Trong khoảng đó, nếu không shed, pod cũ đã chết. Ngoài ra nút thắt có thể là DB, không scale theo pod được.
- **Rate limit cố định 1000 req/s**: con số "1000" chỉ đúng với một tổ hợp request nhất định. Khi tỉ lệ request nặng thay đổi, hoặc khi DB chậm, năng lực thật có thể chỉ còn 400. Rate limit tĩnh không biết điều đó.

### 5.3. Giải pháp 1: từ chối sớm với 503 và Retry-After

Cách đơn giản nhất: giới hạn số request **đang xử lý** (concurrency) ở cửa vào. Đầy thì trả `503 Service Unavailable` kèm header `Retry-After` ngay lập tức, không chạm vào DB hay logic nghiệp vụ.

```java
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)   // chạy sớm, trước security nặng, trước controller
public class ConcurrencyShedFilter extends OncePerRequestFilter {

    // Con số lấy từ load test: năng lực ổn định × latency mục tiêu (Little's Law)
    private final Semaphore permits = new Semaphore(150);
    private final Counter shedCounter;

    public ConcurrencyShedFilter(MeterRegistry registry) {
        this.shedCounter = registry.counter("http.server.requests.shed");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res,
                                    FilterChain chain) throws ServletException, IOException {
        if (!permits.tryAcquire()) {                 // không chờ: đầy là từ chối ngay
            shedCounter.increment();
            res.setStatus(HttpStatus.SERVICE_UNAVAILABLE.value());
            res.setHeader(HttpHeaders.RETRY_AFTER, "2");   // gợi ý client chờ 2 giây
            return;
        }
        try {
            chain.doFilter(req, res);
        } finally {
            permits.release();
        }
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return req.getRequestURI().startsWith("/actuator/health");   // health check không bị shed
    }
}
```

Vì sao trả 503 mà không phải 429? Quy ước phổ biến: **429 Too Many Requests** nghĩa là "**bạn** (client cụ thể) gửi quá quota của bạn"; **503 Service Unavailable** nghĩa là "**tôi** (server) đang quá tải, không phải lỗi của bạn". Phân biệt này giúp client và dashboard hiểu đúng nguyên nhân.

Thêm một kỹ thuật rẻ mà hiệu quả: **kiểm tra deadline trước khi làm** (Phần 2.4). Nếu request đến nơi khi deadline đã qua, bỏ luôn. Amazon Builders' Library ("Using load shedding to avoid overload") nhấn mạnh việc tránh làm những công việc mà client đã không còn chờ.

### 5.4. Giải pháp 2: ưu tiên request quan trọng (criticality)

Không phải request nào cũng quan trọng như nhau. Khi buộc phải bỏ bớt, hãy bỏ những thứ ít giá trị trước:

```
CRITICAL     : đặt lệnh, thanh toán, đăng nhập
DEFAULT      : xem chi tiết đơn, xem giỏ hàng
SHEDDABLE    : gợi ý, thống kê, export báo cáo, prefetch, health check của job batch
```

Google SRE (chương "Handling Overload") mô tả bốn mức criticality: `CRITICAL_PLUS`, `CRITICAL`, `SHEDDABLE_PLUS`, `SHEDDABLE`. Mức này được **gắn vào request và truyền theo cả chuỗi gọi**, để service ở sâu bên dưới cũng biết request nào được bỏ trước. Stripe mô tả một "fleet usage load shedder" giữ lại 20% năng lực cho request quan trọng (như tạo giao dịch thanh toán): request không quan trọng vượt quá phần 80% của nó sẽ bị trả 503.

Cài đặt đơn giản: hai semaphore, hoặc một semaphore với ngưỡng khác nhau theo mức ưu tiên.

```java
// Request SHEDDABLE chỉ được dùng tối đa 60% năng lực; CRITICAL được dùng toàn bộ
int inFlight = inFlightCounter.get();
boolean sheddable = "sheddable".equalsIgnoreCase(req.getHeader("X-Request-Criticality"));
int limit = sheddable ? (int) (capacity * 0.6) : capacity;
if (inFlight >= limit) { /* trả 503 */ }
```

### 5.5. Giải pháp 3: adaptive concurrency limit

Con số 150 ở 5.3 là tĩnh. Nhưng năng lực thật thay đổi theo thời gian: khi DB chậm, 150 request đồng thời là quá nhiều; khi hệ thống rảnh, 150 lại quá ít. **Adaptive concurrency limit** tự điều chỉnh giới hạn dựa trên **latency quan sát được**, giống cách giao thức TCP tự điều chỉnh tốc độ gửi để tránh tắc nghẽn mạng.

Thư viện **Netflix concurrency-limits** (Java) hiện thực ý tưởng này. Theo README của dự án, các thuật toán chính:

- **Vegas** (lấy cảm hứng từ TCP Vegas): theo dõi `minRTT` (latency nhỏ nhất quan sát được, xem như latency khi không có hàng đợi) và latency hiện tại. Ước lượng số request đang **xếp hàng** là `L × (1 − minRTT / sampleRTT)`. Nếu hàng đợi ước lượng nhỏ hơn ngưỡng `alpha` (khoảng 2–3), tăng limit lên 1; lớn hơn ngưỡng `beta` (khoảng 4–6), giảm limit xuống 1.

  Ví dụ: limit 100, minRTT 20 ms, latency đo được 25 ms. Hàng đợi ước lượng = 100 × (1 − 20/25) = 20 request, lớn hơn beta ⇒ giảm limit. Ý nghĩa: latency đang tăng tức là đã bắt đầu có hàng đợi ở đâu đó, nên phải bớt request đồng thời.
- **Gradient2**: theo dõi độ lệch giữa trung bình latency dài hạn và ngắn hạn (exponential moving average). Khi latency ngắn hạn liên tục cao hơn dài hạn, đó là dấu hiệu hàng đợi đang hình thành, thuật toán giảm limit mạnh tay. Thiết kế này giảm sai lệch so với việc chỉ dựa vào minRTT và chịu được traffic dao động.
- **AIMD** (Additive Increase, Multiplicative Decrease): tăng từ từ khi thành công, giảm theo tỉ lệ khi gặp lỗi/timeout. Đơn giản, dựa trên lỗi (loss-based) thay vì latency.

Tích hợp với servlet (theo README của dự án):

```java
@Bean
FilterRegistrationBean<Filter> concurrencyLimitFilter() {
    Filter filter = new ConcurrencyLimitServletFilter(
            new ServletLimiterBuilder()
                    .limit(Gradient2Limit.newBuilder().build())   // thuật toán điều chỉnh limit
                    .build());
    FilterRegistrationBean<Filter> reg = new FilterRegistrationBean<>(filter);
    reg.addUrlPatterns("/api/*");
    return reg;
}
```

Khi vượt limit, filter trả 429 theo mặc định. Thư viện cũng hỗ trợ **partition**: ví dụ trong README, traffic "live" được đảm bảo 90% limit còn "batch" được 10%, chính là ý tưởng criticality ở 5.4 kết hợp với limit tự điều chỉnh.

### 5.6. Giải pháp 4: queue có giới hạn, CoDel và adaptive LIFO

Queue không xấu: một queue ngắn hấp thụ được những đợt tăng đột biến trong vài chục mili giây. Queue xấu khi nó **dài và đứng yên**: request nằm trong đó lâu hơn thời gian client chịu chờ.

Bài "Fail at Scale" (Ben Maurer, ACM Queue, 2015) mô tả hai kỹ thuật Facebook dùng:

**Controlled Delay (CoDel)**: lấy cảm hứng từ thuật toán quản lý hàng đợi mạng cùng tên. Thay vì đo **độ dài** hàng đợi, nó đo **thời gian hàng đợi không trống**:

```
if (queue.lastEmptyTime() < (now - N ms)) {
    timeout = M ms          // hàng đợi đã không trống suốt N ms: đang quá tải ⇒ timeout rất ngắn
} else {
    timeout = N ms          // hàng đợi vừa mới trống gần đây: chỉ là đợt tăng ngắn ⇒ cho chờ lâu hơn
}
queue.enqueue(req, timeout)
```

Bài viết cho biết các giá trị M = 5 ms và N = 100 ms hoạt động tốt cho nhiều trường hợp. Ý tưởng: một hàng đợi khỏe mạnh phải thường xuyên trống. Nếu nó không trống trong suốt 100 ms, hệ thống đang quá tải ổn định, nên request mới chỉ được chờ rất ngắn rồi bị loại.

**Adaptive LIFO**: bình thường xử lý theo FIFO (đến trước phục vụ trước). Khi hàng đợi bắt đầu hình thành, chuyển sang **LIFO** (đến sau phục vụ trước). Lý do: request ở cuối hàng (mới đến) còn nhiều thời gian trước khi client bỏ cuộc, nên xử lý chúng có khả năng tạo ra kết quả có ích. Request ở đầu hàng đã chờ lâu, rất có thể client đã timeout. FIFO trong lúc quá tải nghĩa là **luôn phục vụ người sắp bỏ đi**. CoDel và adaptive LIFO bổ sung cho nhau: CoDel chặn hàng đợi dài, LIFO đưa request mới lên đầu để chúng kịp deadline.

Trong Java, phiên bản đơn giản của "queue có giới hạn" là dùng `ThreadPoolExecutor` với `ArrayBlockingQueue` dung lượng nhỏ và `RejectedExecutionHandler` trả lỗi ngay:

```java
ThreadPoolExecutor executor = new ThreadPoolExecutor(
        16, 16, 0L, TimeUnit.MILLISECONDS,
        new ArrayBlockingQueue<>(64),                 // tối đa 64 việc chờ
        new ThreadPoolExecutor.AbortPolicy());        // đầy ⇒ RejectedExecutionException ⇒ map sang 503
```

### 5.7. Backpressure: để bên nhận điều tiết bên gửi

**Backpressure** (áp lực ngược) là cơ chế để bên xử lý chậm báo cho bên sản xuất "chậm lại", thay vì bên sản xuất cứ đẩy và bên nhận phải tự xoay xở. Ví dụ:
- **Reactive Streams** (Reactor, WebFlux): subscriber gọi `request(n)` để nói "tôi nhận thêm n phần tử". Khi upstream không tôn trọng được (ví dụ nguồn sự kiện nóng), phải chọn chiến lược rõ ràng: `onBackpressureBuffer(maxSize, ...)` có giới hạn, `onBackpressureDrop`, `onBackpressureLatest`, chứ không buffer vô hạn.
- **Kafka consumer** tự có backpressure vì là mô hình **pull**: consumer chỉ lấy batch tiếp theo khi xử lý xong (`max.poll.records`). Đó là lý do đưa tác vụ nặng qua message queue là một cách "chịu tải" tự nhiên: queue hấp thụ đỉnh, consumer xử lý theo tốc độ của mình. Tuy nhiên vẫn phải theo dõi consumer lag; bài "Avoiding insurmountable queue backlogs" của Amazon nói về chuyện backlog quá lớn có thể khiến hệ thống mất hàng giờ mới xử lý kịp, và cách giảm thiểu (ưu tiên message mới, tách hàng đợi theo khách hàng, bỏ message quá cũ).
- **HTTP**: 503 + `Retry-After` và 429 là dạng backpressure thô sơ. Client tốt phải tôn trọng chúng.

### 5.8. Trade-off và giới hạn

- Load shedding nghĩa là **cố ý trả lỗi** cho một phần người dùng. Cần thống nhất với product về việc ai bị cắt trước (criticality).
- Ngưỡng tĩnh dễ hiểu nhưng sai dần theo thời gian; ngưỡng adaptive tự điều chỉnh nhưng khó dự đoán và khó debug hơn ("vì sao lúc 3 giờ sáng limit tụt xuống 12?").
- Shed ở tầng nào? Shed ở gateway rẻ nhất (chưa tốn gì ở service), nhưng gateway không biết tình trạng thật bên trong. Thường cần cả hai: gateway giữ giới hạn thô, service tự shed theo tình trạng của mình.
- Client phải hợp tác: client retry ngay lập tức khi nhận 503 sẽ vô hiệu hóa load shedding. Google SRE gợi ý **client-side adaptive throttling**: client theo dõi `requests` (số request gửi đi) và `accepts` (số được backend chấp nhận) trong 2 phút gần nhất, rồi tự từ chối cục bộ với xác suất `max(0, (requests − K × accepts) / (requests + 1))`, thường chọn K = 2.

### 5.9. Ai đang dùng

Netflix concurrency-limits (dùng cho cả server và client gRPC/servlet); Envoy có HTTP filter "adaptive concurrency" dựa trên một gradient controller; Google SRE mô tả criticality và client-side throttling; Facebook dùng CoDel và adaptive LIFO; Stripe dùng bốn lớp limiter/load shedder; Amazon có các bài Builders' Library về load shedding và hàng đợi.

> **Khi phỏng vấn, trả lời gọn như sau:** "Khi tải vượt năng lực, nhận hết thì latency tăng vô hạn, client timeout rồi retry, server làm toàn việc vô ích và goodput rơi về 0. Load shedding là từ chối sớm và rẻ phần vượt quá: giới hạn số request đang xử lý ở cửa vào, trả 503 kèm Retry-After, bỏ qua request đã quá deadline, và ưu tiên theo criticality để cắt traffic ít quan trọng trước. Thay cho ngưỡng tĩnh, có thể dùng adaptive concurrency limit như thư viện concurrency-limits của Netflix, thuật toán Vegas hay Gradient2 giảm limit khi latency tăng so với mức nền. Mọi queue phải có giới hạn; Facebook còn dùng CoDel để rút ngắn timeout khi hàng đợi không bao giờ trống và chuyển sang LIFO khi quá tải để phục vụ request còn kịp deadline."

---

## Phần 6: Rate limiting phân tán

### 6.1. Bài toán: một khách hàng làm chậm tất cả

Bạn vận hành một public API cho nhiều doanh nghiệp (tenant). Một tenant viết script đồng bộ dữ liệu bị lỗi vòng lặp, bắn 5000 req/s vào `GET /orders`. API có 20 pod. Hậu quả: DB quá tải, mọi tenant khác đều chậm. Bạn cần giới hạn: **mỗi tenant tối đa 100 req/s, cho phép burst ngắn tới 200**.

Khác với load shedding (bảo vệ **server** khỏi tổng tải, không quan tâm ai gửi), **rate limiting** áp **quota cho từng chủ thể** (user, API key, tenant, IP) để đảm bảo công bằng và chặn lạm dụng.

### 6.2. Cách làm ngây thơ và vì sao hỏng

**Đếm trong bộ nhớ của từng pod** (ví dụ dùng `RateLimiter` của Resilience4j hoặc Bucket4j local với giới hạn 100/s). Có 20 pod, load balancer chia đều, nên tenant thực tế được 20 × 100 = 2000 req/s. Khi autoscale lên 40 pod, quota tự nhân đôi. Muốn đúng thì chia limit cho số pod, nhưng số pod thay đổi liên tục và load balancer không chia đều tuyệt đối.

Kết luận: với quota theo user/tenant trên nhiều instance, cần một **kho đếm dùng chung**, thường là Redis. (Rate limiter local vẫn hữu ích cho mục đích khác: giới hạn tốc độ **mình gọi ra** một API bên thứ ba trên mỗi pod.)

### 6.3. Các thuật toán, giải thích bằng ví dụ

Giả sử quota là 100 request/phút.

**Fixed window counter** (đếm theo cửa sổ cố định): mỗi phút một bộ đếm (`key = tenant:12:00`). Tăng lên mỗi request, vượt 100 thì từ chối. Rất đơn giản (một lệnh `INCR` cộng `EXPIRE`). Nhược điểm: **burst ở biên**: tenant gửi 100 request lúc 12:00:59 và 100 request lúc 12:01:00, tức 200 request trong 2 giây mà không vi phạm.

**Sliding window log** (nhật ký cửa sổ trượt): lưu timestamp của từng request (Redis sorted set). Mỗi request mới, xóa các timestamp cũ hơn 60 giây, đếm số còn lại. Chính xác tuyệt đối, nhưng tốn bộ nhớ tỉ lệ với số request (100 request/phút × 1 triệu user là nhiều).

**Sliding window counter** (bộ đếm cửa sổ trượt): kết hợp hai bộ đếm fixed window, phút trước và phút này, rồi ước lượng:

```
ước lượng = count_phút_trước × (tỉ lệ cửa sổ trượt còn nằm trong phút trước) + count_phút_này

Ví dụ: lúc 12:01:15, phút trước có 80 request, phút này đã có 30.
Cửa sổ trượt 60 giây là [12:00:15, 12:01:15], 45 giây trong đó thuộc phút trước (75%).
ước lượng = 80 × 0,75 + 30 = 90 < 100 ⇒ cho qua
```

Tốn ít bộ nhớ (2 bộ đếm) mà sai số nhỏ, vì giả định request phân bố đều trong phút trước.

**Token bucket** (xô token): một chiếc xô chứa tối đa `capacity` token, được nạp thêm `refillRate` token mỗi giây. Mỗi request lấy 1 token; xô rỗng thì từ chối. Với capacity 200, refill 100/s: tenant có thể bắn một đợt 200 request ngay lập tức (burst), sau đó chỉ được trung bình 100 req/s. Đây là thuật toán được dùng nhiều nhất vì mô hình hóa tự nhiên "trung bình X, cho phép burst Y". Stripe, Spring Cloud Gateway (`RedisRateLimiter`), Bucket4j đều dùng token bucket.

**Leaky bucket** (xô thủng): request đổ vào xô (một hàng đợi), xô "rỉ" ra với tốc độ cố định. Xô đầy thì tràn (từ chối). Kết quả đầu ra **đều tuyệt đối**, không có burst. Hợp khi cần làm mượt lưu lượng gửi đi tới một hệ thống chịu tải kém, ví dụ một gateway SMS chỉ nhận đều 50 tin/giây.

> 💡 **Hình dung đời thường**: token bucket giống thẻ đi tàu tích lũy lượt: mỗi giờ được cộng một lượt, tích tối đa 10 lượt, có thể dùng 10 lượt liền một lúc. Leaky bucket giống cái phễu: đổ nước vào nhanh cỡ nào thì nước vẫn chảy ra đều đều, đổ nhanh quá thì tràn.

Tóm tắt sau khi đã hiểu từng thuật toán:

| Thuật toán | Cho phép burst | Bộ nhớ mỗi key | Độ chính xác | Dùng khi |
|---|---|---|---|---|
| Fixed window | Có, tới 2× ở biên | 1 số | Thấp ở biên | Quota thô, đơn giản |
| Sliding window log | Không | Tỉ lệ số request | Chính xác | Quota nhỏ, cần chính xác |
| Sliding window counter | Ít | 2 số | Gần đúng | Quota lớn, nhiều key |
| Token bucket | Có, tới `capacity` | 2 số (token, thời điểm) | Chính xác | API public, phổ biến nhất |
| Leaky bucket | Không, đầu ra đều | Hàng đợi hoặc 2 số | Chính xác | Làm mượt lưu lượng gửi đi |

### 6.4. Token bucket bằng Redis + Lua

Vì sao phải dùng Lua? Thao tác "đọc số token, tính số mới, ghi lại" gồm nhiều bước. Nếu làm bằng nhiều lệnh Redis riêng lẻ từ 20 pod, hai pod có thể cùng đọc "còn 1 token" và cùng cho qua (race condition). Redis chạy một **Lua script** như một khối **nguyên tử**: không lệnh nào khác chen vào giữa.

```lua
-- KEYS[1] = khóa của bucket, ví dụ "rl:tenant:42"
-- ARGV[1] = capacity, ARGV[2] = refill_per_sec, ARGV[3] = now_ms, ARGV[4] = requested
local capacity  = tonumber(ARGV[1])
local rate      = tonumber(ARGV[2])
local now       = tonumber(ARGV[3])
local requested = tonumber(ARGV[4])

local data   = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
local tokens = tonumber(data[1]) or capacity        -- bucket mới: đầy token
local ts     = tonumber(data[2]) or now

-- Nạp lại token theo thời gian đã trôi qua kể từ lần cuối
local elapsed = math.max(0, now - ts)
tokens = math.min(capacity, tokens + elapsed * rate / 1000)

local allowed = 0
if tokens >= requested then
  tokens = tokens - requested
  allowed = 1
end

redis.call('HSET', KEYS[1], 'tokens', tokens, 'ts', now)
-- Tự xóa key sau khoảng thời gian đủ để bucket nạp đầy lại (tiết kiệm bộ nhớ)
redis.call('PEXPIRE', KEYS[1], math.ceil(capacity / rate * 1000) + 1000)

return { allowed, math.floor(tokens) }
```

```java
@Component
public class RedisTokenBucket {

    private final StringRedisTemplate redis;
    @SuppressWarnings("rawtypes")
    private final RedisScript<List> script =
            RedisScript.of(new ClassPathResource("ratelimit/token_bucket.lua"), List.class);

    public RedisTokenBucket(StringRedisTemplate redis) { this.redis = redis; }

    /** @return true nếu được phép */
    @SuppressWarnings("unchecked")
    public boolean tryAcquire(String tenantId, int capacity, int refillPerSec) {
        List<Long> res = redis.execute(script,
                List.of("rl:tenant:" + tenantId),
                String.valueOf(capacity),
                String.valueOf(refillPerSec),
                String.valueOf(System.currentTimeMillis()),
                "1");
        return res != null && res.get(0) == 1L;
    }
}
```

Một số điểm cần giải thích khi bị hỏi:
- **Thời gian lấy từ đâu?** Ở đây truyền `now` từ ứng dụng, nên đồng hồ giữa các pod lệch nhau sẽ gây sai số nhỏ. Có thể dùng lệnh `TIME` của Redis bên trong script để có một nguồn thời gian duy nhất (Redis 7 luôn replicate script theo hiệu ứng của nó nên gọi lệnh không tất định như `TIME` rồi ghi dữ liệu là an toàn; với Redis cũ hơn cần xem lại chế độ replication của script).
- **Redis chết thì sao?** Phải chọn trước: **fail open** (cho qua hết, ưu tiên sẵn sàng, chấp nhận mất bảo vệ tạm thời) hay **fail closed** (chặn hết). Với rate limit chống lạm dụng thông thường, hầu hết chọn fail open kèm một limiter local dự phòng. Lời gọi Redis cũng phải có timeout ngắn (vài chục ms), nếu không rate limiter trở thành nguồn gây chậm.
- **Redis Cluster**: mọi key trong một script phải nằm cùng slot. Script trên chỉ dùng một key nên không có vấn đề.
- **Hot key**: một tenant cực lớn dồn mọi lệnh vào một shard Redis. Có thể chia quota thành nhiều key con, hoặc kết hợp limiter local cho phần lớn quota và đồng bộ định kỳ.

### 6.5. Dùng thư viện: Bucket4j và Spring Cloud Gateway

**Bucket4j** là thư viện rate limiting dựa trên token bucket cho Java, hỗ trợ bucket local và bucket phân tán trên Redis (qua Lettuce, Jedis, Redisson), Hazelcast và các JCache provider. Từ bản 8.x, Maven groupId là `com.bucket4j`, và artifact có hậu tố theo JDK (ví dụ `bucket4j_jdk17-core`, `bucket4j_jdk17-lettuce`).

```java
// Cấu hình: capacity 200, nạp 100 token mỗi giây ("greedy": nạp dần đều thay vì nạp một lần)
BucketConfiguration config = BucketConfiguration.builder()
        .addLimit(limit -> limit.capacity(200).refillGreedy(100, Duration.ofSeconds(1)))
        .build();

// Proxy manager lưu trạng thái bucket trên Redis (dùng compare-and-swap)
LettuceBasedProxyManager<String> proxyManager = Bucket4jLettuce.casBasedBuilder(redisConnection)
        .expirationAfterWrite(ExpirationAfterWriteStrategy
                .basedOnTimeForRefillingBucketUpToMax(Duration.ofSeconds(10)))
        .build();

Bucket bucket = proxyManager.getProxy("rl:tenant:" + tenantId, () -> config);
ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
if (!probe.isConsumed()) {
    long waitSec = TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()) + 1;
    response.setStatus(429);
    response.setHeader("Retry-After", String.valueOf(waitSec));
}
```

(Kiểu key của proxy manager phụ thuộc vào codec của `redisConnection`; ví dụ trên giả định connection dùng key kiểu `String`.)

**Spring Cloud Gateway** có sẵn filter `RequestRateLimiter` với `RedisRateLimiter` (token bucket trên Redis; tài liệu ghi rõ hiện thực dựa trên công trình của Stripe). Bạn chỉ cần khai báo một `KeyResolver` để chọn "chủ thể":

```yaml
spring:
  cloud:
    gateway:
      routes:
        - id: orders
          uri: lb://order-service
          predicates:
            - Path=/api/orders/**
          filters:
            - name: RequestRateLimiter
              args:
                redis-rate-limiter.replenishRate: 100   # token nạp mỗi giây
                redis-rate-limiter.burstCapacity: 200   # dung lượng xô
                redis-rate-limiter.requestedTokens: 1   # mỗi request tốn bao nhiêu token
                key-resolver: "#{@tenantKeyResolver}"
```

```java
@Bean
KeyResolver tenantKeyResolver() {
    // Lấy tenant từ thông tin đã xác thực (ví dụ claim trong JWT đã được gateway kiểm tra),
    // KHÔNG lấy từ một header tùy ý mà client tự đặt được
    return exchange -> exchange.getPrincipal()
            .cast(JwtAuthenticationToken.class)
            .map(auth -> auth.getToken().getClaimAsString("tenant_id"));
}
```

Vượt quota, gateway trả `429 Too Many Requests` kèm các header như `X-RateLimit-Remaining`, `X-RateLimit-Replenish-Rate`, `X-RateLimit-Burst-Capacity`.

### 6.6. Đặt rate limit ở đâu, theo cái gì?

**Ở gateway**: chặn sớm nhất, không tốn tài nguyên service, quản lý tập trung. Phù hợp quota theo API key/tenant/IP cho traffic từ ngoài vào.

**Ở service**: biết ngữ cảnh nghiệp vụ sâu hơn. Ví dụ "mỗi tài khoản tối đa 5 lệnh rút tiền mỗi phút", "endpoint export nặng mỗi tenant tối đa 2 job đồng thời". Cũng cần ở service để chặn traffic nội bộ không đi qua gateway.

**Theo cái gì**:
- **IP**: chống bot chưa đăng nhập, nhưng nhiều người dùng sau một NAT doanh nghiệp có thể bị chặn oan.
- **User / API key**: công bằng giữa người dùng.
- **Tenant**: công bằng giữa khách hàng doanh nghiệp, theo gói dịch vụ (gói Free 10 req/s, gói Enterprise 500 req/s).
- **Chi phí** thay vì số lượng: một request export nặng tốn 50 token, request đọc nhẹ tốn 1 token (`requestedTokens`).

Stripe dùng nhiều lớp: request rate limiter (N req/s mỗi user), concurrent requests limiter (số request đang chạy mỗi user, ví dụ 20), cộng hai load shedder ở cấp toàn hệ thống. Hai lớp đầu là rate limiting theo chủ thể, hai lớp sau là load shedding.

### 6.7. Trade-off và giới hạn

- Thêm một round-trip Redis (thường dưới 1 ms trong cùng data center) vào mọi request, và Redis thành một phụ thuộc quan trọng.
- Rate limit **không thay được** load shedding: tổng quota của mọi tenant có thể vượt năng lực hệ thống khi tất cả cùng hoạt động.
- Phải trả lời rõ cho client: status 429, `Retry-After`, header số lượt còn lại, để client tự điều tiết thay vì retry mù.

### 6.8. Ai đang dùng

Stripe (token bucket trên Redis, bài blog 2017); Spring Cloud Gateway `RedisRateLimiter`; các API public lớn như GitHub trả về header `x-ratelimit-limit`, `x-ratelimit-remaining`, `x-ratelimit-reset` để client tự điều tiết. ASP.NET Core có middleware rate limiting tích hợp từ .NET 7.

> **Khi phỏng vấn, trả lời gọn như sau:** "Rate limiting áp quota cho từng chủ thể như user hay tenant để công bằng và chống lạm dụng, khác load shedding là bảo vệ tổng năng lực server. Với nhiều instance, đếm trong bộ nhớ mỗi pod sẽ nhân quota theo số pod, nên tôi dùng Redis làm kho đếm chung. Thuật toán tôi hay chọn là token bucket vì nó mô hình đúng 'trung bình X, burst tối đa Y'; fixed window bị burst gấp đôi ở biên, sliding window log chính xác nhưng tốn bộ nhớ. Thao tác đọc-tính-ghi phải nguyên tử nên dùng Lua script hoặc Bucket4j; ở gateway thì Spring Cloud Gateway có sẵn RedisRateLimiter. Quota từ ngoài vào đặt ở gateway, quota nghiệp vụ đặt ở service, trả 429 kèm Retry-After, và phải quyết định trước fail open hay fail closed khi Redis lỗi."

---

## Phần 7: Graceful degradation và fallback

### 7.1. Bài toán: trang sản phẩm phụ thuộc vào 8 service

Trang chi tiết sản phẩm của một sàn thương mại điện tử ghép dữ liệu từ: catalog (tên, mô tả), pricing, inventory, review, recommendation, khuyến mãi, thông tin vận chuyển, lịch sử xem. Nếu mỗi service có độ sẵn sàng 99,9% và trang chỉ hiển thị khi **cả 8** đều thành công, độ sẵn sàng của trang là 0,999^8 ≈ 99,2%, tức khoảng 5,8 giờ lỗi mỗi tháng thay vì 43 phút.

**Graceful degradation** (xuống cấp có kiểm soát) là thiết kế để hệ thống **vẫn phục vụ được chức năng cốt lõi** khi phần phụ gặp sự cố, thay vì "tất cả hoặc không có gì".

### 7.2. Cách làm ngây thơ và vì sao hỏng

Cách ngây thơ là gọi tuần tự 8 service trong controller, bất kỳ exception nào cũng thành 500. Cách "sửa" ngây thơ thứ hai là bọc mọi thứ trong `try { ... } catch (Exception e) { return null; }`: trang không lỗi nữa nhưng có thể hiển thị giá rỗng, hoặc cho phép đặt hàng khi không biết giá. Cả hai đều thiếu một bước: **quyết định có chủ đích** phụ thuộc nào được phép thiếu.

### 7.3. Giải pháp: phân loại phụ thuộc rồi degrade theo từng loại

Ngồi với product và trả lời cho từng phụ thuộc: "nếu nó hỏng, trang còn ý nghĩa không?"

```
Bắt buộc (không có thì trả lỗi):  catalog, pricing
Quan trọng (có phương án thay):   inventory → dùng cache, kiểm tra lại khi đặt hàng
Tùy chọn (ẩn đi được):            review, recommendation, khuyến mãi, lịch sử xem
```

Sau đó gọi song song các phụ thuộc tùy chọn với timeout riêng, lỗi thì trả về giá trị rỗng:

```java
public ProductPage getPage(String sku) {
    // Phụ thuộc bắt buộc: lỗi thì ném lên, trang trả lỗi
    Product product = catalog.get(sku);
    Price price = pricing.get(sku);

    // Phụ thuộc tùy chọn: chạy song song, có timeout, lỗi thì rỗng
    CompletableFuture<List<Review>> reviews = CompletableFuture
            .supplyAsync(() -> reviewClient.top(sku), ioExecutor)
            .completeOnTimeout(List.of(), 150, TimeUnit.MILLISECONDS)
            .exceptionally(ex -> List.of());
    CompletableFuture<List<Product>> recs = CompletableFuture
            .supplyAsync(() -> recommendationClient.forSku(sku), ioExecutor)
            .completeOnTimeout(StaticFallbacks.bestSellers(), 150, TimeUnit.MILLISECONDS)
            .exceptionally(ex -> StaticFallbacks.bestSellers());

    return new ProductPage(product, price, reviews.join(), recs.join());
}
```

Lưu ý `completeOnTimeout` chỉ hoàn thành `CompletableFuture` bằng giá trị mặc định, nó **không hủy** tác vụ bên dưới; HTTP client vẫn cần timeout riêng (Phần 2) để thread trong `ioExecutor` được giải phóng.

Ba kỹ thuật degrade chính:

**(1) Tắt tính năng phụ bằng feature flag.** Khi hệ thống quá tải, vận hành bật một "kill switch" để tắt những tính năng tốn tài nguyên mà không cần deploy: tắt gợi ý cá nhân hóa, tắt tìm kiếm nâng cao, tắt export báo cáo. Có thể dùng các công cụ như Unleash, LaunchDarkly, Togglz, chuẩn OpenFeature, hay đơn giản là một property đọc từ config server.

```java
if (featureFlags.isEnabled("personalized-recommendations")) {
    return recommendationClient.personalized(userId);
}
return StaticFallbacks.bestSellers();   // flag tắt: dùng danh sách tĩnh, không gọi service
```

Điểm quan trọng: kill switch phải được **chuẩn bị và diễn tập trước**. Lúc sự cố không phải lúc viết code if/else mới.

**(2) Trả dữ liệu cũ (stale data).** Với dữ liệu thay đổi chậm (danh mục, cấu hình, tỉ giá tham khảo), dữ liệu cũ vài phút thường tốt hơn lỗi.
- **Stale-while-revalidate**: trả ngay bản cache đã cũ, đồng thời làm mới ở nền. Caffeine làm đúng điều này với `refreshAfterWrite`: sau thời gian refresh, lần đọc tiếp theo vẫn nhận giá trị cũ, còn việc nạp lại chạy bất đồng bộ; nếu nạp lại lỗi, giá trị cũ được giữ nguyên.
- **Stale-if-error**: chỉ dùng dữ liệu cũ khi nguồn lỗi. HTTP có hai directive tương ứng trong `Cache-Control`: `stale-while-revalidate` và `stale-if-error` (RFC 5861), được nhiều CDN hỗ trợ.

```java
LoadingCache<String, Catalog> cache = Caffeine.newBuilder()
        .refreshAfterWrite(Duration.ofMinutes(1))    // sau 1 phút: làm mới ở nền, vẫn trả bản cũ
        .expireAfterWrite(Duration.ofHours(1))       // sau 1 giờ: bản cũ quá cũ, buộc nạp lại
        .build(key -> catalogClient.fetch(key));
```

**(3) Static fallback.** Một phản hồi tĩnh chuẩn bị sẵn: danh sách sản phẩm bán chạy tính từ hôm qua, banner mặc định, trang "hệ thống đang bảo trì" phục vụ từ CDN. Ưu điểm: gần như không bao giờ hỏng vì không phụ thuộc gì.

### 7.4. Trade-off và giới hạn

- Mỗi đường degrade là một **đường code ít được chạy**, dễ hỏng âm thầm. Phải test nó (chaos, Phần 9) và có metric đếm số lần degrade.
- Dữ liệu cũ có thể gây quyết định sai: giá cũ, tồn kho cũ. Những gì liên quan đến tiền và cam kết phải được kiểm tra lại với nguồn chính ở bước giao dịch.
- Degrade che giấu sự cố với người dùng nhưng **không được che giấu với đội vận hành**: phải có alert khi tỉ lệ fallback tăng.

### 7.5. Ai đang dùng

Bài "Fault Tolerance in a High Volume, Distributed System" trên Netflix Tech Blog (Ben Christensen, 2012) và các bài nói sau đó của Netflix mô tả nhiều kiểu fallback: static fallback (giá trị mặc định), stubbed fallback (dữ liệu dựng tạm), fail silent (trả rỗng), fallback qua cache. Amazon Builders' Library có bài "Avoiding fallback in distributed systems", nhắc rằng fallback có thể nguy hiểm vì nó là đường code hiếm khi chạy, khó test, và đôi khi chính nó gây sự cố; Amazon ưu tiên làm cho đường chính đủ tin cậy hơn là dựa vào fallback phức tạp. Đây là góc nhìn đối trọng rất đáng nhắc trong phỏng vấn.

> **Khi phỏng vấn, trả lời gọn như sau:** "Tôi phân loại phụ thuộc thành bắt buộc, có phương án thay, và tùy chọn, vì nếu trang cần cả 8 service 99,9% thì độ sẵn sàng chỉ còn khoảng 99,2%. Phụ thuộc tùy chọn được gọi song song với timeout riêng và trả rỗng khi lỗi. Ba kỹ thuật degrade chính là kill switch bằng feature flag để tắt tính năng nặng khi quá tải, dữ liệu cũ theo kiểu stale-while-revalidate hoặc stale-if-error, và static fallback. Mọi đường degrade phải được test và có alert, và những gì liên quan đến tiền phải kiểm tra lại với nguồn chính; Amazon thậm chí khuyên tránh fallback phức tạp vì đó là đường code hiếm khi chạy."

---

## Phần 8: Bảo vệ khi khởi động, scale và shutdown

### 8.1. Bài toán: deploy xong thì sập

Một service có 10 pod, mỗi pod chịu 300 req/s. Team rolling deploy phiên bản mới. Mỗi pod mới vừa báo "ready" liền nhận ngay 300 req/s, và trong 1–2 phút đầu:
- JVM chưa **warm-up**: code còn chạy ở chế độ thông dịch, JIT compiler chưa tối ưu các method nóng, latency gấp nhiều lần bình thường.
- Cache cục bộ (Caffeine) trống, mọi request đều đi xuống DB.
- Connection pool tới DB và HTTP client chưa có connection nào, phải mở mới hàng loạt (TLS handshake tốn CPU).

Pod mới chậm, timeout, bị client retry, tải dồn sang pod cũ đang chờ bị thay. Tệ hơn, khi **restart toàn bộ** sau một sự cố, tất cả client kết nối lại cùng một thời điểm, tất cả cache cùng trống: đây là **thundering herd** (đàn trâu giẫm đạp), khi một đám đông cùng lao vào một tài nguyên cùng lúc.

### 8.2. Cách làm ngây thơ và vì sao hỏng

- **Readiness = "Spring context đã start xong"**: đúng về mặt kỹ thuật nhưng pod lạnh vẫn nhận đủ tải ngay lập tức.
- **Liveness probe gọi `/actuator/health` đầy đủ (gồm cả DB, Redis)**: DB chập chờn ⇒ mọi pod bị restart (chi tiết ở 8.3).
- **Không cấu hình shutdown**: mỗi lần deploy, request đang xử lý bị cắt, client thấy lỗi kết nối rải rác mà không ai giải thích được.

### 8.3. Giải pháp

**Warm-up trước khi nhận traffic thật.** Chạy một số request tổng hợp (gọi các endpoint chính vài trăm lần) và nạp sẵn cache trong giai đoạn khởi động. Trong Spring Boot, `ReadinessState.ACCEPTING_TRAFFIC` chỉ được công bố sau khi các `ApplicationRunner`/`CommandLineRunner` chạy xong, nên đây là chỗ hợp lý để warm-up.

```java
@Component
public class CacheWarmUp implements ApplicationRunner {
    private final CatalogCache catalogCache;
    public CacheWarmUp(CatalogCache catalogCache) { this.catalogCache = catalogCache; }

    @Override
    public void run(ApplicationArguments args) {
        // Chạy trước khi ứng dụng báo ReadinessState.ACCEPTING_TRAFFIC
        catalogCache.preload(TopSkus.TOP_10_000);
    }
}
```

**Slow start ở load balancer.** Thay vì dồn ngay phần tải đầy đủ vào pod mới, load balancer tăng dần tỉ trọng trong một khoảng thời gian. AWS Application Load Balancer có thuộc tính target group `slow_start.duration_seconds` (30–900 giây); Envoy có `slow_start_config` cho thuật toán round robin và least request.

**Readiness vs liveness.** Kubernetes có hai loại probe với mục đích hoàn toàn khác nhau:
- **Liveness**: "process này còn sống không, hay đã kẹt cứng và cần **restart**?" Fail ⇒ kubelet giết và khởi động lại container.
- **Readiness**: "pod này có nên **nhận traffic** lúc này không?" Fail ⇒ pod bị rút khỏi danh sách endpoint của Service, nhưng không bị restart.
- Thêm **startup probe** cho ứng dụng khởi động lâu, để liveness không giết pod khi nó còn đang khởi động.

**Liveness không được phụ thuộc vào DB hay downstream.** Hãy nghĩ điều gì xảy ra nếu có: DB chậm 30 giây ⇒ liveness của **mọi pod** fail cùng lúc ⇒ Kubernetes restart toàn bộ ⇒ tất cả pod khởi động lạnh cùng lúc, cùng mở connection tới DB đang yếu ⇒ thundering herd. Một sự cố DB 30 giây biến thành sự cố toàn hệ thống nhiều phút. Restart pod không chữa được DB.

Spring Boot Actuator hỗ trợ sẵn hai nhóm health `liveness` và `readiness` (tự bật khi phát hiện chạy trên Kubernetes):

```yaml
management:
  endpoint:
    health:
      probes:
        enabled: true                 # bật /actuator/health/liveness và /actuator/health/readiness
        add-additional-paths: true    # thêm /livez và /readyz trên cổng chính của ứng dụng
      group:
        liveness:
          include: livenessState      # CHỈ trạng thái nội bộ của ứng dụng
        readiness:
          include: readinessState     # chỉ thêm dependency vào đây khi đã cân nhắc kỹ
```

Ngay cả với readiness, cũng nên cân nhắc trước khi đưa DB dùng chung vào: nếu DB có sự cố, mọi pod cùng not-ready, Service không còn endpoint nào, client nhận lỗi kết nối thay vì một 503 có thông điệp rõ ràng từ ứng dụng.

**Graceful shutdown.** Khi pod bị dừng (deploy, scale down), cần làm hai việc theo đúng thứ tự: **ngừng nhận request mới**, rồi **làm xong request đang dở**.

```yaml
server:
  shutdown: graceful                           # mặc định từ Spring Boot 3.4; khai báo rõ cho chắc
spring:
  lifecycle:
    timeout-per-shutdown-phase: 20s            # thời gian tối đa chờ request đang dở
```

Trên Kubernetes còn một vấn đề nữa: việc rút pod khỏi endpoint và việc gửi `SIGTERM` cho container diễn ra **song song**. Trong vài giây, kube-proxy hoặc ingress ở các node khác có thể vẫn gửi request tới pod đang tắt. Cách xử lý phổ biến là thêm một khoảng chờ ngắn trước khi ứng dụng bắt đầu shutdown:

```yaml
# Trong Pod spec
terminationGracePeriodSeconds: 40          # > preStop (10s) + timeout-per-shutdown-phase (20s) + biên
containers:
  - name: app
    lifecycle:
      preStop:
        exec:
          command: ["sh", "-c", "sleep 10"]   # chờ endpoint được rút khỏi mọi node
```

Ngoài HTTP, nhớ tới consumer Kafka (dừng poll, commit offset), job đang chạy, và các tác vụ `@Async`.

**Scale và giới hạn của downstream.** Autoscale phản ứng chậm (vài chục giây đến vài phút) và có thể làm hại downstream: tăng từ 10 lên 50 pod, mỗi pod pool 40 connection, nghĩa là DB hoặc service phía sau phải chịu tới 2000 connection. Khi thiết kế, kiểm tra **tổng tài nguyên = tài nguyên mỗi pod × số pod tối đa** cho mọi tài nguyên dùng chung (connection DB, quota API bên ngoài).

### 8.4. Trade-off và giới hạn

- Warm-up làm thời gian khởi động dài hơn, ảnh hưởng tốc độ autoscale và rollout.
- Slow start chỉ có tác dụng khi có đủ pod cũ gánh phần tải còn lại; khi toàn bộ cluster vừa khởi động lại, slow start không giúp được, lúc đó phải dựa vào load shedding và rate limiting ở cửa vào.
- `preStop sleep` làm mỗi lần tắt pod chậm thêm vài giây.

### 8.5. Ai đang dùng

Tài liệu Kubernetes mô tả ba loại probe và cảnh báo về liveness probe cấu hình sai có thể gây lỗi dây chuyền. Spring Boot Actuator có availability state (`LivenessState`, `ReadinessState`) từ bản 2.3. Sự cố Slack ngày 22/02/2022 (Phần 10) là ví dụ thật về việc cache trống hàng loạt dẫn tới quá tải DB.

> **Khi phỏng vấn, trả lời gọn như sau:** "Pod mới chưa warm-up JIT, cache trống, pool chưa có connection, nên nhận ngay đủ tải sẽ chậm và sập; tôi warm-up và nạp cache trong ApplicationRunner trước khi readiness bật, và dùng slow start ở load balancer. Liveness chỉ kiểm tra chính ứng dụng; đưa DB vào liveness thì DB chập chờn làm mọi pod bị restart cùng lúc, gây thundering herd vào đúng DB đang yếu. Khi tắt, tôi dùng server.shutdown=graceful với timeout-per-shutdown-phase, thêm preStop sleep vài giây vì việc rút endpoint và SIGTERM diễn ra song song, và đặt terminationGracePeriodSeconds lớn hơn tổng. Khi autoscale tôi nhân tài nguyên mỗi pod với số pod tối đa để chắc downstream chịu được."

---

## Phần 9: Kiểm chứng bằng chaos engineering và load test

### 9.1. Bài toán: cấu hình đúng trên giấy, sai khi chạy thật

Mọi thứ trong file này là **giả thuyết** cho đến khi được kiểm chứng: timeout có đúng đơn vị không (Phần 2.1), breaker có mở khi downstream chậm không, fallback có chạy không, pool có chia đúng không. Một team có thể review YAML rất kỹ mà vẫn không phát hiện `ReadTimeoutHandler(20000)`. Cách duy nhất để biết chắc là **cố ý gây lỗi** trong môi trường có kiểm soát và quan sát.

### 9.2. Cách làm ngây thơ và vì sao hỏng

- **Chỉ unit test với mock**: mock trả exception ngay lập tức, không bao giờ mô phỏng được "chậm 5 giây" hay "pool cạn".
- **Load test với mô hình tải đóng** (xem 9.4): kết quả đẹp vì công cụ tự giảm tải khi server chậm.
- **Lần đầu tiên gặp lỗi là trên production lúc 2 giờ sáng**: không ai biết kill switch ở đâu, runbook đã cũ.

### 9.3. Chaos engineering

**Chaos engineering** là thực hành chủ động đưa lỗi vào hệ thống (giết instance, thêm latency, cắt mạng, làm đầy ổ đĩa) để kiểm chứng giả thuyết về khả năng chịu lỗi. Quy trình chuẩn:

1. Xác định **trạng thái ổn định** đo được (ví dụ: tỉ lệ đặt hàng thành công > 99%, p99 < 500 ms).
2. Đặt **giả thuyết**: "Nếu recommendation chậm 5 giây, trang thanh toán vẫn đạt trạng thái ổn định nhờ timeout 200 ms và fallback."
3. **Đưa lỗi vào**, bắt đầu với phạm vi nhỏ (một pod, môi trường staging, một phần nhỏ traffic).
4. **So sánh** với trạng thái ổn định. Sai khác là một lỗ hổng cần sửa.
5. Mở rộng dần phạm vi khi đã tự tin, luôn có nút dừng khẩn cấp.

Công cụ:
- **Chaos Monkey** (Netflix, khoảng 2011): ngẫu nhiên tắt instance trong giờ làm việc, buộc mọi service phải chịu được mất instance.
- **Chaos Monkey for Spring Boot** (dự án mã nguồn mở của codecentric): gắn vào ứng dụng Spring Boot, tạo các "assault" như thêm latency, ném exception, kill ứng dụng, nhắm vào các bean `@Service`, `@Repository`, `@RestController`... Rất hợp để kiểm tra Resilience4j hoạt động đúng.
- **Chaos Mesh**: nền tảng chaos cho Kubernetes (dự án CNCF), khai báo thí nghiệm bằng CRD như `PodChaos`, `NetworkChaos` (delay, loss, partition), `StressChaos`.
- **Gremlin**: nền tảng chaos engineering thương mại.
- **AWS Fault Injection Service (FIS)**: dịch vụ chaos có quản lý của AWS.
- **Toxiproxy** (Shopify): proxy TCP để thêm latency, cắt kết nối, giới hạn băng thông. Có module Testcontainers, rất hợp cho **integration test** trong CI.

```java
// Integration test: kiểm chứng timeout + fallback bằng Toxiproxy qua Testcontainers
@Test
void recommendationSlow_checkoutStillFast() throws Exception {
    Proxy proxy = toxiproxyClient.getProxy("recommendation");
    proxy.toxics().latency("slow", ToxicDirection.DOWNSTREAM, 5_000);   // thêm 5 giây latency

    long start = System.nanoTime();
    CheckoutPage page = checkoutClient.getCheckoutPage("cart-1");
    long tookMs = (System.nanoTime() - start) / 1_000_000;

    assertThat(page.recommendations()).isEqualTo(StaticFallbacks.bestSellers());
    assertThat(tookMs).isLessThan(500);      // timeout 200 ms + biên, chứ không phải 5 giây
}
```

### 9.4. Load test

Load test trả lời hai câu hỏi: năng lực thật là bao nhiêu (để đặt ngưỡng load shedding, size pool), và hệ thống cư xử ra sao khi **vượt** năng lực (có shed đúng không, có hồi phục sau khi tải giảm không).

- **Gatling**: viết kịch bản bằng Java, Kotlin hoặc Scala DSL, báo cáo HTML chi tiết, hợp với đội Java.
- **k6** (Grafana Labs): viết kịch bản bằng JavaScript, CLI gọn nhẹ, dễ đưa vào CI.
- **JMeter**: lâu đời, có GUI.

Một điểm senior nên biết: **mô hình tải mở và đóng** (open vs closed workload). Kiểu "N virtual user, mỗi user gửi request tiếp theo khi đã nhận xong response" là mô hình đóng: khi server chậm, công cụ tự động gửi ít đi, nên **che giấu** đúng hiện tượng quá tải bạn muốn đo (hiện tượng sai lệch đo lường này thường được gọi là **coordinated omission**). Traffic thật từ internet là mô hình mở: người dùng mới vẫn đến bất kể server đang chậm. Để test quá tải, dùng chế độ "tốc độ đến cố định" (arrival rate), ví dụ executor `constant-arrival-rate` của k6, hay `constantUsersPerSec` của Gatling.

```javascript
// k6: 2000 request/giây trong 5 phút, bất kể server trả lời nhanh hay chậm (mô hình mở)
export const options = {
  scenarios: {
    flash_sale: {
      executor: 'constant-arrival-rate',
      rate: 2000, timeUnit: '1s', duration: '5m',
      preAllocatedVUs: 500, maxVUs: 5000,
    },
  },
};
```

### 9.5. Game day

**Game day** là buổi diễn tập sự cố có lịch hẹn: cả đội (dev, SRE, on-call) cùng đưa một lỗi thật vào hệ thống (thường ở staging; đội trưởng thành có thể làm trên production với phạm vi giới hạn) và thực hành phát hiện, chẩn đoán, xử lý như sự cố thật. Mục tiêu không chỉ là kiểm tra code mà còn kiểm tra **con người và quy trình**: alert có kêu không, runbook có đúng không, kill switch có ai biết bật không. AWS Well-Architected Framework khuyến nghị tổ chức game day định kỳ.

### 9.6. Trade-off và giới hạn

- Chaos trên production cần mức trưởng thành cao về observability và khả năng rollback; bắt đầu từ staging và CI.
- Môi trường staging hiếm khi giống production về dữ liệu và tải, nên kết quả load test trên staging chỉ mang tính tương đối.
- Load test có thể làm hại hệ thống dùng chung (DB, API bên thứ ba); cần cô lập hoặc mock phía ngoài.

> **Khi phỏng vấn, trả lời gọn như sau:** "Cấu hình resilience chỉ là giả thuyết cho đến khi được kiểm chứng bằng lỗi thật. Tôi dùng chaos engineering theo quy trình: định nghĩa trạng thái ổn định, đặt giả thuyết, đưa lỗi vào ở phạm vi nhỏ rồi so sánh; công cụ có Chaos Monkey for Spring Boot, Chaos Mesh trên Kubernetes, và Toxiproxy với Testcontainers trong CI để test đúng kịch bản 'chậm 5 giây'. Load test bằng Gatling hoặc k6 để biết năng lực thật và xem hệ thống có shed và hồi phục đúng khi vượt tải, chú ý dùng mô hình tải mở để tránh coordinated omission. Game day giúp kiểm tra cả con người, alert và runbook chứ không chỉ code."

---

## Phần 10: Case study từ các công ty lớn

Phần này tóm tắt các nguồn công khai, có thể kiểm chứng, hay được nhắc tới trong phỏng vấn. Khi kể, hãy nói đúng nguồn và đúng mức độ chi tiết, đừng "thêm thắt".

### 10.1. Netflix: từ Hystrix đến adaptive concurrency limits

Netflix tạo ra **Hystrix** (mã nguồn mở khoảng năm 2012) để cô lập từng dependency bằng thread pool riêng, timeout, circuit breaker và fallback. Từ cuối năm 2018, README của Hystrix ghi rằng dự án **không còn được phát triển tích cực và ở chế độ bảo trì**; README khuyến nghị dự án mới dùng thư viện đang hoạt động như **Resilience4j**, và cho biết Netflix chuyển hướng sang các cách tiếp cận **thích ứng** phản ứng theo hiệu năng thời gian thực thay vì cấu hình tĩnh, tiêu biểu là thư viện **concurrency-limits**. Spring Cloud đã loại module Hystrix khỏi release train 2020.0.

Bài học: cấu hình tĩnh (thread pool size, timeout) khó bảo trì khi hệ thống có hàng trăm dependency thay đổi liên tục; hướng đi là để hệ thống tự đo và tự điều chỉnh.

### 10.2. Amazon Builders' Library

Ba bài đáng đọc nhất cho chủ đề này:
- **"Timeouts, retries, and backoff with jitter"** (Marc Brooker): chọn timeout theo percentile latency, retry ở một tầng, exponential backoff kết hợp jitter, giới hạn retry bằng token bucket.
- **"Using load shedding to avoid overload"** (David Yanacek): phân biệt throughput và goodput, vì sao server quá tải mà không shed sẽ có goodput rơi mạnh, ưu tiên request, bỏ qua request đã hết hạn.
- **"Avoiding insurmountable queue backlogs"** (David Yanacek): hệ thống dựa trên hàng đợi khi tồn đọng lớn có thể mất rất lâu mới xử lý hết; các kỹ thuật như tách hàng đợi theo khách hàng để một khách không làm tắc cả hệ thống, ưu tiên dữ liệu mới, đặt thời hạn cho message.

### 10.3. Google SRE book

- **Chương "Handling Overload"**: criticality bốn mức, client-side adaptive throttling (thường K = 2), retry budget (tối đa 3 lần thử cho mỗi request, tỉ lệ retry mỗi client dưới 10%), và lời khuyên khi backend báo quá tải thì không retry mà để lỗi đi ngược lên; chỉ tầng ngay phía trên tầng từ chối mới retry.
- **Chương "Addressing Cascading Failures"**: nguyên nhân (cạn CPU, memory, thread, file descriptor), deadline propagation, vòng xoáy quá tải khi một instance chết làm tải dồn sang instance khác, và các biện pháp như load shedding, giới hạn hàng đợi, graceful degradation, test đến khi hỏng.

### 10.4. Stripe: "Scaling your API with rate limiters" (2017)

Paul Tarjan mô tả bốn lớp bảo vệ của Stripe: request rate limiter (mỗi user N req/s, cho phép burst), concurrent requests limiter (giới hạn số request đang chạy mỗi user), fleet usage load shedder (giữ 20% năng lực cho request quan trọng; request không quan trọng vượt phần 80% của chúng bị trả 503), và worker utilization load shedder (tuyến phòng thủ cuối, cắt dần theo thứ tự ưu tiên, bắt đầu từ traffic test mode, và cắt chậm trong vài phút để tránh dao động). Rate limiter dùng token bucket trên Redis.

### 10.5. Facebook: "Fail at Scale" (ACM Queue, 2015)

Ben Maurer mô tả các nguyên nhân sự cố lớn ở Facebook (thay đổi cấu hình, phụ thuộc cốt lõi, latency tăng làm cạn tài nguyên) và các kỹ thuật chống quá tải: biến thể CoDel trên hàng đợi (M = 5 ms, N = 100 ms), adaptive LIFO, kiểm soát concurrency phía client theo từng service, cùng các công cụ dashboard để chẩn đoán nhanh.

### 10.6. Sự cố AWS us-east-1 ngày 7/12/2021

Theo bản tóm tắt chính thức của AWS: một hoạt động **tự động mở rộng năng lực** cho một dịch vụ trên mạng chính của AWS đã kích hoạt hành vi bất thường ở một số lượng lớn client trong mạng nội bộ, tạo ra một **đợt tăng đột biến kết nối** làm quá tải các thiết bị mạng nối giữa mạng nội bộ và mạng chính. Độ trễ và lỗi do tắc nghẽn khiến client **thử kết nối lại và retry nhiều hơn**, duy trì tình trạng tắc nghẽn. AWS cho biết client có cơ chế backoff đã được kiểm thử, nhưng **một lỗi tiềm ẩn khiến chúng không backoff đúng mức** trong sự kiện này. Sự cố kéo dài nhiều giờ, ảnh hưởng tới nhiều dịch vụ, kể cả hệ thống giám sát nội bộ khiến việc chẩn đoán chậm hơn.

Bài học: retry và reconnect thiếu backoff có thể biến một sự kiện scaling bình thường thành tắc nghẽn tự duy trì; chính đường code xử lý lỗi (backoff) cũng phải được kiểm thử dưới tải thật.

### 10.7. Sự cố Slack ngày 22/02/2022

Theo bài post-mortem trên blog kỹ thuật của Slack: trong lúc nâng cấp Consul agent theo từng đợt 25% đội máy, một đợt trùng giờ cao điểm. Mỗi node cache (memcached) khi agent restart bị thay bằng một node trống, **tỉ lệ cache hit giảm**. Một truy vấn lấy thành viên của nhóm tin nhắn trực tiếp, vốn được cache che giấu, hóa ra là **scatter query** (phải hỏi mọi shard Vitess vì bảng được shard theo user). Khi cache miss tăng, tải đọc DB tăng nhanh hơn tỉ lệ miss, phần lớn truy vấn timeout, nên **cache không thể được nạp lại**, và client retry làm tải tăng thêm. Hệ thống rơi vào trạng thái quá tải tự duy trì: dừng việc nâng cấp không đủ để thoát ra.

Cách Slack khôi phục: **giới hạn tốc độ khởi động client** (rate limit boot request, ưu tiên người dùng đã có client chạy sẵn), nâng giới hạn dần từng bước nhỏ (lần đầu nâng quá nhiều làm tải tăng trở lại), và sửa truy vấn để chỉ đọc phần dữ liệu còn thiếu trong cache, đọc từ replica.

Bài học trực tiếp cho file này: cache trống hàng loạt là một dạng thundering herd (Phần 8); load shedding và rate limiting (Phần 5, 6) là công cụ để thoát khỏi trạng thái quá tải tự duy trì; retry làm tình hình xấu đi ([01-idempotency-va-retry-an-toan.md](01-idempotency-va-retry-an-toan.md)).

> **Khi phỏng vấn, trả lời gọn như sau:** "Tôi hay dẫn ba nguồn: hai chương Handling Overload và Addressing Cascading Failures của Google SRE về criticality, retry budget và deadline; Amazon Builders' Library về timeout, load shedding và goodput; Stripe về bốn lớp rate limiter và load shedder. Về sự cố thật, AWS us-east-1 tháng 12/2021 cho thấy client không backoff đúng biến một sự kiện scaling thành tắc nghẽn mạng kéo dài nhiều giờ, còn Slack ngày 22/02/2022 cho thấy cache trống làm lộ một scatter query, DB quá tải đến mức cache không nạp lại được, và họ thoát ra bằng cách rate limit việc khởi động client rồi nâng dần. Netflix đưa Hystrix về chế độ bảo trì, khuyến nghị Resilience4j và chuyển sang adaptive concurrency limits."

---

## Góc nhìn từ .NET

Nếu bạn đã quen hệ sinh thái .NET, phần lớn khái niệm trong file này có tương đương trực tiếp. Bảng dưới giúp map nhanh, sau đó là những khác biệt dễ nhầm.

| Khái niệm Java/Spring | Tương đương .NET | Ghi chú |
|---|---|---|
| Resilience4j CircuitBreaker, Retry, Bulkhead, TimeLimiter | Polly v8 resilience pipeline; `Microsoft.Extensions.Http.Resilience` | `AddStandardResilienceHandler()` gắn sẵn rate limiter, timeout tổng, retry, circuit breaker, timeout mỗi lần thử vào `HttpClient` |
| `record-exceptions`, `record-failure-predicate` | `ShouldHandle` (`PredicateBuilder`) trong options của từng strategy | Polly phân loại bằng predicate trên exception hoặc kết quả, giống `record-result-predicate` |
| `SemaphoreBulkhead` | `ConcurrencyLimiter` (`System.Threading.RateLimiting`) | .NET không cần thread pool bulkhead vì `async/await` không giữ thread khi chờ I/O |
| Connection pool theo downstream | `SocketsHttpHandler.MaxConnectionsPerServer`, mỗi named/typed client một handler | Mặc định `MaxConnectionsPerServer` là không giới hạn, ngược với Apache HttpClient 5 (mặc định 5 mỗi route) |
| Timeout của WebClient/RestClient | `HttpClient.Timeout` (mặc định 100 giây), `SocketsHttpHandler.ConnectTimeout` | 100 giây là quá dài cho gọi nội bộ, giống bẫy `pendingAcquireTimeout` 45 giây của Reactor Netty |
| Bucket4j, Spring Cloud Gateway `RequestRateLimiter` | ASP.NET Core rate limiting middleware (.NET 7+): `AddRateLimiter` với fixed window, sliding window, token bucket, concurrency limiter | Middleware mặc định là in-memory, mỗi instance một bộ đếm; cần tự hiện thực bản phân tán (Redis) |
| Netflix concurrency-limits | Không có thư viện chuẩn tương đương | Có thể dùng adaptive concurrency ở tầng proxy (Envoy) |
| Actuator liveness/readiness | ASP.NET Core Health Checks với tag, `MapHealthChecks("/health/live", ...)` lọc theo tag | Cùng nguyên tắc: live không kiểm tra DB |
| `server.shutdown=graceful` | `HostOptions.ShutdownTimeout`, `IHostApplicationLifetime` | Kestrel cũng ngừng nhận kết nối mới rồi chờ request đang dở |

Những khác biệt dễ nhầm nhất khi chuyển từ .NET sang:

**Thread có thật sự bị giữ không.** Trong ASP.NET Core, một request đang `await` HTTP call không giữ thread nào, nên kịch bản "cạn 200 thread Tomcat" ở Phần 1 ít gặp hơn (dù vẫn có thread pool starvation khi ai đó gọi `.Result` hay `.Wait()`). Trong Spring MVC truyền thống, mỗi request chờ I/O **giữ nguyên một platform thread**. Đây là lý do cộng đồng Java nói nhiều về bulkhead và thread pool đến vậy. Với virtual thread (Java 21), Java tiến gần mô hình của .NET, nhưng như Phần 1.4 đã phân tích, giới hạn chuyển sang connection pool và downstream, và điều này đúng cho cả .NET.

**Resilience gắn ở đâu.** .NET khuyến khích gắn resilience vào pipeline của `HttpClient` qua `IHttpClientFactory`, mỗi typed client một pipeline, nên "mỗi downstream một breaker, một pool" gần như là mặc định. Trong Spring, nếu bạn inject một `WebClient` dùng chung và gắn annotation ở service, bạn dễ vô tình dùng chung pool và breaker. Phải chủ động tạo bean client riêng cho từng downstream (Phần 4.5).

**Đơn vị của timeout.** .NET gần như luôn dùng `TimeSpan`, nên khó nhầm đơn vị. Java có nhiều API nhận `int`/`long` trần với đơn vị khác nhau (Netty giây, HikariCP mili giây, Feign mili giây). Quen dùng `Duration` sẽ tránh được bẫy ở Phần 2.1.

**Mã lỗi mặc định của rate limiter.** Middleware rate limiting của ASP.NET Core mặc định trả **503** (`RejectionStatusCode`), nhiều team đổi thành 429. Spring Cloud Gateway `RedisRateLimiter` trả 429, còn thư viện concurrency-limits trả 429 khi vượt limit. Hãy thống nhất quy ước: 429 khi client vượt quota, 503 khi server quá tải.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Vì sao nói dependency chậm nguy hiểm hơn dependency chết?**
<details><summary>Đáp án</summary>

Vì dependency chậm giữ tài nguyên của caller (thread, connection) trong suốt thời gian chờ, còn dependency chết trả lỗi ngay và giải phóng tài nguyên.

Theo Little's Law, số request đang dở dang bằng throughput nhân latency. Với 400 req/s, dependency chết (connection refused trong 1 ms) chỉ chiếm khoảng 0,4 thread; dependency chậm 5 giây cần tới 2000 thread, vượt xa 200 thread mặc định của Tomcat, làm toàn bộ service treo, kể cả các endpoint không dùng dependency đó. Xem Phần 1.3.

Điểm cộng: đưa ra phép tính cụ thể bằng Little's Law và nhắc rằng circuit breaker có slow-call threshold chính là cách biến "chậm" thành "chết sạch sẽ".

</details>

**Q2. Connect timeout, read timeout và response timeout khác nhau thế nào?**
<details><summary>Đáp án</summary>

Connect timeout giới hạn thời gian bắt tay TCP; read (socket) timeout giới hạn khoảng im lặng giữa hai lần nhận dữ liệu; response timeout giới hạn thời gian chờ phản hồi sau khi gửi request (ý nghĩa chính xác khác nhau giữa các thư viện).

Ngoài ra còn connection acquire timeout (chờ mượn connection từ pool) và deadline tổng cho cả lời gọi kể cả retry. Read timeout không giới hạn tổng thời gian: server trả dữ liệu nhỏ giọt vẫn có thể giữ kết nối rất lâu, nên cần deadline tổng (`Mono.timeout`, `TimeLimiter`). Xem Phần 2.2.

Điểm cộng: nhắc tới connection acquire timeout, loại hay bị quên và có giá trị mặc định rất dài (Reactor Netty 45 giây).

</details>

**Q3. Rate limiting khác load shedding thế nào?**
<details><summary>Đáp án</summary>

Rate limiting áp quota cho **từng chủ thể** (user, tenant, API key) để công bằng và chống lạm dụng; load shedding bảo vệ **tổng năng lực** của server bằng cách từ chối phần tải vượt quá, không quan tâm ai gửi.

Rate limiting thường trả 429 (bạn vượt quota của bạn); load shedding thường trả 503 (server đang quá tải). Cần cả hai, vì tổng quota của mọi tenant có thể vượt năng lực hệ thống khi tất cả cùng hoạt động. Xem Phần 5 và Phần 6.

Điểm cộng: nhắc Stripe dùng cả hai loại: hai rate limiter theo user và hai load shedder cấp toàn hệ thống.

</details>

**Q4. Liveness probe và readiness probe khác nhau ra sao? Có nên kiểm tra DB trong liveness?**
<details><summary>Đáp án</summary>

Liveness fail thì Kubernetes restart container; readiness fail thì pod bị rút khỏi load balancing nhưng không restart. Không nên kiểm tra DB trong liveness.

Nếu liveness phụ thuộc DB, khi DB chập chờn mọi pod cùng fail liveness, bị restart đồng loạt, khởi động lạnh cùng lúc và dồn kết nối vào DB đang yếu (thundering herd). Restart pod không sửa được DB. Liveness chỉ nên phản ánh trạng thái nội bộ của ứng dụng (Spring Boot `livenessState`). Xem Phần 8.3.

Điểm cộng: nhắc thêm startup probe cho ứng dụng khởi động chậm, và việc cân nhắc kỹ cả khi đưa DB vào readiness.

</details>

### Trung cấp

**Q5. Circuit breaker của bạn mở mỗi khi khách hàng nhập sai dữ liệu. Vì sao và sửa thế nào?**
<details><summary>Đáp án</summary>

Vì breaker đang đếm cả lỗi nghiệp vụ (4xx) là lỗi; mặc định Resilience4j coi mọi exception là failure, và Feign ném exception cho mọi status từ 400 trở lên.

Sửa bằng cách chỉ đếm lỗi hạ tầng: `record-failure-predicate` kiểm tra status ≥ 500, timeout, `IOException`; đưa exception nghiệp vụ vào `ignore-exceptions`; nếu client trả về `ResponseEntity` thay vì ném exception thì dùng `record-result-predicate`. Fallback cũng chỉ nên xử lý lỗi hạ tầng hoặc `CallNotPermittedException`, để lỗi nghiệp vụ đi thẳng tới người dùng. Xem Phần 3.2.

Điểm cộng: nói rõ ignore khác record-as-success: exception bị ignore không ảnh hưởng tỉ lệ lỗi theo bất kỳ hướng nào.

</details>

**Q6. Làm sao tính size connection pool cho một downstream?**
<details><summary>Đáp án</summary>

Dùng Little's Law: số connection đồng thời = lưu lượng gọi × latency, lấy p99 latency rồi nhân hệ số dự phòng (ví dụ 1,5 đến 2).

Ví dụ 400 call/s, p99 40 ms ⇒ 16, chọn 32–40. Size theo timeout (400 × 0,3 = 120) thì không từ chối request nào khi downstream chậm, nhưng giữ nhiều thread hơn và dồn thêm tải vào downstream đang yếu; thường nên chọn size theo p99 và để bulkhead cắt phần vượt. Kiểm tra tổng các pool nhỏ hơn số thread xử lý, và nhân với số pod để chắc downstream chịu được. Xem Phần 4.3.

Điểm cộng: nhắc mặc định nguy hiểm: Apache HttpClient 5 chỉ 5 connection mỗi route, Reactor Netty dùng chung một pool cho mọi host nếu không tách provider.

</details>

**Q7. Token bucket khác leaky bucket và sliding window thế nào? Implement phân tán ra sao?**
<details><summary>Đáp án</summary>

Token bucket cho phép burst tới capacity rồi giới hạn tốc độ trung bình; leaky bucket làm đầu ra đều tuyệt đối; fixed window bị burst gấp đôi ở biên; sliding window log chính xác nhưng tốn bộ nhớ; sliding window counter ước lượng bằng hai bộ đếm.

Với nhiều instance, đặt trạng thái trên Redis và cập nhật nguyên tử bằng Lua script (đọc token, nạp theo thời gian trôi qua, trừ, ghi lại, đặt TTL), hoặc dùng Bucket4j với proxy manager Redis, hoặc `RedisRateLimiter` của Spring Cloud Gateway. Cần quyết định fail open hay fail closed khi Redis lỗi, và đặt timeout ngắn cho lời gọi Redis. Xem Phần 6.

Điểm cộng: nhắc hot key và yêu cầu mọi key trong script nằm cùng slot với Redis Cluster.

</details>

**Q8. Timeout budget là gì? Vì sao timeout tầng ngoài phải lớn hơn tầng trong?**
<details><summary>Đáp án</summary>

Timeout budget là tổng thời gian cho phép của cả chuỗi gọi, được chia cho các tầng; tầng ngoài phải lớn hơn tổng thời gian thử của tầng trong, nếu không tầng trong tiếp tục làm việc cho một request mà tầng ngoài đã bỏ cuộc.

Ví dụ gateway 3 giây nhưng service bên trong retry 3 lần × 2 giây: sau 3 giây người dùng đã nhận 504, còn service vẫn đốt tài nguyên thêm 3 giây. Cách tốt nhất là deadline propagation: truyền deadline (gRPC dùng header `grpc-timeout`, gRPC Java truyền qua `Context`), mỗi tầng dùng `min(timeout riêng, thời gian còn lại)` và bỏ qua request đã hết hạn. Xem Phần 2.4.

Điểm cộng: chọn timeout theo p99.9 latency đo được, như Amazon Builders' Library gợi ý.

</details>

**Q9. Khi nào dùng ThreadPoolBulkhead thay vì SemaphoreBulkhead?**
<details><summary>Đáp án</summary>

Dùng SemaphoreBulkhead trong đa số trường hợp; ThreadPoolBulkhead khi cần thread gọi được giải phóng sớm (kết hợp TimeLimiter để bỏ chờ) hoặc cần cô lập mạnh tác vụ chậm, chấp nhận chi phí thread.

Semaphore chỉ đếm, call chạy trên thread của người gọi, rẻ và giữ được ThreadLocal (MDC, security context, transaction). ThreadPoolBulkhead chạy call trên pool riêng, trả `CompletableFuture`, mất ThreadLocal khi chuyển thread, và chỉ áp dụng cho method trả về `CompletionStage`. Với virtual thread, semaphore bulkhead gần như luôn đủ. Xem Phần 4.1.

Điểm cộng: nhắc bulkhead phải nhỏ hơn connection pool và thread pool thì mới có tác dụng.

</details>

### Senior

**Q10. Lúc 2 giờ sáng, dashboard báo breaker của pricing-service OPEN, nhưng team pricing khẳng định service của họ không có lỗi nào. Bạn điều tra thế nào?**
<details><summary>Đáp án</summary>

Nghi ngờ đầu tiên: request chưa hề tới được pricing; lỗi nằm ở phía caller, thường là connection pool dùng chung bị một downstream khác chậm chiếm hết.

Các bước: (1) xem loại exception mà breaker ghi nhận: nếu là "không lấy được connection" hoặc timeout khi chờ pool (Reactor Netty `PoolAcquireTimeoutException`, Apache HttpClient `ConnectionRequestTimeoutException`) thì đúng là pool cạn; (2) xem metric pool (đang dùng, đang chờ) và latency của các downstream khác dùng chung pool, tìm downstream đang chậm; (3) xem access log của pricing để xác nhận lượng request giảm chứ không phải lỗi. Khắc phục ngắn hạn: tắt tính năng gọi downstream chậm bằng kill switch hoặc force-open breaker của nó. Dài hạn: chia pool theo downstream, đưa lỗi lấy connection vào `ignore-exceptions` của breaker, đặt bulkhead nhỏ hơn pool. Xem Phần 4.4.

Điểm cộng: nhắc rằng downstream chậm (không lỗi) có thể chưa làm breaker của chính nó mở nếu thiếu slow-call threshold.

</details>

**Q11. Flash sale dự kiến traffic gấp 5 lần bình thường. Bạn chuẩn bị hệ thống thế nào?**
<details><summary>Đáp án</summary>

Đo năng lực thật, chuẩn bị nhiều lớp bảo vệ (rate limit, load shedding theo criticality, kill switch), scale trước, và diễn tập.

Cụ thể: (1) load test với mô hình tải mở để biết năng lực từng service và nút thắt (thường là DB); (2) scale trước sự kiện, warm-up cache và JVM, kiểm tra tổng connection DB khi số pod tăng; (3) rate limit theo user ở gateway để chặn bot và script; (4) load shedding ở service, ưu tiên đặt hàng và thanh toán, cắt trước gợi ý, thống kê, export; (5) chuẩn bị kill switch cho tính năng phụ và static fallback; (6) timeout, bulkhead, breaker riêng cho từng downstream, retry chỉ một tầng; (7) cân nhắc hàng đợi (waiting room hoặc message queue) cho thao tác đặt hàng để hấp thụ đỉnh; (8) game day trước sự kiện và có runbook. Xem Phần 5, 6, 7, 8.

Điểm cộng: nhắc tới goodput và việc 503 kèm Retry-After tốt hơn để mọi request chờ rồi cùng timeout.

</details>

**Q12. Ngưỡng load shedding tĩnh (ví dụ 150 request đồng thời) có vấn đề gì? Adaptive concurrency limit hoạt động thế nào?**
<details><summary>Đáp án</summary>

Ngưỡng tĩnh chỉ đúng với một tổ hợp request và một tình trạng hạ tầng; khi DB chậm, năng lực thật giảm nhưng ngưỡng không giảm, còn khi hệ thống rảnh thì ngưỡng lại cản trở.

Adaptive concurrency limit (thư viện Netflix concurrency-limits) đo latency liên tục và tự chỉnh limit giống điều khiển tắc nghẽn TCP. Thuật toán Vegas ước lượng số request đang xếp hàng bằng `limit × (1 − minRTT/sampleRTT)`: nhỏ hơn alpha thì tăng limit, lớn hơn beta thì giảm. Gradient2 so sánh trung bình latency ngắn hạn và dài hạn, giảm mạnh khi xu hướng hàng đợi kéo dài. Kết hợp partition để ưu tiên traffic quan trọng. Nhược điểm: khó dự đoán và khó debug hơn ngưỡng tĩnh. Xem Phần 5.5.

Điểm cộng: nhắc Envoy có filter adaptive concurrency, và kỹ thuật CoDel cùng adaptive LIFO của Facebook cho hàng đợi.

</details>

**Q13. Sau khi DB gặp sự cố 1 phút và hồi phục, hệ thống vẫn không trở lại bình thường suốt 1 giờ. Chuyện gì đang xảy ra và bạn xử lý thế nào?**
<details><summary>Đáp án</summary>

Hệ thống có thể đã rơi vào trạng thái quá tải tự duy trì (metastable failure): nguyên nhân ban đầu đã hết nhưng một vòng phản hồi giữ cho tải luôn vượt năng lực.

Các vòng phản hồi phổ biến: cache bị trống hoặc hết hạn nên mọi request đi xuống DB, DB quá tải nên không nạp lại được cache; client retry làm tải tăng gấp nhiều lần; hàng đợi tồn đọng lớn và hệ thống xử lý toàn request đã hết hạn. Cách xử lý: giảm tải đầu vào xuống dưới năng lực (load shedding, rate limit, tạm tắt tính năng phụ), tắt hoặc giảm retry, bỏ request và message đã quá hạn, rồi nâng giới hạn từng bước nhỏ khi cache đã ấm. Đây đúng là cách Slack khôi phục sự cố ngày 22/02/2022: rate limit việc khởi động client và nâng dần. Xem Phần 5 và Phần 10.7.

Điểm cộng: nhắc phòng ngừa: retry budget, jitter, warm-up cache, giới hạn hàng đợi, và kiểm tra deadline trước khi xử lý.

</details>

**Q14. Bạn review một service có `@CircuitBreaker` với fallback trả về `PaymentResult.SUCCESS`. Bạn nhận xét gì?**
<details><summary>Đáp án</summary>

Đây là fallback nguy hiểm: nó che giấu lỗi ở một thao tác ghi liên quan tới tiền, khiến hệ thống ghi nhận thanh toán thành công trong khi tiền chưa được trừ.

Fallback chỉ hợp với thao tác đọc và dữ liệu không quan trọng tuyệt đối. Với thanh toán, nên trả lỗi rõ ràng (503 kèm Retry-After) hoặc chuyển đơn sang trạng thái `PENDING_PAYMENT` và xử lý lại khi downstream hồi phục, với idempotency key để không trừ tiền hai lần. Ngoài ra cần kiểm tra fallback có bắt cả lỗi nghiệp vụ không (tham số `Throwable`), và annotation có bị self-invocation làm vô hiệu không. Xem Phần 3.5.

Điểm cộng: dẫn bài "Avoiding fallback in distributed systems" của Amazon về rủi ro của đường code hiếm khi chạy.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **`ReadTimeoutHandler(20000)` tưởng là 20 giây.**
   - (a) Sai: `new ReadTimeoutHandler(20000)` với ý định 20000 ms.
   - (b) Vì sao sai: constructor `int` của Netty nhận đơn vị giây, nên đây là 20000 giây (khoảng 5,5 giờ); request treo hàng giờ khi downstream gặp sự cố.
   - (c) Đúng: `new ReadTimeoutHandler(20, TimeUnit.SECONDS)` hoặc dùng `HttpClient.responseTimeout(Duration)`; luôn dùng kiểu có đơn vị.

2. **Read timeout được coi là timeout tổng.**
   - (a) Sai: "Read timeout 2 giây nên request không bao giờ quá 2 giây."
   - (b) Vì sao sai: read timeout là khoảng lặng giữa hai lần nhận dữ liệu; server trả nhỏ giọt có thể giữ kết nối rất lâu, và retry nhân thêm thời gian.
   - (c) Đúng: thêm deadline tổng (`Mono.timeout`, `TimeLimiter`, deadline propagation).

3. **Breaker đếm cả lỗi 4xx.**
   - (a) Sai: để mặc định "mọi exception là failure".
   - (b) Vì sao sai: lỗi nghiệp vụ (số dư không đủ, validation) không phản ánh sức khỏe downstream; breaker mở oan và chặn cả request hợp lệ.
   - (c) Đúng: `record-failure-predicate` chỉ đếm 5xx, timeout, I/O; đưa exception nghiệp vụ vào `ignore-exceptions`.

4. **Bulkhead lớn hơn tài nguyên thật.**
   - (a) Sai: bulkhead 2000 trong khi Tomcat 1000 thread và pool HTTP 200 connection.
   - (b) Vì sao sai: bulkhead không bao giờ đầy; call bị kẹt chờ ở pool thay vì bị từ chối nhanh.
   - (c) Đúng: bulkhead < pool của downstream < số thread xử lý; size bằng Little's Law.

5. **Một connection pool dùng chung cho mọi downstream.**
   - (a) Sai: một `WebClient` duy nhất cho mọi service, dùng `ConnectionProvider` mặc định.
   - (b) Vì sao sai: downstream chậm chiếm hết connection, call tới downstream khỏe bị timeout khi chờ pool, breaker của nó mở oan, dashboard chỉ sai thủ phạm.
   - (c) Đúng: mỗi downstream một provider/connection manager; lỗi lấy connection không tính vào breaker.

6. **Queue vô hạn "để không mất request".**
   - (a) Sai: `Executors.newFixedThreadPool` (queue không giới hạn) hoặc buffer reactive vô hạn.
   - (b) Vì sao sai: queue không tăng năng lực; latency tăng vô hạn, client bỏ đi, server xử lý toàn việc vô ích rồi OutOfMemoryError.
   - (c) Đúng: queue có giới hạn, từ chối sớm khi đầy, cân nhắc CoDel và adaptive LIFO.

7. **Rate limit đếm trong bộ nhớ từng pod cho quota theo tenant.**
   - (a) Sai: Bucket4j local 100 req/s trên 20 pod.
   - (b) Vì sao sai: quota thực tế thành 2000 req/s và thay đổi theo số pod.
   - (c) Đúng: trạng thái dùng chung trên Redis (Lua script, Bucket4j proxy manager, Gateway `RedisRateLimiter`).

8. **Trả 429 khi server quá tải.**
   - (a) Sai: "Quá tải thì trả 429 cho tất cả."
   - (b) Vì sao sai: 429 ngụ ý client vượt quota của chính nó; người vận hành và client hiểu sai nguyên nhân.
   - (c) Đúng: 429 cho vượt quota theo chủ thể, 503 kèm `Retry-After` khi server quá tải. (Một số thư viện mặc định khác, cần cấu hình cho thống nhất.)

9. **"Có virtual thread rồi thì không cần bulkhead."**
   - (a) Sai: bỏ bulkhead và timeout vì thread đã rẻ.
   - (b) Vì sao sai: Little's Law vẫn đúng; request dở dang vẫn chiếm connection, bộ nhớ và dồn tải vào downstream.
   - (c) Đúng: vẫn cần timeout và semaphore bulkhead; giới hạn chuyển sang connection pool và downstream.

10. **Liveness probe kiểm tra DB.**
    - (a) Sai: liveness dùng `/actuator/health` đầy đủ.
    - (b) Vì sao sai: DB chập chờn làm mọi pod restart cùng lúc, gây thundering herd vào DB.
    - (c) Đúng: liveness chỉ gồm `livenessState`; dependency (nếu cần) đưa vào readiness sau khi cân nhắc.

11. **Load test bằng mô hình tải đóng để đo quá tải.**
    - (a) Sai: "1000 virtual user, kết quả p99 vẫn đẹp."
    - (b) Vì sao sai: khi server chậm, công cụ tự gửi ít đi (coordinated omission), che giấu đúng hiện tượng cần đo.
    - (c) Đúng: dùng tốc độ đến cố định (`constant-arrival-rate` của k6, `constantUsersPerSec` của Gatling).

12. **Follow-up "breaker của bạn có đồng bộ giữa các pod không?"**
    - (a) Sai: "Có, breaker là toàn cục."
    - (b) Vì sao sai: breaker của Resilience4j nằm trong bộ nhớ từng instance; 30 pod là 30 breaker độc lập.
    - (c) Đúng: giải thích hệ quả (mỗi pod tự học, half-open nhân theo số pod, một instance hỏng trong 10 instance cần outlier detection ở load balancer).

---

## Bài tập thực hành

1. **Little's Law bằng thực nghiệm**: dựng service A (Tomcat `server.tomcat.threads.max=50`) gọi service B có endpoint `/slow?ms=...`. Bắn 100 req/s bằng k6 `constant-arrival-rate`, tăng latency của B từ 50 ms lên 2 giây. Quan sát metric `tomcat.threads.busy` và latency của một endpoint khác của A không gọi B. Sau đó thêm timeout 200 ms rồi bulkhead 10, so sánh.
2. **Bẫy đơn vị**: viết test chứng minh `new ReadTimeoutHandler(2)` timeout sau 2 giây, không phải 2 ms; sau đó sửa toàn bộ cấu hình trong project của bạn sang `Duration`.
3. **Breaker mở oan**: tái hiện Phần 4.4 với một `ConnectionProvider` dùng chung cho hai downstream; cho một downstream chậm và quan sát breaker của downstream còn lại mở. Sửa bằng pool riêng và `ignore-exceptions`, chạy lại.
4. **Phân loại lỗi**: cấu hình `record-failure-predicate` cho Feign client; viết test bắn 100 request trả 422 và xác nhận breaker vẫn CLOSED, sau đó bắn 100 request trả 503 và xác nhận breaker OPEN.
5. **Rate limiter phân tán**: hiện thực token bucket bằng Redis + Lua (Phần 6.4), chạy 3 instance sau một load balancer, xác nhận tổng lưu lượng mỗi tenant đúng quota. So sánh với Bucket4j proxy manager.
6. **Load shedding**: thêm `ConcurrencyShedFilter` (Phần 5.3), load test vượt năng lực 3 lần, so sánh goodput và p99 của request được chấp nhận khi có và không có shedding. Thử thay bằng `ConcurrencyLimitServletFilter` với `Gradient2Limit`.
7. **Chaos trong CI**: dùng Testcontainers + Toxiproxy viết test cho kịch bản "recommendation chậm 5 giây, checkout vẫn trả lời dưới 500 ms".
8. **Graceful shutdown**: deploy lên Kubernetes local (kind hoặc minikube), chạy load test liên tục trong khi rolling restart; đếm lỗi trước và sau khi thêm `server.shutdown=graceful` và `preStop sleep`.

---

## Tài liệu tham khảo

- Resilience4j documentation: https://resilience4j.readme.io/
- Resilience4j CircuitBreaker: https://resilience4j.readme.io/docs/circuitbreaker
- Netflix concurrency-limits: https://github.com/Netflix/concurrency-limits
- Netflix Hystrix (README, trạng thái maintenance): https://github.com/Netflix/Hystrix
- Netflix Tech Blog, "Fault Tolerance in a High Volume, Distributed System": https://techblog.netflix.com/2012/02/fault-tolerance-in-high-volume.html
- Amazon Builders' Library, "Timeouts, retries, and backoff with jitter": https://aws.amazon.com/builders-library/timeouts-retries-and-backoff-with-jitter/
- Amazon Builders' Library, "Using load shedding to avoid overload": https://aws.amazon.com/builders-library/using-load-shedding-to-avoid-overload/
- Amazon Builders' Library, "Avoiding insurmountable queue backlogs": https://aws.amazon.com/builders-library/avoiding-insurmountable-queue-backlogs/
- Amazon Builders' Library, "Avoiding fallback in distributed systems": https://aws.amazon.com/builders-library/avoiding-fallback-in-distributed-systems/
- Google SRE book, "Handling Overload": https://sre.google/sre-book/handling-overload/
- Google SRE book, "Addressing Cascading Failures": https://sre.google/sre-book/addressing-cascading-failures/
- Stripe, "Scaling your API with rate limiters": https://stripe.com/blog/rate-limiters
- Ben Maurer, "Fail at Scale", ACM Queue: https://queue.acm.org/detail.cfm?id=2839461
- AWS, Summary of the AWS Service Event in the Northern Virginia (US-EAST-1) Region (12/2021): https://aws.amazon.com/message/12721/
- Slack Engineering, "Slack's Incident on 2-22-22": https://slack.engineering/slacks-incident-on-2-22-22/
- gRPC, Deadlines: https://grpc.io/docs/guides/deadlines/
- Reactor Netty reference (HTTP client, connection pool): https://projectreactor.io/docs/netty/release/reference/
- Apache HttpClient 5: https://hc.apache.org/httpcomponents-client-5.4.x/
- Bucket4j: https://bucket4j.com/
- Spring Cloud Gateway, RequestRateLimiter: https://docs.spring.io/spring-cloud-gateway/reference/
- Spring Boot, Graceful Shutdown: https://docs.spring.io/spring-boot/reference/web/graceful-shutdown.html
- Spring Boot Actuator, Kubernetes probes: https://docs.spring.io/spring-boot/reference/actuator/endpoints.html
- Kubernetes, Liveness, Readiness and Startup Probes: https://kubernetes.io/docs/tasks/configure-pod-container/configure-liveness-readiness-startup-probes/
- Envoy, Adaptive concurrency filter: https://www.envoyproxy.io/docs/envoy/latest/configuration/http/http_filters/adaptive_concurrency_filter
- Chaos Monkey for Spring Boot: https://github.com/codecentric/chaos-monkey-spring-boot
- Chaos Mesh: https://chaos-mesh.org/
- Toxiproxy: https://github.com/Shopify/toxiproxy
- k6 scenarios and executors: https://grafana.com/docs/k6/latest/using-k6/scenarios/
- Gatling: https://docs.gatling.io/
- Polly: https://www.pollydocs.org/
- Microsoft.Extensions.Http.Resilience: https://learn.microsoft.com/dotnet/core/resilience/http-resilience
- ASP.NET Core rate limiting middleware: https://learn.microsoft.com/aspnet/core/performance/rate-limit
- Michael Nygard, *Release It!* (2nd ed.), Pragmatic Bookshelf
