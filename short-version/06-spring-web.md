# Spring Web (MVC, REST, WebFlux) — bản rút gọn

> Đọc trong khoảng 50–60 phút. Bản đầy đủ: [Spring MVC và REST API](../06-spring-web/01-spring-mvc-rest-api.md), [WebFlux và Reactive](../06-spring-web/02-webflux-reactive.md). Code chạy thử: [06-spring-web/examples](../06-spring-web/examples/README.md).

Phần lớn câu hỏi phỏng vấn về Spring Web xoay quanh Spring MVC: một request đi qua những tầng nào, chen code vào đâu, trả lỗi thế nào cho chuẩn, thiết kế API sao cho client retry an toàn. WebFlux thường chỉ được hỏi ở mức "khi nào nên dùng và vì sao không được block", nên file này dành khoảng 3/4 cho MVC và 1/4 cho WebFlux.

## Mục lục

- [1. DispatcherServlet và luồng xử lý request](#1-dispatcherservlet-và-luồng-xử-lý-request)
- [2. Mô hình thread-per-request](#2-mô-hình-thread-per-request)
- [3. Filter vs HandlerInterceptor vs AOP](#3-filter-vs-handlerinterceptor-vs-aop)
- [4. Controller và binding tham số](#4-controller-và-binding-tham-số)
- [5. ResponseEntity và chọn status code](#5-responseentity-và-chọn-status-code)
- [6. Bean Validation](#6-bean-validation)
- [7. Xử lý exception toàn cục và ProblemDetail](#7-xử-lý-exception-toàn-cục-và-problemdetail)
- [8. Thiết kế REST: idempotency, Idempotency-Key, pagination](#8-thiết-kế-rest-idempotency-idempotency-key-pagination)
- [9. WebFlux: khi nào dùng, khi nào không](#9-webflux-khi-nào-dùng-khi-nào-không)
- [10. Mono, Flux và "không có gì chạy cho tới khi subscribe"](#10-mono-flux-và-không-có-gì-chạy-cho-tới-khi-subscribe)
- [11. Event loop và quy tắc không được block](#11-event-loop-và-quy-tắc-không-được-block)
- [12. Backpressure](#12-backpressure)
- [Câu hỏi phỏng vấn hay gặp nhất](#câu-hỏi-phỏng-vấn-hay-gặp-nhất)
- [Bẫy kinh điển (tóm tắt)](#bẫy-kinh-điển-tóm-tắt)
- [Checklist trước buổi phỏng vấn](#checklist-trước-buổi-phỏng-vấn)

---

## 1. DispatcherServlet và luồng xử lý request

Bạn viết `@GetMapping("/orders/{id}")` và method "tự nhiên" được gọi. Ở giữa là cả một dây chuyền: ai đọc JSON thành object, ai đổi `"42"` thành `Long`, ai ghi kết quả thành JSON, ai bắt exception để trả 404? Interviewer rất hay yêu cầu mô tả dây chuyền này, vì hiểu nó thì bạn giải thích được hàng loạt hành vi lạ khác.

Spring MVC theo mô hình **Front Controller**: chỉ có **một servlet** tên `DispatcherServlet` nhận mọi request rồi điều phối tới đúng controller. (Servlet là component chạy trong servlet container như Tomcat để xử lý HTTP.) Trước khi tới `DispatcherServlet`, request đi qua chuỗi **Filter** của Tomcat, ví dụ filter encoding, filter của Spring Security.

Luồng xử lý một request `POST /api/v1/orders`:

```
HTTP request
  → Filter chain (encoding, Spring Security, correlation id...)
  → DispatcherServlet
      1. HandlerMapping: tìm method controller khớp URL + danh sách interceptor
      2. HandlerAdapter: "người biết cách gọi" loại handler đó
      3. interceptor.preHandle()        (trả false → dừng, không gọi controller)
      4. Gọi controller:
           - ArgumentResolver tạo từng tham số; @RequestBody → HttpMessageConverter (Jackson) đọc JSON; @Valid validate ở đây
           - method controller chạy
           - ReturnValueHandler: @ResponseBody/ResponseEntity → message converter GHI body ngay (theo header Accept)
      5. interceptor.postHandle()       (với REST: body đã được ghi xong)
      6. Có exception → chuỗi HandlerExceptionResolver → @ExceptionHandler / @ControllerAdvice
      7. interceptor.afterCompletion()  (luôn chạy nếu preHandle đã true, giống finally)
  → Filter chain (chiều ra) → response
```

Vài thuật ngữ cần nói được: **HandlerMapping** là "danh bạ" tra URL ra method; **HttpMessageConverter** chuyển đổi giữa body HTTP và object Java (Jackson cho JSON); **HandlerExceptionResolver** biến exception thành response. Converter được chọn theo `Content-Type` khi đọc và `Accept` khi ghi; không có converter phù hợp thì ra **415** (đọc) hoặc **406** (ghi).

Hai hệ quả của luồng này bị hỏi nhiều nhất:
- Với REST, body đã được ghi ở bước 4, nên **sửa header trong `postHandle` không còn tác dụng** (response có thể đã gửi đi). Muốn sửa response trước khi ghi thì dùng `ResponseBodyAdvice` hoặc Filter.
- **Exception ném trong Filter không tới được `@ControllerAdvice`**, vì lúc đó request chưa vào `DispatcherServlet`.

> 💡 Liên hệ .NET: `DispatcherServlet` tương đương routing + MVC của ASP.NET Core; Servlet Filter đứng trước nó tương đương middleware.

**Trả lời phỏng vấn:** *"Spring MVC dùng mô hình Front Controller: request qua filter chain của Tomcat rồi vào DispatcherServlet. DispatcherServlet hỏi HandlerMapping để tìm handler và interceptor, dùng HandlerAdapter để gọi; trước đó chạy preHandle. Argument resolver tạo tham số, với @RequestBody thì message converter Jackson đọc JSON và @Valid validate tại đây; giá trị trả về được converter ghi ra body ngay. Sau đó là postHandle, có exception thì đi qua HandlerExceptionResolver tới @ExceptionHandler, cuối cùng là afterCompletion. Hai hệ quả: với REST body đã ghi trước postHandle, và exception trong filter không tới ControllerAdvice."*

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=FilterInterceptorOrderTest` — in ra thứ tự Filter, Interceptor, Controller khi thành công, khi có exception và khi body sai.

📖 Chi tiết: [Phần 1 của bản full](../06-spring-web/01-spring-mvc-rest-api.md#phần-1-dispatcherservlet-và-luồng-xử-lý-request)

---

## 2. Mô hình thread-per-request

Mặc định, Spring MVC chạy theo mô hình **thread-per-request**: mỗi request được **một thread của Tomcat** xử lý từ đầu đến cuối (pool mặc định tối đa 200 thread). Khi code gọi DB hay gọi HTTP sang service khác, thread đó **bị block**: nó ngồi chờ, không làm gì nhưng vẫn bị chiếm.

Mô hình này có một lợi ích lớn: vì cả request nằm trên một thread, các cơ chế dựa trên `ThreadLocal` (biến gắn riêng cho từng thread) hoạt động tự nhiên: MDC của log, `SecurityContext` của Spring Security, transaction của `@Transactional`. Đổi lại, có một rủi ro kinh điển: nếu một downstream chậm và bạn không đặt timeout, 200 thread lần lượt bị giữ chờ, request mới phải xếp hàng, cả app ngừng phản hồi dù CPU gần như rảnh. Hiện tượng lan truyền này gọi là **cascading failure**.

Có hai cách nới giới hạn này mà không bỏ MVC:
- **Virtual threads** (Java 21, Boot 3.2+): bật `spring.threads.virtual.enabled=true`, mỗi request chạy trên một thread nhẹ do JVM quản lý; khi chờ I/O, JVM "tháo" nó khỏi thread thật, nên block trở nên rẻ (chi tiết ở [mục 9](#9-webflux-khi-nào-dùng-khi-nào-không)).
- **Async MVC**: controller trả `CompletableFuture`, `DeferredResult`, `SseEmitter` hoặc `StreamingResponseBody`; thread Tomcat được trả về pool ngay, phần việc còn lại chạy ở thread khác. Lưu ý ThreadLocal (MDC, SecurityContext) không tự lan sang thread mới.

> ⚠️ Bẫy: HTTP client mặc định thường có timeout **vô hạn**. Luôn đặt connect timeout và read timeout, kèm circuit breaker khi gọi service khác.

**Trả lời phỏng vấn:** *"Spring MVC mặc định là thread-per-request: một thread Tomcat giữ suốt request, kể cả lúc chờ DB hay HTTP. Nhờ vậy ThreadLocal như MDC, SecurityContext, transaction hoạt động được. Rủi ro là downstream chậm mà không có timeout thì pool 200 thread cạn và cả app treo. Tôi luôn đặt timeout, dùng circuit breaker, và với Java 21 thì bật virtual threads để blocking trở nên rẻ."*

📖 Chi tiết: [Phần 1 của bản full](../06-spring-web/01-spring-mvc-rest-api.md#phần-1-dispatcherservlet-và-luồng-xử-lý-request) (mục 1.6) và [Phần 11 của bản full](../06-spring-web/01-spring-mvc-rest-api.md#phần-11-http-client-resttemplate-webclient-restclient-http-interface-openfeign) (timeout cho HTTP client)

---

## 3. Filter vs HandlerInterceptor vs AOP

Giả sử bạn cần: (1) đọc header `X-Tenant-Id` cho **mọi** request, (2) chặn các method controller có annotation `@AdminOnly`, (3) ghi audit mỗi khi service `placeOrder` được gọi. Spring có ba cơ chế để "chen code", nằm ở ba tầng khác nhau:

```
Request → [Filter] → DispatcherServlet → [Interceptor.preHandle] → Controller → [AOP proxy] → Service
          (Servlet)                        (biết handler nào)                    (bất kỳ bean nào)
```

- **Servlet Filter** thuộc chuẩn Servlet, chạy **trước** `DispatcherServlet`, làm việc với request/response thô và có thể bọc hoặc thay chúng. Nó **không biết** controller nào sẽ xử lý. Áp dụng cho mọi request, kể cả static resource. Chặn bằng cách không gọi `chain.doFilter()`. Spring Security chính là một filter.
- **HandlerInterceptor** thuộc Spring MVC, chạy **bên trong** `DispatcherServlet`, quanh handler. Nó **biết handler** (class, method, annotation qua `HandlerMethod`). Chặn bằng cách cho `preHandle` trả `false`. Phải đăng ký tường minh trong `WebMvcConfigurer.addInterceptors`.
- **Spring AOP** bọc quanh method của **bất kỳ bean nào**, không liên quan HTTP; nó thấy tham số và giá trị trả về.

Vậy: đọc tenant cho mọi request dùng **Filter**; kiểm tra `@AdminOnly` dùng **Interceptor** (vì cần biết method); audit service dùng **AOP**.

```java
@Component
public class TenantFilter extends OncePerRequestFilter {   // chạy đúng 1 lần mỗi request
    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        TenantContext.set(req.getHeader("X-Tenant-Id"));   // ThreadLocal
        try { chain.doFilter(req, res); }                  // cho request đi tiếp
        finally { TenantContext.clear(); }                 // BẮT BUỘC dọn: thread Tomcat được tái sử dụng
    }
}
```

| | Filter | HandlerInterceptor | AOP |
|---|---|---|---|
| Thuộc về | Chuẩn Servlet | Spring MVC | Spring core |
| Biết handler nào? | Không | Có | Có (join point) |
| Hợp cho | Security, CORS, encoding, correlation id, log request | Phân quyền theo annotation, locale, đo thời gian handler | Transaction, cache, audit nghiệp vụ, retry |

> ⚠️ Bẫy: đọc body request trong Filter sẽ tiêu thụ stream, controller không đọc được nữa. Dùng `ContentCachingRequestWrapper`, và chỉ đọc nội dung cache **sau** `chain.doFilter()`.

**Trả lời phỏng vấn:** *"Filter thuộc chuẩn Servlet, chạy trước DispatcherServlet với request/response thô và không biết handler, nên dùng cho security, CORS, encoding, correlation id. Interceptor thuộc Spring MVC, chạy quanh handler và biết method, annotation, hợp cho phân quyền theo annotation hay đo thời gian. AOP bọc method của bất kỳ bean nào, không liên quan HTTP, dùng cho transaction, cache, audit. postHandle không sửa được header với REST vì body đã ghi, phải dùng ResponseBodyAdvice hoặc filter."*

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=FilterInterceptorOrderTest` — thấy filter bọc ngoài interceptor, và body đã được ghi trước `postHandle`.

📖 Chi tiết: [Phần 2 của bản full](../06-spring-web/01-spring-mvc-rest-api.md#phần-2-filter-vs-handlerinterceptor-vs-aop)

---

## 4. Controller và binding tham số

**`@RestController`** là `@Controller` cộng `@ResponseBody` trên mọi method: giá trị trả về được ghi thẳng vào body (thành JSON) thay vì được hiểu là tên view HTML.

```java
@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class OrderController {
    private final OrderService service;

    @GetMapping("/{id}")
    public OrderDto get(@PathVariable Long id) { return service.find(id); }

    @PostMapping
    public ResponseEntity<OrderDto> create(@Valid @RequestBody CreateOrderRequest req,
                                           UriComponentsBuilder uri) {
        OrderDto created = service.create(req);
        return ResponseEntity.created(uri.path("/api/v1/orders/{id}").buildAndExpand(created.id()).toUri())
                             .body(created);                                   // 201 + Location
    }
}

public record CreateOrderRequest(@NotNull Long customerId,
                                 @NotEmpty List<@Valid OrderLine> lines) {}     // @Valid để validate từng phần tử
```

Mỗi annotation lấy dữ liệu từ một chỗ:
- **`@PathVariable`**: từ một đoạn trong URL (`/orders/{id}`), mặc định bắt buộc. Dùng để **định danh resource**.
- **`@RequestParam`**: từ query string (`?status=PAID`), có `required` và `defaultValue`. Dùng cho **lọc, sắp xếp, phân trang**.
- **`@RequestBody`**: đọc body qua message converter. Body chỉ đọc được **một lần**, nên mỗi method chỉ có một `@RequestBody`.
- **`@RequestHeader`**, **`@CookieValue`**: lấy header, cookie. **`@ModelAttribute`**: gom nhiều query param vào một object, hợp cho bộ lọc nhiều tiêu chí.

> ⚠️ Bẫy khi lên Spring 6 (Boot 3): **trailing slash không còn khớp mặc định**, `/api/v1/orders/` trả 404 trong khi Boot 2 vẫn chạy.

> 💡 Liên hệ .NET: `@PathVariable`, `@RequestParam`, `@RequestBody`, `@RequestHeader` tương ứng `[FromRoute]`, `[FromQuery]`, `[FromBody]`, `[FromHeader]`.

**Trả lời phỏng vấn:** *"@RestController là @Controller cộng @ResponseBody, giá trị trả về được ghi thành JSON. @PathVariable lấy từ URL, dùng định danh resource; @RequestParam lấy từ query string, dùng lọc và phân trang; @RequestBody đọc body qua message converter, mỗi request một lần. Object lồng nhau muốn validate thì đặt @Valid trên field. Khi lên Spring 6, trailing slash không còn khớp mặc định."*

📖 Chi tiết: [Phần 3 của bản full](../06-spring-web/01-spring-mvc-rest-api.md#phần-3-controller-mapping-và-binding-tham-số)

---

## 5. ResponseEntity và chọn status code

Nếu method chỉ trả `OrderDto`, Spring luôn trả 200. REST đúng nghĩa cần nhiều hơn: tạo mới trả 201 kèm header `Location`, xóa trả 204, không thấy trả 404. **`ResponseEntity`** cho bạn kiểm soát cả status, header và body:

```java
return ResponseEntity.created(location).body(dto);   // 201 + Location
return ResponseEntity.accepted().build();            // 202: đã nhận, xử lý sau
return ResponseEntity.noContent().build();           // 204
return ResponseEntity.of(optionalDto);               // Optional rỗng → 404, có giá trị → 200
```

Chọn đúng status không chỉ để "đẹp": monitoring đếm lỗi theo status, client quyết định retry theo status (503 nên retry, 400 thì không), cache và proxy cũng hành xử theo status. Hai cặp hay bị nhầm:
- **401 vs 403**: 401 là "tôi không biết bạn là ai" (chưa đăng nhập, token hết hạn); 403 là "biết bạn là ai nhưng bạn không có quyền". Tên "Unauthorized" của 401 là do lịch sử đặt tên.
- **400 vs 422**: 400 cho request hỏng cú pháp hoặc validation lỗi; 422 cho request đúng cú pháp nhưng vi phạm nghiệp vụ (ví dụ đặt quá tồn kho). Quan trọng là thống nhất trong hệ thống.

Các mã khác hay gặp: **409** xung đột trạng thái (trùng unique, optimistic lock), **412** `If-Match` không khớp ETag, **429** bị rate limit (kèm `Retry-After`), **500** lỗi không lường trước (không lộ stack trace).

> ⚠️ Bẫy: không bao giờ trả `200 OK` với body `{"success": false}`. Monitoring sẽ thấy 100% thành công, retry và cache hoạt động sai.

**Trả lời phỏng vấn:** *"ResponseEntity cho tôi kiểm soát status, header và body. Tôi trả 201 kèm Location khi tạo mới, 204 khi xóa, 202 cho xử lý bất đồng bộ. 401 là chưa xác thực, 403 là không đủ quyền; 409 cho xung đột như optimistic lock; 412 khi If-Match không khớp; 429 kèm Retry-After khi rate limit. Không trả 200 với body báo lỗi vì monitoring và client sẽ hiểu sai."*

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=OrderApiTest` — kiểm tra các status 201/404/409/400/500/202 và body ProblemDetail.

📖 Chi tiết: [Phần 4 của bản full](../06-spring-web/01-spring-mvc-rest-api.md#phần-4-responseentity-và-http-status)

---

## 6. Bean Validation

Thay vì viết `if (req.customerId() == null) throw ...` ở mọi controller, **Bean Validation** cho bạn khai báo ràng buộc ngay trên field (`@NotNull`, `@Size`, `@Email`...) và framework tự kiểm tra. Implementation là Hibernate Validator, thêm bằng `spring-boot-starter-validation`. Thiếu starter này thì annotation vẫn compile nhưng **không có gì được kiểm tra**.

Validation chỉ chạy khi bạn **đánh dấu** tham số: `@Valid @RequestBody CreateOrderRequest req`. Hai annotation hay bị so sánh:
- **`@Valid`** (chuẩn Jakarta): kích hoạt validation và hỗ trợ **cascading**, tức validate cả object lồng bên trong khi đặt trên field hoặc phần tử list. Không hỗ trợ validation group.
- **`@Validated`** (của Spring): hỗ trợ **validation group** (cùng DTO áp ràng buộc khác nhau cho create và update). Đặt **trên class** (ví dụ `@Service`) thì bật **method validation** qua AOP proxy.

Validation lỗi ở chỗ khác nhau ném exception khác nhau, và bạn phải xử lý đủ:

| Tình huống | Exception | Mặc định |
|---|---|---|
| `@Valid @RequestBody` lỗi | `MethodArgumentNotValidException` | 400 |
| Constraint trực tiếp trên `@RequestParam`/`@PathVariable` (Spring 6.1+) | `HandlerMethodValidationException` | 400 |
| Class có `@Validated`, thường là service | `ConstraintViolationException` | **500 nếu bạn không viết handler** |
| JSON hỏng không parse được | `HttpMessageNotReadableException` | 400 |

Khi constraint có sẵn không đủ, bạn viết **custom constraint**: một annotation có `@Constraint(validatedBy = ...)` cộng một class implement `ConstraintValidator`. Quy ước là coi `null` hợp lệ, để việc bắt buộc giao cho `@NotNull`.

> ⚠️ Bẫy: validator kiểm tra "email đã tồn tại chưa" bằng repository **không thay được unique constraint ở DB**: hai request song song có thể cùng vượt qua kiểm tra rồi cùng insert.

> 💡 Liên hệ .NET: `[ApiController]` tự trả 400 khi model sai; Spring **bắt buộc** bạn ghi `@Valid`, quên là dữ liệu đi thẳng vào service.

**Trả lời phỏng vấn:** *"Tôi thêm starter validation, khai báo constraint trên DTO và đặt @Valid trước @RequestBody; object lồng nhau cần @Valid trên field để cascading. @Validated là của Spring, hỗ trợ group, và đặt trên class service thì bật method validation qua AOP. Request body lỗi ném MethodArgumentNotValidException, service ném ConstraintViolationException và nếu không xử lý sẽ thành 500. Custom constraint là annotation cộng ConstraintValidator, và không dùng nó thay unique constraint của DB."*

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=ValidationTest` — phân biệt 400 do validation, 400 do JSON hỏng, 415 do sai Content-Type; có custom constraint "bội số lô 100".

📖 Chi tiết: [Phần 5 của bản full](../06-spring-web/01-spring-mvc-rest-api.md#phần-5-bean-validation)

---

## 7. Xử lý exception toàn cục và ProblemDetail

Không xử lý tập trung thì mỗi controller trả lỗi một kiểu, có chỗ lọt cả stack trace, và client phải viết code riêng cho từng endpoint. Mục tiêu: **mọi lỗi có cùng một định dạng**, code nghiệp vụ chỉ cần ném exception có ý nghĩa.

**`@RestControllerAdvice`** đánh dấu một class chứa handler dùng chung cho mọi controller; mỗi method `@ExceptionHandler(XxxException.class)` xử lý một loại exception. Kế thừa **`ResponseEntityExceptionHandler`** để có sẵn xử lý cho các exception chuẩn của Spring MVC.

**ProblemDetail** là định dạng lỗi chuẩn theo RFC 7807 (nay là RFC 9457), content type `application/problem+json`, gồm các field `type`, `title`, `status`, `detail`, `instance` cộng field mở rộng tùy ý. Spring 6 hỗ trợ sẵn class `ProblemDetail`.

```java
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(OrderNotFoundException.class)
    public ProblemDetail notFound(OrderNotFoundException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        pd.setProperty("orderId", ex.getOrderId());           // field mở rộng
        return pd;
    }

    @ExceptionHandler(ConstraintViolationException.class)    // từ @Validated ở service, nếu thiếu sẽ thành 500
    public ProblemDetail badRequest(ConstraintViolationException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, ex.getMessage());
    }

    @ExceptionHandler(Exception.class)                       // fallback
    public ProblemDetail unknown(Exception ex) {
        log.error("Unhandled error", ex);                    // chi tiết chỉ ở log server
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error");
    }
}
```

Khi nhiều handler cùng khớp, Spring chọn handler cho exception **gần nhất trong cây kế thừa**. `@ExceptionHandler` đặt trong chính controller được ưu tiên hơn handler trong advice.

> ⚠️ Bẫy: exception trong Filter (ví dụ Spring Security từ chối token) **không tới `@ControllerAdvice`**. Spring Security xử lý bằng `AuthenticationEntryPoint` (401) và `AccessDeniedHandler` (403); muốn cùng format thì cấu hình hai thành phần này ghi ProblemDetail.

**Trả lời phỏng vấn:** *"Tôi dùng một @RestControllerAdvice kế thừa ResponseEntityExceptionHandler để có sẵn xử lý exception chuẩn của MVC, thêm @ExceptionHandler cho exception nghiệp vụ, và một fallback cho Exception chỉ log chi tiết ở server. Mọi lỗi trả ProblemDetail theo RFC 9457. Exception trong filter như Security không tới ControllerAdvice, nên tôi cấu hình AuthenticationEntryPoint và AccessDeniedHandler để thống nhất format."*

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=OrderApiTest` — xem body ProblemDetail cho 400/404/409/422/500 (handler ở `06-spring-web/examples/src/main/java/com/tutorial/web/error/GlobalExceptionHandler.java`).

📖 Chi tiết: [Phần 6 của bản full](../06-spring-web/01-spring-mvc-rest-api.md#phần-6-xử-lý-exception-toàn-cục-và-problemdetail)

---

## 8. Thiết kế REST: idempotency, Idempotency-Key, pagination

**Đặt tên resource**: dùng danh từ số nhiều (`GET /orders/42`), không dùng động từ (`/getOrder`), vì động từ đã nằm ở HTTP method. Hành động ngoài CRUD như hủy đơn thì mô hình thành sub-resource: `POST /orders/42/cancellation`.

**Safe và idempotent.** Method **safe** không đổi trạng thái server (GET, HEAD). Method **idempotent** là gọi một lần hay nhiều lần thì trạng thái server cuối cùng như nhau. Tính chất này quyết định client hay gateway có được **tự động retry** khi timeout hay không.

| Method | Idempotent? | Vì sao |
|---|---|---|
| GET, PUT, DELETE | Có | PUT thay thế toàn bộ resource bằng cùng nội dung; DELETE lần 2 có thể trả 404 nhưng trạng thái server như nhau |
| POST | Không | Gửi 3 lần có thể tạo 3 bản ghi |
| PATCH | Không đảm bảo | "Đặt status = PAID" thì idempotent, "tăng số lượng thêm 1" thì không |

**Idempotency-Key cho POST.** Người dùng bấm "Thanh toán", server trừ tiền xong nhưng response bị mất do mạng; app timeout và retry, khách bị trừ hai lần. Giải pháp: client sinh một UUID cho mỗi **thao tác** và gửi trong header `Idempotency-Key`; lần retry dùng lại đúng key đó. Server:
1. Tra key trong store (bảng DB có unique constraint trên key, hoặc Redis `SET NX` có TTL).
2. Chưa có: xử lý nghiệp vụ, lưu response kèm key.
3. Đã có và xong: **trả lại đúng response cũ**, không xử lý lại. Đang xử lý dở: 409. Cùng key mà body khác: 422.

Điểm tinh tế: hai request cùng key đến **cùng lúc** đều có thể không thấy key ở bước tra cứu. Nhưng vì key là primary key, request thứ hai lỗi trùng khóa khi commit và cả transaction của nó rollback. **Unique constraint của DB là tuyến phòng thủ cuối cùng.**

**Pagination.** Có hai kiểu:
- **Offset** (`?page=2&size=20`, SQL `LIMIT 20 OFFSET 40`): đơn giản, nhảy trang tùy ý. Nhưng offset lớn rất chậm (lấy trang 10.000 thì DB vẫn quét qua 200.000 dòng rồi bỏ), và kết quả lệch khi dữ liệu thay đổi giữa hai lần gọi.
- **Keyset/cursor** (`?after=<createdAt>_<id>`): server truy vấn `WHERE (created_at, id) < (:ts, :id) ORDER BY created_at DESC, id DESC LIMIT 20`. Có index phù hợp thì DB nhảy thẳng tới vị trí, nhanh bất kể sâu tới đâu, nhưng không nhảy trang tùy ý được. Hợp cho feed, infinite scroll.

Luôn **giới hạn `size` tối đa** và **whitelist field được sort**. `COUNT(*)` để tính tổng trang rất đắt với bảng lớn; cân nhắc `Slice` (chỉ biết còn trang sau hay không).

**Không trả entity JPA trực tiếp**, dùng DTO (record): trả entity làm lộ field nội bộ, gây `LazyInitializationException` hoặc N+1 khi serialize quan hệ lazy, vòng lặp vô hạn với quan hệ hai chiều, và trói API vào schema DB.

**Trả lời phỏng vấn:** *"GET, PUT, DELETE idempotent; POST không, nên với thanh toán hay tạo đơn tôi dùng Idempotency-Key: lưu key với unique constraint, retry thì trả lại response cũ, cùng key khác body thì 422, và unique constraint chặn hai request song song. Phân trang offset đơn giản nhưng chậm khi sâu và lệch khi dữ liệu đổi; feed lớn tôi dùng keyset. Luôn giới hạn page size, whitelist field sort, và trả DTO chứ không trả entity."*

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=IdempotencyTest` — retry không key thì đặt trùng lệnh; cùng key thì trả lệnh cũ; khác body thì 422; 16 thread song song chỉ tạo một lệnh.

📖 Chi tiết: [Phần 7 của bản full](../06-spring-web/01-spring-mvc-rest-api.md#phần-7-rest-design-best-practices)

---

## 9. WebFlux: khi nào dùng, khi nào không

Nhớ lại [mục 2](#2-mô-hình-thread-per-request): với thread-per-request, mỗi request giữ một thread kể cả lúc chờ I/O, nên khi downstream chậm thì pool cạn dù CPU rảnh. **Reactive programming** giải bài toán này theo hướng **non-blocking**: thread không ngồi chờ I/O, mà gửi yêu cầu đi, đăng ký callback "có kết quả thì gọi tôi", rồi đi phục vụ việc khác. Nhờ vậy vài thread (xấp xỉ số core) phục vụ được hàng chục nghìn kết nối. **Spring WebFlux** là web stack reactive của Spring, chạy trên Netty thay vì Tomcat.

> ⚠️ Bẫy: reactive **không làm một request đơn lẻ nhanh hơn**. Query mất 100ms vẫn mất 100ms. Thứ reactive mang lại là **khả năng mở rộng** dưới tải I/O cao với ít tài nguyên.

Cái giá phải trả: code khó đọc và khó debug (stack trace không chỉ ra code của bạn), **toàn bộ stack phải non-blocking** (driver DB reactive như R2DBC thay cho JDBC/JPA, `WebClient` thay `RestTemplate`), và `ThreadLocal` không dùng được theo cách cũ vì request nhảy qua nhiều thread (phải dùng Reactor `Context`).

**Virtual threads thay đổi quyết định này.** Virtual thread (Java 21) là thread nhẹ do JVM quản lý; khi nó block I/O, JVM "unmount" nó khỏi thread thật (carrier) để carrier chạy việc khác. Tức là **blocking trở nên rẻ**: bạn vẫn viết `repo.findById(id)` kiểu imperative, nhưng JVM làm đúng điều reactive làm thủ công. Với phần lớn ứng dụng CRUD/microservice, MVC + virtual threads đạt khả năng mở rộng gần như reactive. Hai lưu ý: trước Java 24, block bên trong `synchronized` làm virtual thread bị "ghim" (pinning) vào carrier; và nút cổ chai chuyển sang **connection pool** (10.000 virtual thread vẫn chỉ có 20 connection DB).

Khung quyết định:
1. CRUD, dùng JPA, team quen imperative: chọn **MVC**, thêm **virtual threads** nếu Java 21 và tải I/O cao.
2. Streaming (SSE, WebSocket), gateway, nhiều kết nối dài, cần **backpressure**, hoặc stack reactive có sẵn: chọn **WebFlux**.
3. **Không trộn**: WebFlux mà gọi JDBC khắp nơi là tệ nhất của cả hai: phức tạp của reactive cộng giới hạn của blocking.

> 💡 Liên hệ .NET: `async/await` của C# giải cùng bài toán "không giữ thread khi chờ I/O" nhưng code vẫn tuần tự; virtual threads của Java gần với cảm giác đó hơn là WebFlux.

**Trả lời phỏng vấn:** *"Với CRUD dùng JPA và team quen imperative, tôi chọn MVC, và với Java 21 thì bật virtual threads: JVM unmount virtual thread khi chờ I/O nên concurrency gần bằng reactive mà code vẫn đơn giản. WebFlux đáng giá khi cần streaming như SSE, WebSocket, gateway, cần backpressure, và toàn stack có driver non-blocking. Reactive không làm request nhanh hơn, nó tăng khả năng mở rộng. Tôi không dùng WebFlux mà gọi JDBC khắp nơi."*

📖 Chi tiết: [Phần 1](../06-spring-web/02-webflux-reactive.md#phần-1-reactive-programming-là-gì-vì-sao-cần) và [Phần 13 của bản full](../06-spring-web/02-webflux-reactive.md#phần-13-webflux-vs-mvc-vs-virtual-threads--khi-nào-chọn-gì)

---

## 10. Mono, Flux và "không có gì chạy cho tới khi subscribe"

**Project Reactor** là thư viện reactive WebFlux dùng, với hai kiểu chính:
- **`Mono<T>`** phát **0 hoặc 1** phần tử: tìm theo id, một lần gọi HTTP. `Mono<Void>` chỉ báo xong hoặc lỗi.
- **`Flux<T>`** phát **0 tới N** phần tử, có thể vô hạn: danh sách, stream sự kiện, SSE.

Khái niệm quan trọng nhất: **không có gì chạy cho tới khi có người subscribe**. Viết `.map(...)`, `.flatMap(...)` chỉ là **lắp ráp** pipeline (giống viết công thức nấu ăn); dữ liệu chỉ chảy khi có subscribe (bắt đầu nấu). Trong WebFlux, **framework subscribe** vào `Mono`/`Flux` mà controller trả về, nên bạn gần như không bao giờ tự gọi `subscribe()` trong code server; gọi tay nghĩa là "bắn rồi quên", mất kiểm soát lỗi và mất khả năng hủy.

```java
Mono<User> bad = Mono.just(callRemoteService());          // callRemoteService() CHẠY NGAY lúc lắp ráp
Mono<User> ok  = Mono.fromCallable(this::callRemoteService); // chỉ chạy khi subscribe

Mono<String> name  = userMono.map(User::name);                              // hàm trả giá trị thường → map
Mono<Order>  order = userMono.flatMap(u -> orderClient.latestOrder(u.id())); // hàm trả Mono → flatMap
```

Với dòng `bad`, lời gọi remote chạy ngay trên thread hiện tại (có thể là event loop), chạy kể cả khi không ai dùng kết quả, và nếu thêm `.retry(3)` thì retry chỉ phát lại giá trị đã tính sẵn, không gọi lại service.

Quy tắc `map` và `flatMap`: hàm trả **giá trị thường** dùng `map`; hàm trả **`Mono`/`Flux`** (gọi DB, gọi HTTP) dùng `flatMap`. Dùng nhầm `map` sẽ ra `Mono<Mono<Order>>`, Mono bên trong không bao giờ được subscribe, tức lời gọi HTTP không bao giờ chạy. Với `Flux`, `flatMap` chạy song song không giữ thứ tự (mặc định tới 256 lời gọi cùng lúc, nên **luôn đặt giới hạn**, ví dụ `flatMap(fn, 8)`), còn `concatMap` chạy tuần tự và giữ thứ tự.

> 💡 Liên hệ .NET: `Task` của C# là **eager**: gọi `GetUserAsync()` là request đã gửi đi. `Mono` là **lazy**: không subscribe thì không chạy, subscribe hai lần thì chạy hai lần.

**Trả lời phỏng vấn:** *"Mono phát 0 hoặc 1 phần tử, Flux phát 0 tới N, cả hai lazy. Khai báo chain chỉ là lắp ráp; dữ liệu chỉ chạy khi có subscribe, và trong WebFlux framework subscribe giá trị trả về của controller, nên tôi không tự gọi subscribe. Mono.just tính giá trị ngay, fromCallable chạy khi subscribe. map cho hàm đồng bộ, flatMap cho hàm trả Publisher; flatMap trên Flux phải giới hạn concurrency."*

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=MonoFluxBasicsTest` — thấy `just` chạy ngay còn `fromCallable` thì lazy, và khác biệt `flatMap`/`concatMap`.

📖 Chi tiết: [Phần 3 của bản full](../06-spring-web/02-webflux-reactive.md#phần-3-project-reactor-mono-và-flux) và [Phần 4](../06-spring-web/02-webflux-reactive.md#phần-4-operator-hay-dùng)

---

## 11. Event loop và quy tắc không được block

WebFlux mặc định chạy trên **Reactor Netty** theo mô hình **event loop**: chỉ có rất ít thread (mặc định `max(số CPU, 4)`, tên `reactor-http-nio-N`), mỗi thread là một vòng lặp vô hạn: hỏi hệ điều hành "kết nối nào có dữ liệu sẵn sàng?", chạy handler cho kết nối đó thật nhanh, rồi quay lại hỏi tiếp. Mỗi kết nối gắn cố định với một event loop, và code pipeline của bạn **mặc định chạy trên chính thread event loop đó**.

Vì thế **block event loop là thảm họa**: code của bạn block 100ms (gọi JDBC chẳng hạn) thì **mọi kết nối khác trên loop đó đứng im 100ms**. Với 4 event loop, chỉ cần 4 request đồng thời gọi code blocking là cả server tê liệt. So với MVC: Tomcat có 200 thread, một thread block chỉ ảnh hưởng đúng một request. WebFlux đánh đổi sự an toàn đó để lấy hiệu quả.

Những thứ block hay gặp: JDBC, JPA/Hibernate, `RestTemplate`/`RestClient`, `Thread.sleep`, `Future.get()`, `Mono.block()`, file I/O bằng `java.io`. Gọi `block()` trên thread của Reactor sẽ bị ném `IllegalStateException` ngay; các lời gọi blocking khác thì không tự phát hiện được, nên dùng **BlockHound** (Java agent ném lỗi khi có lời gọi blocking trên thread non-blocking) trong test, không bật ở production.

Nếu buộc phải gọi code blocking (DAO JDBC cũ, SDK chưa có bản reactive), chuyển nó sang pool dành cho blocking:

```java
Mono<Report> report = Mono.fromCallable(() -> dao.loadReport(id))   // lazy: chỉ chạy khi subscribe
                          .subscribeOn(Schedulers.boundedElastic()); // chạy trên pool blocking, không phải event loop
```

> ⚠️ Bẫy: đây là **lối thoát hiểm, không phải kiến trúc**. Nếu phần lớn code là blocking thì dùng MVC (kèm virtual threads).

**Trả lời phỏng vấn:** *"WebFlux chạy trên Reactor Netty với rất ít event loop thread, mặc định max của số CPU và 4, và code pipeline chạy trên chính các thread đó. Block event loop 100ms là mọi kết nối trên loop đó đứng 100ms, vài request blocking là cả server tê liệt. Nếu buộc phải gọi code blocking, tôi bọc bằng Mono.fromCallable cộng subscribeOn boundedElastic, và bật BlockHound trong test để bắt blocking vô tình."*

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=SchedulersAndBlockingTest` — quan sát code chạy trên thread nào và cách chuyển việc blocking sang `boundedElastic`.

📖 Chi tiết: [Phần 8](../06-spring-web/02-webflux-reactive.md#phần-8-threading-model-của-webflux-netty-event-loop) và [Phần 9 của bản full](../06-spring-web/02-webflux-reactive.md#phần-9-không-được-block-blockhound-và-cách-bọc-code-blocking)

---

## 12. Backpressure

Bài toán: consumer đọc Kafka 50.000 message/giây nhưng chỉ ghi DB được 5.000 message/giây. Không có gì kiểm soát thì message chất đống trong buffer, bộ nhớ phình to và cuối cùng `OutOfMemoryError`.

**Backpressure** ("áp lực ngược") là cơ chế để **consumer báo cho producer biết nó xử lý được bao nhiêu**. Reactor tuân theo đặc tả **Reactive Streams** (4 interface, có trong JDK 9 dưới tên `java.util.concurrent.Flow`): `Publisher` phát dữ liệu, `Subscriber` nhận qua các tín hiệu `onNext`/`onError`/`onComplete`, và `Subscription` là kênh điều khiển với `request(n)`. Consumer gọi `request(n)` khi sẵn sàng nhận thêm n phần tử, producer **không bao giờ gửi quá số được xin**.

Có những nguồn **không thể chậm lại** theo yêu cầu (sự kiện người dùng, giá cổ phiếu). Với chúng, Reactor cho chọn chiến lược:
- `onBackpressureBuffer(n)`: giữ tạm tối đa n phần tử, tràn thì báo lỗi.
- `onBackpressureDrop()`: downstream chưa xin thì bỏ phần tử, hợp với metric mất vài mẫu không sao.
- `onBackpressureLatest()`: chỉ giữ phần tử mới nhất, hợp với giá cổ phiếu, vị trí GPS.
- `limitRate(100)`: xin theo lô 100, dùng hết 75% thì xin lô tiếp, kiểm soát lượng dữ liệu "đang bay".

Đây là thứ MVC (kể cả với virtual threads) **không có sẵn**; đó là một lý do chính đáng để chọn WebFlux cho bài toán streaming.

**Trả lời phỏng vấn:** *"Backpressure là consumer chỉ request số phần tử nó xử lý được qua Subscription.request(n), producer không gửi quá, tránh tràn bộ nhớ khi producer nhanh hơn consumer. Đây là một phần của đặc tả Reactive Streams mà Reactor tuân theo. Với nguồn không chậm lại được, tôi chọn onBackpressureBuffer có giới hạn, Drop, Latest hoặc dùng limitRate tùy việc mất dữ liệu có chấp nhận được không."*

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=BackpressureTest` — thấy `request(n)`, `limitRate` xin theo lô, và `onBackpressureDrop` bỏ phần tử.

📖 Chi tiết: [Phần 2 của bản full](../06-spring-web/02-webflux-reactive.md#phần-2-reactive-streams-publisher-subscriber-subscription-backpressure)

---

## Câu hỏi phỏng vấn hay gặp nhất

**Q1. Mô tả luồng xử lý một request trong Spring MVC.**
<details><summary>Đáp án</summary>

Request qua filter chain, vào DispatcherServlet; HandlerMapping tìm handler và interceptor, HandlerAdapter gọi controller; message converter đọc/ghi body; exception được HandlerExceptionResolver xử lý.

Thứ tự đầy đủ: Filter, DispatcherServlet, HandlerMapping, `preHandle`, argument resolver (kèm `@Valid`), controller, return value handler ghi body, `postHandle`, exception resolver, `afterCompletion`, filter chiều ra. Điểm cộng: nêu được hai hệ quả (body đã ghi trước `postHandle`; exception trong filter không tới `@ControllerAdvice`).

</details>

**Q2. `@Controller` và `@RestController` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`@RestController` là `@Controller` cộng `@ResponseBody`: giá trị trả về được ghi thẳng vào body thành JSON thay vì được hiểu là tên view.

Với `@Controller` thuần, method trả `String` được hiểu là tên view và `ViewResolver` render HTML. Với `@RestController`, giá trị đi qua `HttpMessageConverter` (Jackson) theo header `Accept`.

</details>

**Q3. Filter, Interceptor và AOP khác nhau thế nào? Khi nào dùng cái nào?**
<details><summary>Đáp án</summary>

Filter chạy trước DispatcherServlet với request/response thô; Interceptor chạy quanh handler và biết handler nào; AOP bọc method của bất kỳ bean nào, không liên quan HTTP.

Filter cho security, CORS, encoding, correlation id. Interceptor khi cần biết method và annotation của controller. AOP cho transaction, cache, audit ở tầng service. Điểm cộng: Spring Security bản chất là một filter, và `postHandle` không sửa được header với REST.

</details>

**Q4. `@Valid` và `@Validated` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`@Valid` của Jakarta hỗ trợ cascading nhưng không hỗ trợ group; `@Validated` của Spring hỗ trợ group, và khi đặt trên class thì bật method validation qua AOP.

Method validation ở service ném `ConstraintViolationException`, mặc định thành 500 nếu không có handler. Điểm cộng: biết nhiều team tránh group bằng cách dùng hai DTO riêng cho create và update.

</details>

**Q5. Validation lỗi ở những chỗ khác nhau ném exception gì?**
<details><summary>Đáp án</summary>

`@Valid @RequestBody` ném `MethodArgumentNotValidException`; constraint trên `@RequestParam`/`@PathVariable` (Spring 6.1+) ném `HandlerMethodValidationException`; `@Validated` trên service ném `ConstraintViolationException`; JSON hỏng là `HttpMessageNotReadableException`.

Cần xử lý đủ trong `@RestControllerAdvice`, nhất là `ConstraintViolationException`, nếu không client nhận 500 thay vì 400.

</details>

**Q6. Xử lý exception toàn cục thế nào? ProblemDetail là gì?**
<details><summary>Đáp án</summary>

Dùng `@RestControllerAdvice` kế thừa `ResponseEntityExceptionHandler`, thêm `@ExceptionHandler` cho exception nghiệp vụ và một fallback cho `Exception`, tất cả trả `ProblemDetail`.

ProblemDetail là định dạng lỗi chuẩn RFC 7807/9457 với `type`, `title`, `status`, `detail`, `instance` và field mở rộng, giúp client xử lý lỗi thống nhất giữa các service. Fallback chỉ log chi tiết ở server, không lộ stack trace cho client.

</details>

**Q7. Exception từ Spring Security không đi qua `@ControllerAdvice`. Vì sao và xử lý thế nào?**
<details><summary>Đáp án</summary>

Vì Security là filter, chạy trước DispatcherServlet. Cấu hình `AuthenticationEntryPoint` (401) và `AccessDeniedHandler` (403) để ghi ProblemDetail.

Có thể inject `HandlerExceptionResolver` vào entry point và ủy quyền về `@ControllerAdvice` để dùng chung một nơi định nghĩa format. Các lỗi khác trong filter đi tới `/error` của Boot.

</details>

**Q8. 401 và 403 khác nhau thế nào? 400 và 422?**
<details><summary>Đáp án</summary>

401 là chưa xác thực ("không biết bạn là ai"), 403 là đã xác thực nhưng không đủ quyền. 400 là request hỏng cú pháp hoặc validation, 422 là đúng cú pháp nhưng vi phạm nghiệp vụ.

Tên "Unauthorized" của 401 là do lịch sử. Với 400/422 không có quy tắc tuyệt đối, quan trọng là thống nhất trong cả hệ thống.

</details>

**Q9. PUT và PATCH khác nhau thế nào? POST có idempotent không?**
<details><summary>Đáp án</summary>

PUT thay thế toàn bộ resource và idempotent; PATCH cập nhật một phần và không đảm bảo idempotent; POST không idempotent.

PATCH "đặt status = PAID" thì idempotent, "tăng thêm 1" thì không. POST có thể tạo bản ghi trùng khi retry, nên các thao tác như thanh toán cần Idempotency-Key.

</details>

**Q10. Thiết kế endpoint thanh toán chống double-submit/retry.**
<details><summary>Đáp án</summary>

Bắt buộc header `Idempotency-Key`, lưu key trong bảng có unique constraint, request trùng thì trả lại response đã lưu.

Bảng gồm key, hash của request, trạng thái, response, TTL. Đã xong thì trả response cũ; đang xử lý thì 409; cùng key khác body thì 422. Hai request song song cùng key bị unique constraint chặn, transaction sau rollback. Điểm cộng: scope key theo user và truyền key tiếp xuống payment provider.

</details>

**Q11. Thiết kế phân trang cho API danh sách lớn?**
<details><summary>Đáp án</summary>

Offset dễ làm nhưng chậm khi đi sâu và lệch khi dữ liệu thay đổi; với danh sách lớn hoặc feed, dùng keyset/cursor.

Keyset dùng `WHERE (created_at, id) < (:ts, :id)` với index phù hợp nên nhanh và ổn định, đổi lại không nhảy trang tùy ý. Luôn giới hạn page size, whitelist field sort, cân nhắc `Slice` để bỏ `COUNT(*)`.

</details>

**Q12. Vì sao không trả entity JPA trực tiếp từ controller?**
<details><summary>Đáp án</summary>

Vì lộ field nội bộ, gây vòng lặp và lỗi lazy loading khi serialize, trói API vào schema DB, và mở ra mass assignment khi bind ngược.

Quan hệ hai chiều gây `StackOverflowError`; quan hệ lazy gây `LazyInitializationException` hoặc N+1; client gửi thêm field như `role` có thể ghi đè dữ liệu nhạy cảm. Dùng DTO (record).

</details>

**Q13. Service gọi API bên ngoài chậm làm toàn bộ app không phản hồi. Phân tích.**
<details><summary>Đáp án</summary>

Với thread-per-request, mỗi request giữ một thread Tomcat chờ downstream; không có timeout thì 200 thread bị chiếm hết và mọi request khác phải xếp hàng.

Giải pháp: connect và read timeout, circuit breaker và bulkhead (giới hạn số thread dành cho một downstream), fallback, giới hạn connection pool, virtual threads. Điểm cộng: gọi đúng tên cascading failure.

</details>

**Q14. Khi nào chọn WebFlux thay MVC? Virtual threads thay đổi gì?**
<details><summary>Đáp án</summary>

WebFlux khi cần streaming (SSE, WebSocket), gateway, nhiều kết nối dài, backpressure, và toàn stack non-blocking. CRUD với JPA thì chọn MVC, thêm virtual threads nếu Java 21.

Virtual threads làm blocking trở nên rẻ vì JVM unmount thread khi chờ I/O, nên MVC đạt khả năng mở rộng gần reactive mà code vẫn đơn giản. Reactive không làm request nhanh hơn, chỉ tăng khả năng mở rộng.

</details>

**Q15. Vì sao không được block trong WebFlux?**
<details><summary>Đáp án</summary>

Vì WebFlux chỉ có vài event loop thread, mỗi thread phục vụ hàng nghìn kết nối; block một thread là mọi kết nối trên đó đứng im.

Nếu buộc phải gọi code blocking, bọc bằng `Mono.fromCallable(...).subscribeOn(Schedulers.boundedElastic())`. Dùng BlockHound trong test để phát hiện blocking vô tình.

</details>

**Q16. `Mono` và `Flux` khác nhau thế nào? "Nothing happens until you subscribe" nghĩa là gì?**
<details><summary>Đáp án</summary>

Mono phát 0 hoặc 1 phần tử, Flux phát 0 tới N. Cả hai lazy: khai báo chain chỉ là lắp ráp, dữ liệu chỉ chạy khi có subscribe.

Trong WebFlux framework subscribe giá trị trả về của controller. Bẫy kinh điển: `Mono.just(callRemote())` chạy ngay lúc lắp ráp, dùng `fromCallable` để lazy. Khác `Task` của C# vốn eager.

</details>

**Q17. Backpressure là gì?**
<details><summary>Đáp án</summary>

Là cơ chế consumer báo cho producer biết nó xử lý được bao nhiêu, qua `Subscription.request(n)`; producer không gửi quá số được xin.

Nó tránh tràn bộ nhớ khi producer nhanh hơn consumer. Với nguồn không chậm lại được, chọn `onBackpressureBuffer` có giới hạn, `Drop`, `Latest` hoặc `limitRate`.

</details>

---

## Bẫy kinh điển (tóm tắt)

1. **"Có `@NotNull` trên DTO là Spring tự kiểm tra."** Sai, vì constraint chỉ được kiểm tra khi có `@Valid`/`@Validated` và có starter validation. Nói đúng: "Phải đặt `@Valid` trước `@RequestBody`, khác `[ApiController]` của .NET."
2. **"Validation lỗi luôn trả 400."** Sai, vì `@Validated` ở service ném `ConstraintViolationException` mà mặc định không ai xử lý, nên thành 500. Nói đúng: "Phải có `@ExceptionHandler` cho nó trả 400."
3. **"Thêm header ở `postHandle` của interceptor."** Sai với REST, vì body đã được ghi và response có thể đã commit. Nói đúng: "Dùng `ResponseBodyAdvice` hoặc Filter."
4. **"`@ControllerAdvice` bắt được mọi exception."** Sai, exception trong filter (Security) xảy ra trước DispatcherServlet. Nói đúng: "Lỗi Security xử lý bằng `AuthenticationEntryPoint`/`AccessDeniedHandler`."
5. **Trả 200 với body `{"success": false}`.** Sai vì phá ngữ nghĩa HTTP, monitoring và retry hiểu sai. Nói đúng: "Trả đúng 4xx/5xx kèm ProblemDetail."
6. **HTTP client không đặt timeout.** Mặc định thường vô hạn, downstream treo làm cạn thread pool. Nói đúng: "Luôn đặt connect và read timeout, kèm circuit breaker."
7. **"WebFlux nhanh hơn MVC."** Sai, reactive không làm request nhanh hơn và với tải thấp hoặc CPU-bound chỉ thêm phức tạp. Nói đúng: "WebFlux tăng khả năng mở rộng khi tải I/O cao."
8. **Gọi `block()` hoặc dùng JPA trong WebFlux.** Làm đứng event loop. Nói đúng: "Nối tiếp bằng `flatMap`, dùng driver reactive; nếu phải dùng JPA thì chọn MVC."

---

## Checklist trước buổi phỏng vấn

- [ ] Giải thích được luồng request: Filter, DispatcherServlet, HandlerMapping, HandlerAdapter, interceptor, argument resolver, message converter, exception resolver.
- [ ] Giải thích được vì sao `postHandle` không sửa được header với REST và vì sao lỗi trong filter không tới `@ControllerAdvice`.
- [ ] Giải thích được thread-per-request, ThreadLocal hoạt động nhờ nó, và cascading failure khi thiếu timeout.
- [ ] Chọn được Filter, Interceptor hay AOP cho một yêu cầu cụ thể và nói được lý do.
- [ ] Giải thích được `@Valid` vs `@Validated`, và exception nào ứng với từng tình huống validation.
- [ ] Viết được `@RestControllerAdvice` trả ProblemDetail và nói được ProblemDetail gồm những field gì.
- [ ] Giải thích được safe/idempotent, thiết kế Idempotency-Key cho thanh toán, và chọn đúng status code (401/403, 400/422, 409, 412, 429).
- [ ] Giải thích được offset vs keyset pagination và vì sao không trả entity JPA.
- [ ] Giải thích được khi nào chọn WebFlux, khi nào MVC + virtual threads.
- [ ] Giải thích được Mono/Flux lazy, event loop không được block, và backpressure.
