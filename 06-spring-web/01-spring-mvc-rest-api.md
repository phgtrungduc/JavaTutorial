# 06.01. Spring MVC và thiết kế REST API

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 5–6 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: DispatcherServlet và luồng xử lý request](#phần-1-dispatcherservlet-và-luồng-xử-lý-request)
- [Phần 2: Filter vs HandlerInterceptor vs AOP](#phần-2-filter-vs-handlerinterceptor-vs-aop)
- [Phần 3: Controller, mapping và binding tham số](#phần-3-controller-mapping-và-binding-tham-số)
- [Phần 4: ResponseEntity và HTTP status](#phần-4-responseentity-và-http-status)
- [Phần 5: Bean Validation](#phần-5-bean-validation)
- [Phần 6: Xử lý exception toàn cục và ProblemDetail](#phần-6-xử-lý-exception-toàn-cục-và-problemdetail)
- [Phần 7: REST design best practices](#phần-7-rest-design-best-practices)
- [Phần 8: Jackson: cấu hình và cạm bẫy](#phần-8-jackson-cấu-hình-và-cạm-bẫy)
- [Phần 9: CORS](#phần-9-cors)
- [Phần 10: File upload/download](#phần-10-file-uploaddownload)
- [Phần 11: HTTP client: RestTemplate, WebClient, RestClient, HTTP Interface, OpenFeign](#phần-11-http-client-resttemplate-webclient-restclient-http-interface-openfeign)
- [Phần 12: OpenAPI với springdoc](#phần-12-openapi-với-springdoc)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Vẽ và giải thích được luồng một request: Filter, DispatcherServlet, HandlerMapping, Interceptor, HandlerAdapter, argument resolver và message converter, controller, return value handler, exception resolver.
- [ ] Nói được vai trò của `HttpMessageConverter`, `HandlerMethodArgumentResolver`, `HandlerExceptionResolver`, `ViewResolver`.
- [ ] Phân biệt được Filter, HandlerInterceptor và AOP, và biết chọn cái nào cho việc gì.
- [ ] Phân biệt được `@Controller` với `@RestController`, và các biến thể `@GetMapping`, `@PostMapping`...
- [ ] Biết mỗi annotation `@PathVariable`, `@RequestParam`, `@RequestBody`, `@RequestHeader`, `@ModelAttribute`, `@CookieValue` lấy dữ liệu từ đâu.
- [ ] Dùng được `ResponseEntity` để trả đúng status, ví dụ `201 Created` kèm `Location`, `204 No Content`.
- [ ] Phân biệt được `@Valid` với `@Validated`; biết dùng validation group, viết custom constraint, và cascading validation cho object lồng nhau.
- [ ] Biết mỗi tình huống validation lỗi ném exception nào: `MethodArgumentNotValidException`, `HandlerMethodValidationException`, `ConstraintViolationException`.
- [ ] Viết được `@RestControllerAdvice` kết hợp `@ExceptionHandler` và `ResponseEntityExceptionHandler`.
- [ ] Giải thích được `ProblemDetail` (RFC 7807, nay là RFC 9457) và cách Spring 6 hỗ trợ.
- [ ] Áp dụng được các nguyên tắc REST: đặt tên resource, versioning, idempotency (Idempotency-Key), phân trang, chọn status code đúng.
- [ ] Biết các mặc định Jackson của Boot, và xử lý được các bẫy: vòng lặp với entity hai chiều, `Long` trong JavaScript, tùy biến bằng customizer.
- [ ] Cấu hình được CORS trong MVC và khi có Spring Security.
- [ ] Xử lý được upload multipart, giới hạn kích thước, và download dạng streaming.
- [ ] So sánh được RestTemplate (maintenance), WebClient, RestClient (6.1), HTTP Interface và OpenFeign; biết chọn cho code mới.
- [ ] Giải thích được vì sao HTTP client luôn cần timeout và connection pool.
- [ ] Dùng được springdoc-openapi cho Boot 3.
- [ ] Ánh xạ được các khái niệm sang middleware và filter của ASP.NET Core.

---

## Phần 1: DispatcherServlet và luồng xử lý request

### 1.1. Bài toán: ai nhận request và giao cho controller?

Bạn viết một method `@GetMapping("/orders/{id}")` và nó "tự nhiên" được gọi khi có request `GET /api/v1/orders/42`. Ở giữa có cả một dây chuyền: ai đọc JSON trong body thành object, ai chuyển `"42"` thành `Long`, ai biến giá trị trả về thành JSON, ai bắt exception để trả 404? Interviewer rất hay yêu cầu "mô tả luồng xử lý request trong Spring MVC", và hiểu luồng này giúp bạn giải thích được hàng loạt hành vi khác (vì sao không sửa được header trong `postHandle`, vì sao lỗi trong filter không tới `@ControllerAdvice`...).

### 1.2. Ý tưởng: Front Controller

Spring MVC theo mô hình **Front Controller** ("bộ điều khiển cửa trước"): có **một servlet duy nhất** tên là `DispatcherServlet` (Spring Boot map nó vào đường dẫn `/`) nhận **mọi** request, rồi điều phối tới đúng controller. Servlet là khái niệm của Java EE/Jakarta EE: một component chạy trong servlet container (như Tomcat) để xử lý HTTP request.

> 💡 **Hình dung đời thường**: `DispatcherServlet` giống tổng đài của một công ty. Mọi cuộc gọi đều vào tổng đài; tổng đài viên tra danh bạ (HandlerMapping) để biết nối máy cho ai, chuẩn bị hồ sơ cần thiết (argument resolver), nối máy (gọi controller), rồi chuyển câu trả lời về cho khách theo đúng ngôn ngữ khách dùng (message converter theo header `Accept`).

> 💡 **Liên hệ .NET**: `DispatcherServlet` tương đương phần endpoint routing cộng MVC trong ASP.NET Core. Servlet `Filter` đứng trước nó tương đương **middleware**.

### 1.3. Luồng chạy từng bước

```
 HTTP request
     │
     ▼
 ┌──────────────── Servlet container (Tomcat) ───────────────────────────┐
 │ Filter chain: CharacterEncoding → Spring Security (DelegatingFilterProxy│
 │               → FilterChainProxy) → CorrelationId → ...                 │
 └───────────────────────────────┬─────────────────────────────────────────┘
                                 ▼
 DispatcherServlet.doDispatch()
   1. HandlerMapping.getHandler(request)
        RequestMappingHandlerMapping tìm @RequestMapping khớp
        → HandlerExecutionChain = handler (HandlerMethod) + danh sách HandlerInterceptor
   2. getHandlerAdapter(handler) → RequestMappingHandlerAdapter
   3. interceptor.preHandle(...)   (trả false → dừng, không gọi controller)
   4. adapter.handle(...)
        ├─ HandlerMethodArgumentResolver resolve từng tham số
        │    @RequestBody → HttpMessageConverter (Jackson) đọc body → object
        │    @PathVariable, @RequestParam → convert kiểu (ConversionService)
        │    @Valid → validate
        ├─ Gọi method controller
        └─ HandlerMethodReturnValueHandler xử lý giá trị trả về
             @ResponseBody / ResponseEntity → HttpMessageConverter ghi body (chọn theo Accept)
             String view name → ModelAndView
   5. interceptor.postHandle(...)  (với @ResponseBody: body ĐÃ được ghi rồi)
   6. processDispatchResult:
        - có exception → HandlerExceptionResolver chain
            (ExceptionHandlerExceptionResolver → @ExceptionHandler/@ControllerAdvice,
             ResponseStatusExceptionResolver → @ResponseStatus/ResponseStatusException,
             DefaultHandlerExceptionResolver → exception chuẩn của Spring MVC → 4xx/5xx)
        - có view → ViewResolver.resolveViewName → View.render (Thymeleaf...)
   7. interceptor.afterCompletion(...) (luôn chạy nếu preHandle đã true, kể cả exception)
     │
     ▼
 Filter chain (chiều ra) → response
```

Đi theo request `POST /api/v1/orders` với body JSON:

0. **Filter chain**: trước khi tới Spring MVC, request đi qua chuỗi **Filter** của servlet container: filter đặt encoding UTF-8, filter của Spring Security (kiểm tra token), filter gán correlation id... Bất kỳ filter nào cũng có thể chặn request lại.
1. **Tìm handler**: `DispatcherServlet` hỏi các **HandlerMapping**. `RequestMappingHandlerMapping` tra bảng các method có `@RequestMapping`/`@PostMapping` đã quét lúc khởi động, tìm ra `OrderController.create(...)`. Kết quả là một `HandlerExecutionChain`, gồm **handler** (method sẽ được gọi, kiểu `HandlerMethod`) cộng danh sách **HandlerInterceptor** áp dụng cho URL đó.
2. **Tìm adapter**: mỗi loại handler cần một cách gọi khác nhau. **HandlerAdapter** là lớp biết "cách gọi" một loại handler. Với method `@RequestMapping` là `RequestMappingHandlerAdapter`.
3. **`preHandle`** của từng interceptor chạy. Nếu một interceptor trả `false`, quá trình dừng, controller không được gọi.
4. **Gọi controller**, gồm ba bước con:
   - Với từng tham số của method, một **HandlerMethodArgumentResolver** tạo ra giá trị. Tham số `@RequestBody CreateOrderRequest req` được resolver đặc biệt giao cho **HttpMessageConverter** (ở đây là converter Jackson) đọc body JSON thành object. Tham số `@PathVariable Long id` được chuyển từ chuỗi sang `Long` bằng `ConversionService`. Nếu có `@Valid`, object được validate ngay ở đây.
   - Method controller chạy.
   - Giá trị trả về được một **HandlerMethodReturnValueHandler** xử lý. Với `@ResponseBody` hoặc `ResponseEntity`, nó lại dùng HttpMessageConverter để **ghi body ra response ngay lập tức**, chọn định dạng theo header `Accept` của client. Nếu method trả về tên view (`String`) thì tạo `ModelAndView` để render HTML.
5. **`postHandle`** của interceptor chạy. Lưu ý quan trọng: với REST (`@ResponseBody`), **body đã được ghi xong** ở bước 4, response có thể đã được gửi đi (commit), nên sửa header ở đây không còn tác dụng.
6. **Xử lý kết quả**: nếu có exception, `DispatcherServlet` đưa nó qua chuỗi **HandlerExceptionResolver**:
   - `ExceptionHandlerExceptionResolver` tìm method `@ExceptionHandler` phù hợp (trong controller hoặc `@ControllerAdvice`).
   - `ResponseStatusExceptionResolver` xử lý exception có `@ResponseStatus` hoặc `ResponseStatusException`.
   - `DefaultHandlerExceptionResolver` chuyển các exception chuẩn của Spring MVC thành mã 4xx/5xx phù hợp.
   
   Nếu không có exception và có view, **ViewResolver** đổi tên view thành object `View` (ví dụ template Thymeleaf) và render.
7. **`afterCompletion`** của interceptor luôn chạy nếu `preHandle` đã trả `true`, kể cả khi có exception. Đây là chỗ dọn dẹp (giống `finally`).
8. Response đi ngược qua filter chain và về client.

### 1.4. Các thành phần chính

| Thành phần | Vai trò | Implementation hay gặp |
|---|---|---|
| `HandlerMapping` | Tìm handler phù hợp cho request | `RequestMappingHandlerMapping`, `RouterFunctionMapping`, `SimpleUrlHandlerMapping` (static resource) |
| `HandlerAdapter` | Biết cách gọi một loại handler | `RequestMappingHandlerAdapter`, `HandlerFunctionAdapter` |
| `HandlerInterceptor` | Chạy logic trước/sau handler | Do bạn viết, `LocaleChangeInterceptor` |
| `HandlerMethodArgumentResolver` | Tạo giá trị cho từng tham số của method controller | `RequestResponseBodyMethodProcessor`, `PathVariableMethodArgumentResolver`, `PageableHandlerMethodArgumentResolver` |
| `HttpMessageConverter` | Chuyển đổi giữa body HTTP và object Java | `MappingJackson2HttpMessageConverter`, `StringHttpMessageConverter`, `ByteArrayHttpMessageConverter`, `ResourceHttpMessageConverter` |
| `HandlerExceptionResolver` | Chuyển exception thành response | Ba resolver ở bước 6 |
| `ViewResolver` | Đổi tên view thành `View` để render | `ThymeleafViewResolver`, `InternalResourceViewResolver` |

### 1.5. Content negotiation

**Content negotiation** là việc chọn định dạng dữ liệu. Converter được chọn dựa trên kiểu tham số/giá trị trả về, kết hợp header `Content-Type` (khi đọc body) và `Accept` (khi ghi body). Nếu không có converter phù hợp:
- Khi đọc: `415 Unsupported Media Type` (ví dụ client gửi XML mà server chỉ hiểu JSON).
- Khi ghi: `406 Not Acceptable` (client đòi `Accept: application/xml` mà server không tạo được XML).

### 1.6. Threading và async

Mặc định Spring MVC chạy theo mô hình **thread-per-request**: mỗi request được một thread của Tomcat xử lý từ đầu tới cuối (pool mặc định tối đa 200 thread). Đó là lý do các cơ chế dựa trên `ThreadLocal` (MDC của log, `SecurityContext`, transaction) hoạt động được. Với Boot 3.2+ và Java 21, bật `spring.threads.virtual.enabled=true` để mỗi request chạy trên một virtual thread.

Spring MVC cũng hỗ trợ xử lý bất đồng bộ (dựa trên Servlet 3 async): controller trả về `Callable`, `DeferredResult`, `CompletableFuture`, `ResponseBodyEmitter`, `SseEmitter` hoặc `StreamingResponseBody`. Khi đó thread Tomcat được trả về pool ngay, phần việc còn lại chạy ở thread khác, và response được hoàn tất sau.

**Khi phỏng vấn, trả lời gọn như sau:** *"Spring MVC dùng mô hình Front Controller: request đi qua filter chain của Tomcat rồi vào DispatcherServlet. DispatcherServlet hỏi HandlerMapping để tìm handler và các interceptor, dùng HandlerAdapter để gọi nó; trước đó chạy preHandle. Khi gọi, argument resolver tạo tham số, với `@RequestBody` thì HttpMessageConverter Jackson đọc JSON, `@Valid` validate tại đây; giá trị trả về được message converter ghi ra body ngay. Sau đó là postHandle, exception thì đi qua chuỗi HandlerExceptionResolver tới `@ExceptionHandler`, cuối cùng là afterCompletion. Hai hệ quả hay bị hỏi: với REST body đã ghi trước postHandle, và exception trong filter không tới `@ControllerAdvice`."*

---

## Phần 2: Filter vs HandlerInterceptor vs AOP

### 2.1. Bài toán: ba cách "chen code" vào luồng request

Giả sử bạn cần: (1) đọc header `X-Tenant-Id` cho mọi request, (2) chặn các endpoint có annotation `@AdminOnly` nếu user không phải admin, (3) ghi audit mỗi khi method `placeOrder` của service được gọi. Spring có ba cơ chế để chen code, và chọn sai sẽ khiến code phức tạp hoặc không chạy. Câu hỏi "Filter, Interceptor, AOP khác nhau thế nào" gần như chắc chắn xuất hiện.

### 2.2. Ba cơ chế, ba vị trí

Nhìn lại sơ đồ Phần 1, ba cơ chế nằm ở ba tầng khác nhau:

```
Request ──► [Filter] ──► DispatcherServlet ──► [Interceptor.preHandle] ──► Controller ──► [AOP proxy] ──► Service
            (Servlet)     (Spring MVC)          (biết handler nào)                        (bất kỳ bean nào)
```

- **Servlet `Filter`** thuộc chuẩn Servlet (Jakarta), chạy **trước** `DispatcherServlet`. Nó làm việc với `ServletRequest`/`ServletResponse` thô và có thể **bọc hoặc thay thế** chúng (ví dụ bọc request để đọc body nhiều lần). Nó **không biết** request sẽ được controller nào xử lý. Nó áp dụng cho mọi request, kể cả static resource và request lỗi. Chặn request bằng cách không gọi `chain.doFilter()`.
- **`HandlerInterceptor`** thuộc Spring MVC, chạy **bên trong** `DispatcherServlet`, quanh handler. Nó **biết handler** sẽ được gọi (qua `HandlerMethod`: class nào, method nào, có annotation gì). Chỉ áp dụng cho request đi qua DispatcherServlet và tìm được handler. Chặn bằng cách cho `preHandle` trả `false`.
- **Spring AOP** thuộc Spring core, bọc quanh method của **bất kỳ bean nào** (service, repository...), không liên quan gì tới HTTP. Nó thấy tham số và giá trị trả về của method. Chặn bằng cách không gọi `proceed()`. (Xem file `04-spring-core/02-aop-proxy-transaction.md`.)

Vậy với ba nhu cầu ở trên: đọc header tenant cho mọi request dùng **Filter**; kiểm tra annotation `@AdminOnly` trên method controller dùng **Interceptor** (vì cần biết handler); audit `placeOrder` của service dùng **AOP**.

> 💡 **Hình dung đời thường**: Filter là bảo vệ ở cổng tòa nhà: kiểm tra mọi người ra vào, nhưng không biết bạn lên phòng nào. Interceptor là lễ tân của từng phòng ban: biết bạn đến gặp ai và có thể từ chối nếu bạn không đủ quyền gặp người đó. AOP là thư ký riêng của từng người: ghi chép mọi việc người đó làm, dù yêu cầu đến từ khách ngoài hay đồng nghiệp trong công ty.

| Tiêu chí | Servlet `Filter` | `HandlerInterceptor` | Spring AOP |
|---|---|---|---|
| Thuộc về | Chuẩn Servlet (Jakarta) | Spring MVC | Spring core |
| Vị trí | Trước/sau DispatcherServlet | Trong DispatcherServlet, quanh handler | Quanh method của bất kỳ bean nào |
| Biết handler nào xử lý? | Không | Có (`HandlerMethod`: class, method, annotation) | Có (join point) |
| Truy cập được | Request/response thô, có thể bọc/thay thế chúng | Request/response, handler, `ModelAndView` | Tham số và giá trị trả về của method |
| Cách chặn | Không gọi `chain.doFilter()` | `preHandle` trả `false` | Không gọi `proceed()` |
| Áp dụng cho static resource, request lỗi | Có | Không, chỉ request có handler | Không liên quan HTTP |
| Dùng cho | Security, CORS, encoding, log request/response thô, gzip, correlation id, rate limit | Phân quyền theo annotation, locale, đo thời gian handler, kiểm tra tenant | Transaction, cache, audit nghiệp vụ, retry, metric method |

### 2.3. Code ví dụ

```java
// Filter: đọc header, gán vào context
@Component
public class TenantFilter extends OncePerRequestFilter { // đảm bảo chạy 1 lần mỗi request (kể cả forward/error dispatch)
    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String tenant = req.getHeader("X-Tenant-Id");
        if (tenant == null) {
            res.sendError(HttpServletResponse.SC_BAD_REQUEST, "Missing X-Tenant-Id");
            return; // không gọi chain -> request dừng tại đây
        }
        TenantContext.set(tenant);          // ThreadLocal
        try { chain.doFilter(req, res); }   // cho request đi tiếp
        finally { TenantContext.clear(); }  // BẮT BUỘC dọn vì thread Tomcat được tái sử dụng
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return req.getRequestURI().startsWith("/actuator"); // bỏ qua actuator
    }
}

// Interceptor: kiểm tra annotation trên handler method
@Component
public class AdminOnlyInterceptor implements HandlerInterceptor {
    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws Exception {
        if (handler instanceof HandlerMethod hm && hm.hasMethodAnnotation(AdminOnly.class)) {
            if (!"admin".equals(req.getHeader("X-Role"))) {
                res.setStatus(HttpServletResponse.SC_FORBIDDEN);
                return false;               // controller không được gọi
            }
        }
        return true;
    }
}

@Configuration
@RequiredArgsConstructor
public class WebConfig implements WebMvcConfigurer {
    private final AdminOnlyInterceptor adminOnly;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(adminOnly).addPathPatterns("/api/**"); // interceptor phải được đăng ký tường minh
    }
}
```

Kết quả: request thiếu header `X-Tenant-Id` nhận ngay 400 từ filter, không bao giờ tới DispatcherServlet. Request có tenant tới một method có `@AdminOnly` mà header `X-Role` không phải `admin` thì nhận 403 từ interceptor, controller không chạy. `OncePerRequestFilter` được dùng vì một request có thể đi qua filter chain nhiều lần (khi forward nội bộ hoặc khi Tomcat dispatch tới trang lỗi), và ta muốn logic chỉ chạy một lần.

### 2.4. Các lưu ý quan trọng

- Một Filter có `@Component` được Boot **tự đăng ký cho mọi URL**. Muốn kiểm soát URL hoặc thứ tự, dùng `FilterRegistrationBean`; thứ tự cũng có thể đặt bằng `@Order`.
- **Spring Security chính là một filter**: `DelegatingFilterProxy` chuyển tới `FilterChainProxy`, rồi tới các `SecurityFilterChain`. Order mặc định là `-100`, tức chạy khá sớm.
- **Không sửa được response header trong `postHandle` với `@ResponseBody`**, vì body đã được ghi và response có thể đã commit (Phần 1.3, bước 5). Muốn sửa response trước khi ghi, dùng `ResponseBodyAdvice` hoặc Filter.
- Đọc body request trong Filter sẽ **tiêu thụ stream**, controller không đọc được nữa. Dùng `ContentCachingRequestWrapper` để bọc request. Lưu ý: wrapper này chỉ điền cache **khi** downstream (controller) đọc body, nên bạn chỉ đọc được nội dung cache **sau** `chain.doFilter()`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Filter thuộc chuẩn Servlet, chạy trước DispatcherServlet, làm việc với request và response thô và không biết handler nào, nên dùng cho security, CORS, encoding, correlation id, log request. Interceptor thuộc Spring MVC, chạy quanh handler và biết method, annotation của handler, hợp cho phân quyền theo annotation, locale, đo thời gian. AOP bọc method của bất kỳ bean nào, không liên quan HTTP, dùng cho transaction, cache, audit nghiệp vụ. Một lưu ý là postHandle không sửa được header với REST vì body đã ghi, phải dùng ResponseBodyAdvice hoặc filter."*

---

## Phần 3: Controller, mapping và binding tham số

### 3.1. Một controller REST hoàn chỉnh

```java
@RestController                       // = @Controller + @ResponseBody trên mọi method
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class OrderController {
    private final OrderService service;

    @GetMapping("/{id}")
    public OrderDto get(@PathVariable Long id) {           // tên biến khớp {id} (cần compile với -parameters)
        return service.find(id);
    }

    @GetMapping
    public Page<OrderDto> search(
            @RequestParam(required = false) OrderStatus status,         // ?status=PAID (enum tự convert)
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(name = "sort", defaultValue = "createdAt,desc") String sort) {
        return service.search(status, PageRequest.of(page, Math.min(size, 100))); // chặn size tối đa
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<OrderDto> create(
            @Valid @RequestBody CreateOrderRequest req,               // JSON body → record, có validate
            @RequestHeader(name = "Idempotency-Key", required = false) String idemKey,
            UriComponentsBuilder uriBuilder) {
        OrderDto created = service.create(req, idemKey);
        URI location = uriBuilder.path("/api/v1/orders/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);       // 201 + Location
    }

    @PutMapping("/{id}")
    public OrderDto replace(@PathVariable Long id, @Valid @RequestBody UpdateOrderRequest req) {
        return service.replace(id, req);
    }

    @PatchMapping("/{id}/status")
    public OrderDto changeStatus(@PathVariable Long id, @RequestBody ChangeStatusRequest req) { ... }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)                            // 204
    public void delete(@PathVariable Long id) {
        service.delete(id);
    }
}

public record CreateOrderRequest(
        @NotNull Long customerId,
        @NotEmpty @Size(max = 50) List<@Valid OrderLine> lines,       // cascading validation
        @Size(max = 500) String note) {}

public record OrderLine(@NotBlank String sku, @Positive int quantity) {}
```

Vài điểm cần giải thích:
- **`@RestController`** là `@Controller` cộng `@ResponseBody` cho mọi method: giá trị trả về được ghi thẳng vào body (thành JSON) thay vì được hiểu là tên view. `@Controller` thuần thì mặc định trả về tên view để render HTML.
- **`@PathVariable Long id`** khớp với `{id}` theo tên tham số. Để Spring biết tên tham số lúc chạy, code phải được compile với cờ `-parameters` (Spring Boot cấu hình sẵn cho Maven/Gradle). Từ Spring 6.1, nếu thiếu cờ này mà bạn không ghi tên tường minh (`@PathVariable("id")`), Spring báo lỗi.
- **`UriComponentsBuilder`** được Spring tự inject, dùng để dựng URL tuyệt đối cho header `Location`.
- **`List<@Valid OrderLine> lines`**: `@Valid` đặt trên phần tử để validate **từng** `OrderLine` bên trong (cascading validation). Không có nó, `@NotBlank` của `sku` sẽ không được kiểm tra.

Gọi `POST /api/v1/orders` với body hợp lệ sẽ nhận `201 Created`, header `Location: http://host/api/v1/orders/123`, và body là JSON của `OrderDto`. Gửi body có `lines: []` sẽ nhận 400 vì `@NotEmpty`.

### 3.2. Các annotation binding tham số

- **`@PathVariable`** lấy từ một đoạn trong URI template (`/orders/{id}`). Mặc định là bắt buộc. Dùng cho **định danh resource**.
- **`@RequestParam`** lấy từ query string (`?status=PAID`) hoặc field của form. Hỗ trợ `required` và `defaultValue`. Khai báo `Map<String, String>` để lấy tất cả tham số. Cũng dùng để nhận `MultipartFile`. Dùng cho **lọc, sắp xếp, phân trang**.
- **`@RequestBody`** đọc body qua `HttpMessageConverter`. Mỗi request chỉ đọc được body **một lần**, nên một method chỉ có một `@RequestBody`.
- **`@RequestHeader`** lấy một header; khai báo kiểu `HttpHeaders` để lấy tất cả.
- **`@CookieValue`** lấy giá trị cookie.
- **`@ModelAttribute`** bind nhiều query param/form field vào một object (qua data binder). Rất hữu ích cho bộ lọc tìm kiếm có nhiều tham số. Đây cũng là **mặc định** cho tham số kiểu phức tạp không có annotation.
- **`@RequestPart`** lấy một phần của request multipart; dùng khi gửi cả file và JSON trong một request.
- **`@MatrixVariable`** lấy biến dạng `/cars;color=red`. Hiếm dùng.

| Annotation | Nguồn dữ liệu | Ghi chú |
|---|---|---|
| `@PathVariable` | Đoạn URI template `/orders/{id}` | Bắt buộc mặc định |
| `@RequestParam` | Query string / form field | `required`, `defaultValue`; `Map<String,String>` lấy tất cả; nhận `MultipartFile` |
| `@RequestBody` | Body, qua `HttpMessageConverter` | Mỗi request chỉ đọc body một lần |
| `@RequestHeader` | Header | `HttpHeaders` để lấy tất cả |
| `@CookieValue` | Cookie | |
| `@ModelAttribute` | Bind query/form vào object | Hợp cho bộ lọc nhiều tham số; mặc định cho tham số kiểu phức tạp không annotation |
| `@RequestPart` | Một phần của multipart | Kết hợp file và JSON |
| `@MatrixVariable` | `/cars;color=red` | Hiếm dùng |

Một số tham số "đặc biệt" được Spring tự inject mà không cần annotation: `HttpServletRequest`, `Principal`, `@AuthenticationPrincipal` (user hiện tại của Spring Security), `Locale`, `Pageable` (nhờ Spring Data web support, tự đọc `?page=&size=&sort=`), `UriComponentsBuilder`.

### 3.3. Biến thể mapping và điều kiện

Các annotation `@GetMapping`, `@PostMapping`, `@PutMapping`, `@PatchMapping`, `@DeleteMapping` là dạng viết tắt của `@RequestMapping(method = ...)`. Có thể thêm điều kiện để chọn handler: `params = "type=vip"` (chỉ khớp khi có query param này), `headers = "X-Api-Version=2"`, `consumes` (Content-Type request phải khớp), `produces` (định dạng response).

> ⚠️ **Thay đổi ở Spring 6 (Boot 3)**: **trailing slash matching bị tắt mặc định**. `/api/v1/orders/` (có dấu `/` cuối) **không còn khớp** với `/api/v1/orders`, sẽ trả 404. Đây là lỗi hay gặp khi nâng cấp từ Boot 2. Ngoài ra `PathPatternParser` là parser mặc định (thay `AntPathMatcher`), và trong nó `**` chỉ được dùng ở cuối pattern.

> 💡 **Liên hệ .NET**: `@PathVariable`, `@RequestParam`, `@RequestBody`, `@RequestHeader` tương ứng `[FromRoute]`, `[FromQuery]`, `[FromBody]`, `[FromHeader]`. `@RestController` tương ứng `[ApiController]` + `ControllerBase`.

**Khi phỏng vấn, trả lời gọn như sau:** *"`@RestController` là `@Controller` cộng `@ResponseBody`, giá trị trả về được ghi thành JSON. `@PathVariable` lấy từ URI template, dùng cho định danh resource; `@RequestParam` lấy từ query string, dùng cho lọc, sắp xếp, phân trang, có `required` và `defaultValue`; `@RequestBody` đọc body qua message converter, mỗi request một lần. Object lồng nhau muốn validate thì đặt `@Valid` trên field. Lưu ý khi lên Spring 6, trailing slash không còn khớp mặc định."*

---

## Phần 4: ResponseEntity và HTTP status

### 4.1. Vì sao cần `ResponseEntity`

Khi method chỉ trả về `OrderDto`, Spring luôn trả status 200. Nhưng REST đúng nghĩa cần nhiều hơn: tạo mới thì trả 201 kèm header `Location` chỉ tới resource mới; xóa thì 204 không có body; không tìm thấy thì 404; cần ETag để cache. **`ResponseEntity`** cho phép bạn kiểm soát toàn bộ response: status, header và body.

```java
return ResponseEntity.ok(dto);                                   // 200
return ResponseEntity.created(location).body(dto);               // 201 + header Location
return ResponseEntity.accepted().build();                        // 202 (sẽ xử lý bất đồng bộ)
return ResponseEntity.noContent().build();                       // 204
return ResponseEntity.notFound().build();                        // 404
return ResponseEntity.status(HttpStatus.CONFLICT).body(problem); // 409
return ResponseEntity.ok().eTag("\"v3\"").cacheControl(CacheControl.maxAge(Duration.ofMinutes(5))).body(dto);
return ResponseEntity.of(optionalDto);                           // Optional rỗng → 404, có giá trị → 200
```

Ngoài `ResponseEntity`, bạn có thể dùng `@ResponseStatus(HttpStatus.NO_CONTENT)` trên method khi status luôn cố định.

### 4.2. Chọn status code đúng

Chọn status đúng không chỉ là "đẹp": hệ thống monitoring đếm lỗi theo status, client retry theo status (503 thì nên retry, 400 thì không), cache và proxy hành xử theo status.

| Code | Khi nào dùng |
|---|---|
| 200 OK | GET thành công; PUT/PATCH có trả về resource |
| 201 Created | POST tạo resource mới; kèm header `Location` |
| 202 Accepted | Đã nhận yêu cầu, sẽ xử lý sau (job); trả link để theo dõi trạng thái |
| 204 No Content | DELETE, hoặc PUT không trả body |
| 400 Bad Request | Request sai cú pháp, JSON hỏng, validation lỗi (nhiều team dùng 422 cho lỗi nghiệp vụ) |
| 401 Unauthorized | Chưa xác thực, hoặc token không hợp lệ (ý nghĩa thực là "unauthenticated") |
| 403 Forbidden | Đã xác thực nhưng không đủ quyền |
| 404 Not Found | Không có resource (cũng dùng để giấu sự tồn tại của resource với người không có quyền) |
| 405 Method Not Allowed | Sai HTTP method |
| 409 Conflict | Xung đột trạng thái: trùng unique, optimistic lock, trạng thái không cho phép chuyển |
| 412 Precondition Failed | `If-Match` ETag không khớp |
| 415 Unsupported Media Type | `Content-Type` không hỗ trợ |
| 422 Unprocessable Content | Cú pháp đúng nhưng vi phạm quy tắc nghiệp vụ |
| 429 Too Many Requests | Bị rate limit; kèm header `Retry-After` |
| 500 Internal Server Error | Lỗi không lường trước; không được lộ stack trace |
| 502 / 503 / 504 | Gateway nhận lỗi từ upstream / service quá tải hoặc bảo trì / upstream timeout |

Hai cặp hay bị nhầm:
- **401 và 403**: 401 nghĩa là "tôi không biết bạn là ai" (chưa đăng nhập, token hết hạn); 403 nghĩa là "tôi biết bạn là ai, nhưng bạn không được làm việc này". Tên "Unauthorized" của 401 là do lịch sử đặt tên, ý nghĩa thật là chưa xác thực.
- **400 và 422**: 400 cho request hỏng về cú pháp hoặc định dạng; 422 cho request đúng cú pháp nhưng vi phạm nghiệp vụ (ví dụ đặt số lượng vượt tồn kho). Không có quy tắc tuyệt đối; quan trọng là thống nhất trong cả hệ thống.

> ⚠️ Đừng bao giờ trả `200 OK` với body `{"success": false, "error": "..."}`. Cách này phá vỡ ngữ nghĩa HTTP: monitoring đếm lỗi theo status sẽ thấy 100% thành công, cache và retry hoạt động sai.

**Khi phỏng vấn, trả lời gọn như sau:** *"`ResponseEntity` cho tôi kiểm soát status, header và body. Tôi trả 201 kèm Location khi tạo mới, 204 khi xóa, 202 cho xử lý bất đồng bộ. 401 là chưa xác thực, 403 là không đủ quyền; 409 cho xung đột trạng thái như optimistic lock; 412 khi If-Match không khớp; 429 kèm Retry-After khi rate limit. Không bao giờ trả 200 với body báo lỗi vì monitoring và client sẽ hiểu sai."*

---

## Phần 5: Bean Validation

### 5.0. Bài toán: kiểm tra dữ liệu đầu vào ở đâu, bằng cách nào?

Nếu tự viết `if (req.customerId() == null) throw ...; if (req.lines().isEmpty()) throw ...;` ở mọi controller, code sẽ dài, lặp lại và dễ sót. **Bean Validation** cho phép bạn khai báo ràng buộc ngay trên field bằng annotation (`@NotNull`, `@Size`, `@Email`...), rồi framework tự kiểm tra.

Spring dùng chuẩn **Jakarta Bean Validation**, với implementation là **Hibernate Validator** (thư viện riêng, không liên quan Hibernate ORM ngoài cái tên). Với Spring Boot, thêm `spring-boot-starter-validation`. Nếu thiếu starter này, các annotation vẫn compile được nhưng **không có gì được kiểm tra**.

### 5.1. `@Valid` và `@Validated`

Hai annotation này nhìn giống nhau nhưng đến từ hai nơi và có khả năng khác nhau:

- **`@Valid`** (package `jakarta.validation`) thuộc chuẩn Jakarta. Đặt trước tham số controller để kích hoạt validation. Đặt trên field hoặc phần tử collection để **cascading** (validate cả object lồng bên trong). Nhưng nó **không hỗ trợ validation group**.
- **`@Validated`** (package `org.springframework.validation.annotation`) là của Spring. Nó **hỗ trợ validation group** (`@Validated(OnCreate.class)`). Đặc biệt, khi đặt **trên một class** (ví dụ một `@Service`), nó bật **method validation** qua AOP (nhờ `MethodValidationPostProcessor`): các constraint trên tham số và giá trị trả về của method trong class đó sẽ được kiểm tra mỗi khi method được gọi qua proxy. Nó không dùng cho cascading.

| | `@Valid` (`jakarta.validation`) | `@Validated` (`org.springframework.validation.annotation`) |
|---|---|---|
| Thuộc chuẩn | Jakarta Bean Validation | Spring |
| Validation group | Không | **Có** (`@Validated(OnCreate.class)`) |
| Cascading (validate object lồng nhau) | **Có**, đặt trên field hoặc phần tử | Không dùng cho cascading |
| Đặt trên class (bean) | Không | Bật **method validation** qua AOP cho tham số và giá trị trả về của method |
| Đặt trên tham số controller | Có | Có, kèm hỗ trợ group |

### 5.2. Exception tương ứng với từng tình huống

Validation lỗi ở chỗ khác nhau sẽ ném exception khác nhau, và bạn phải xử lý đủ trong `@RestControllerAdvice`. Nếu sót, client có thể nhận 500 thay vì 400.

- **`@Valid @RequestBody`** lỗi: ném `MethodArgumentNotValidException`, mặc định Spring trả 400.
- **`@Valid @ModelAttribute`** lỗi: ném `BindException`. (Từ Spring 5.3, `MethodArgumentNotValidException` kế thừa `BindException`.)
- **Constraint đặt trực tiếp trên `@RequestParam`/`@PathVariable`** (ví dụ `@RequestParam @Max(100) int size`): từ Spring 6.1, controller có **built-in method validation**, và lỗi là `HandlerMethodValidationException`.
- **Class có `@Validated`** (method validation qua AOP, thường ở service): ném `ConstraintViolationException`. **Mặc định không ai xử lý nó, nên client nhận 500** nếu bạn không viết handler.
- **JSON không parse được**: `HttpMessageNotReadableException` (400).
- **Sai kiểu tham số** (gọi `/orders/abc` với `Long id`): `MethodArgumentTypeMismatchException` (400).

| Tình huống | Exception |
|---|---|
| `@Valid @RequestBody` lỗi | `MethodArgumentNotValidException` (400) |
| `@Valid @ModelAttribute` lỗi | `BindException` (`MethodArgumentNotValidException` kế thừa `BindException` từ 5.3) |
| Constraint trực tiếp trên `@RequestParam`/`@PathVariable` (Spring 6.1+) | `HandlerMethodValidationException` |
| Class có `@Validated` (AOP method validation), ví dụ service | `ConstraintViolationException` (thành 500 nếu không xử lý) |
| JSON không parse được | `HttpMessageNotReadableException` (400) |
| Sai kiểu tham số | `MethodArgumentTypeMismatchException` (400) |

### 5.3. Validation group

**Bài toán**: cùng một DTO `ProductRequest` dùng cho cả tạo mới và cập nhật. Khi tạo, `id` phải để trống (server sinh); khi cập nhật, `id` bắt buộc có. Validation group cho phép áp dụng các bộ ràng buộc khác nhau tùy ngữ cảnh.

```java
public interface OnCreate {}
public interface OnUpdate {}

public record ProductRequest(
        @Null(groups = OnCreate.class) @NotNull(groups = OnUpdate.class) Long id,
        @NotBlank(groups = {OnCreate.class, OnUpdate.class}) String name) {}

@PostMapping
public ProductDto create(@Validated(OnCreate.class) @RequestBody ProductRequest req) { ... }

@PutMapping("/{id}")
public ProductDto update(@Validated(OnUpdate.class) @RequestBody ProductRequest req) { ... }
```

Gửi `POST` có `id: 5` sẽ bị từ chối vì `@Null` trong group `OnCreate`; gửi `PUT` thiếu `id` sẽ bị từ chối vì `@NotNull` trong group `OnUpdate`.

> ⚠️ Bẫy: khi bạn chỉ định một group, các constraint **không khai báo group** (thuộc group `Default`) sẽ **không được kiểm tra**, trừ khi interface group của bạn kế thừa `jakarta.validation.groups.Default`. Đó là lý do ví dụ trên phải ghi group cho cả `@NotBlank`. Vì phức tạp như vậy, nhiều team tránh group và dùng **hai DTO riêng** cho create và update, đơn giản và rõ ràng hơn.

### 5.4. Custom constraint

Khi các annotation có sẵn không đủ, bạn viết constraint riêng. Ví dụ kiểm tra số điện thoại Việt Nam:

```java
@Documented
@Constraint(validatedBy = VietnamPhoneValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface VietnamPhone {
    String message() default "Số điện thoại không hợp lệ";
    Class<?>[] groups() default {};                    // ba thuộc tính message/groups/payload là bắt buộc theo chuẩn
    Class<? extends Payload>[] payload() default {};
}

public class VietnamPhoneValidator implements ConstraintValidator<VietnamPhone, String> {
    private static final Pattern P = Pattern.compile("^(0|\\+84)(3|5|7|8|9)\\d{8}$");

    @Override
    public boolean isValid(String value, ConstraintValidatorContext ctx) {
        return value == null || P.matcher(value).matches(); // null coi là hợp lệ, để @NotNull lo
    }
}
```

Dùng: `public record CustomerRequest(@NotNull @VietnamPhone String phone) {}`. Gửi `"0912345678"` hợp lệ; gửi `"12345"` nhận lỗi "Số điện thoại không hợp lệ". Quy ước "null là hợp lệ" giúp mỗi constraint làm đúng một việc: bắt buộc hay không là việc của `@NotNull`.

Một số điểm nâng cao:
- `ConstraintValidator` được Spring tạo (qua `SpringConstraintValidatorFactory`), nên bạn có thể **inject bean** vào nó, ví dụ inject repository để kiểm tra email đã tồn tại chưa. Nhưng cẩn thận: kiểu kiểm tra này **không thay được unique constraint ở DB**, vì hai request song song có thể cùng vượt qua kiểm tra rồi cùng insert (race condition).
- **Constraint cấp class** (kiểm tra liên quan nhiều field, ví dụ `startDate < endDate`): tạo annotation có `@Target(TYPE)` và validator nhận cả object.
- **Thông điệp đa ngôn ngữ**: dùng `message = "{order.lines.notEmpty}"` kết hợp file `ValidationMessages.properties`, hoặc dùng `MessageSource` của Spring (`LocalValidatorFactoryBean.setValidationMessageSource`).

> 💡 **Liên hệ .NET**: Bean Validation tương ứng DataAnnotations (`[Required]`, `[StringLength]`) hoặc FluentValidation. Khác biệt lớn: `[ApiController]` của ASP.NET Core **tự động** trả 400 khi model không hợp lệ, còn Spring **bắt buộc** bạn ghi `@Valid`/`@Validated`; quên là không có gì được kiểm tra.

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi thêm starter validation, khai báo constraint trên DTO và đặt `@Valid` trước `@RequestBody`; object lồng nhau cần `@Valid` trên field để cascading. `@Validated` là của Spring, hỗ trợ group, và khi đặt trên class service thì bật method validation qua AOP. Mỗi tình huống ném exception khác nhau: request body là MethodArgumentNotValidException, tham số controller từ 6.1 là HandlerMethodValidationException, service là ConstraintViolationException, cái cuối nếu không xử lý sẽ thành 500. Custom constraint thì viết annotation cộng ConstraintValidator, và không dùng nó thay cho unique constraint của DB."*

---

## Phần 6: Xử lý exception toàn cục và ProblemDetail

### 6.1. Bài toán: lỗi trả về lộn xộn

Không xử lý tập trung, mỗi controller bắt lỗi một kiểu: chỗ thì trả `{"error": "..."}`, chỗ trả `{"message": "..."}`, chỗ để lọt stack trace. Client phải viết code xử lý riêng cho từng endpoint. Mục tiêu là: **mọi lỗi của mọi endpoint có cùng một định dạng**, và code nghiệp vụ chỉ cần ném exception có ý nghĩa.

### 6.2. `@RestControllerAdvice` + `@ExceptionHandler`

**`@RestControllerAdvice`** (= `@ControllerAdvice` + `@ResponseBody`) đánh dấu một class chứa các handler dùng chung cho mọi controller. Mỗi method có **`@ExceptionHandler(XxxException.class)`** xử lý một loại exception. Kế thừa **`ResponseEntityExceptionHandler`** để có sẵn xử lý cho các exception chuẩn của Spring MVC.

```java
@RestControllerAdvice // = @ControllerAdvice + @ResponseBody
@Slf4j
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
    // ResponseEntityExceptionHandler đã xử lý sẵn các exception chuẩn của Spring MVC
    // (MethodArgumentNotValidException, HttpMessageNotReadableException, ...) và trả về ProblemDetail

    @ExceptionHandler(OrderNotFoundException.class)
    public ProblemDetail handleNotFound(OrderNotFoundException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        pd.setTitle("Order not found");
        pd.setType(URI.create("https://api.example.com/problems/order-not-found"));
        pd.setProperty("orderId", ex.getOrderId()); // field mở rộng
        return pd;
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ProblemDetail handleConflict(ObjectOptimisticLockingFailureException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
            "Resource was modified by another request. Please reload and retry.");
    }

    @ExceptionHandler(ConstraintViolationException.class) // từ @Validated ở service
    public ProblemDetail handleConstraint(ConstraintViolationException ex) {
        ProblemDetail pd = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        pd.setProperty("errors", ex.getConstraintViolations().stream()
            .map(v -> Map.of("field", v.getPropertyPath().toString(), "message", v.getMessage()))
            .toList());
        return pd;
    }

    @Override // tùy biến lỗi validation @RequestBody
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers,
            HttpStatusCode status, WebRequest request) {
        ProblemDetail pd = ex.getBody(); // exception đã mang sẵn một ProblemDetail
        pd.setTitle("Validation failed");
        pd.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
            .map(fe -> Map.of("field", fe.getField(), "message", String.valueOf(fe.getDefaultMessage())))
            .toList());
        return ResponseEntity.status(status).body(pd);
    }

    @ExceptionHandler(Exception.class) // fallback cho mọi lỗi còn lại
    public ProblemDetail handleUnknown(Exception ex) {
        log.error("Unhandled error", ex);   // log đầy đủ ở phía server
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR,
            "Unexpected error");            // không lộ chi tiết cho client
    }
}
```

Response mẫu khi gọi `GET /api/v1/orders/42` mà đơn không tồn tại (`Content-Type: application/problem+json`):

```json
{
  "type": "https://api.example.com/problems/order-not-found",
  "title": "Order not found",
  "status": 404,
  "detail": "Order 42 does not exist",
  "instance": "/api/v1/orders/42",
  "orderId": 42
}
```

Trường `instance` được Spring tự điền bằng đường dẫn request. Trường `orderId` là field mở rộng ta tự thêm.

### 6.3. ProblemDetail (Spring 6)

**ProblemDetail** là định dạng lỗi chuẩn theo **RFC 7807** "Problem Details for HTTP APIs" (đã được thay bằng **RFC 9457** năm 2023, tương thích ngược). Nó định nghĩa các field chuẩn:
- `type`: URI định danh loại lỗi (có thể trỏ tới trang tài liệu).
- `title`: mô tả ngắn, cố định cho một loại lỗi.
- `status`: mã HTTP status.
- `detail`: mô tả cụ thể cho lần lỗi này.
- `instance`: URI của request gây lỗi.
- Cộng với field mở rộng tùy ý (`errors`, `orderId`...).

Lợi ích: client (và các service khác) xử lý lỗi thống nhất, không phải mỗi team tự nghĩ ra một format.

Spring 6 hỗ trợ sẵn:
- Class `ProblemDetail`, interface `ErrorResponse`, và `ErrorResponseException` (exception mang sẵn một ProblemDetail). Mọi exception chuẩn của Spring MVC đều implement `ErrorResponse`.
- Với Boot, đặt `spring.mvc.problemdetails.enabled=true` để Boot tự đăng ký một `ResponseEntityExceptionHandler` trả ProblemDetail cho các exception chuẩn (mặc định là `false`). Nếu bạn đã tự kế thừa `ResponseEntityExceptionHandler` như ví dụ trên thì không cần.
- Exception nghiệp vụ có thể kế thừa `ErrorResponseException` để tự mang status và ProblemDetail, không cần viết handler riêng:

```java
public class OrderNotFoundException extends ErrorResponseException {
    public OrderNotFoundException(long id) {
        super(HttpStatus.NOT_FOUND, ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND,
              "Order " + id + " does not exist"), null);
    }
}
```

> 💡 **Liên hệ .NET**: ASP.NET Core có `ProblemDetails` và `AddProblemDetails()` theo cùng chuẩn RFC. `@ControllerAdvice` + `@ExceptionHandler` tương ứng exception filter, `UseExceptionHandler`, hoặc `IExceptionHandler` (.NET 8).

### 6.4. Các cách khác, thứ tự ưu tiên và giới hạn

- `@ResponseStatus(HttpStatus.NOT_FOUND)` đặt trên class exception: đơn giản, nhưng không tùy biến được body.
- `throw new ResponseStatusException(HttpStatus.NOT_FOUND, "...")`: nhanh, phù hợp cho prototype.
- `@ExceptionHandler` đặt **trong chính controller** được ưu tiên hơn handler trong `@ControllerAdvice`.
- Có nhiều `@ControllerAdvice` thì thứ tự theo `@Order`. Có thể thu hẹp phạm vi: `@RestControllerAdvice(basePackages = "...")`, `assignableTypes`, `annotations`.
- Khi nhiều handler cùng khớp, Spring chọn handler cho exception **gần nhất trong cây kế thừa** (dùng `ExceptionDepthComparator`). Ví dụ có handler cho `RuntimeException` và cho `OrderNotFoundException`, thì `OrderNotFoundException` dùng handler riêng của nó.

> ⚠️ **Exception xảy ra trong Filter** (ví dụ Spring Security từ chối token) **không tới được `@ControllerAdvice`**, vì lúc đó request chưa vào DispatcherServlet (xem Phần 1). Spring Security xử lý bằng `AuthenticationEntryPoint` (401) và `AccessDeniedHandler` (403). Các lỗi khác trong filter đi tới `ErrorController` của Boot (`BasicErrorController` tại `/error`).

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi dùng một `@RestControllerAdvice` kế thừa ResponseEntityExceptionHandler để có sẵn xử lý cho exception chuẩn của MVC, thêm `@ExceptionHandler` cho exception nghiệp vụ, và một fallback cho Exception chỉ log chi tiết ở server, không lộ cho client. Mọi lỗi trả về ProblemDetail theo RFC 9457, content type `application/problem+json`, Spring 6 hỗ trợ sẵn qua ProblemDetail và ErrorResponseException. Cần nhớ exception trong filter, ví dụ Security, không tới ControllerAdvice, phải cấu hình AuthenticationEntryPoint và AccessDeniedHandler để thống nhất format."*

---

## Phần 7: REST design best practices

### 7.1. Đặt tên resource

REST xoay quanh **resource** (tài nguyên), được định danh bằng URI, và thao tác qua HTTP method. Quy tắc đặt tên:
- Dùng **danh từ số nhiều**, không dùng động từ: `GET /orders/42`, không phải `GET /getOrder?id=42`. Động từ đã nằm ở HTTP method.
- Quan hệ cha con: `GET /customers/7/orders`. Không lồng quá 2 cấp, URI sẽ khó đọc và khó bảo trì.
- Hành động không thuộc CRUD (hủy đơn, duyệt...): mô hình hóa thành sub-resource hoặc resource trạng thái, ví dụ `POST /orders/42/cancellation`, hoặc kiểu Google API `POST /orders/42:cancel`. Quan trọng nhất là **nhất quán** trong toàn hệ thống.
- kebab-case cho path (`/order-items`), camelCase cho field JSON (mặc định của Jackson).

### 7.2. HTTP method, safe và idempotent

Hai tính chất quan trọng:
- **Safe** (an toàn): method không thay đổi trạng thái server. GET, HEAD, OPTIONS là safe.
- **Idempotent**: gọi một lần hay nhiều lần liên tiếp với cùng request thì **trạng thái server cuối cùng như nhau**. Tính chất này quyết định client (hoặc gateway) có được phép tự động retry khi timeout hay không.

| Method | Safe | Idempotent | Ghi chú |
|---|---|---|---|
| GET | Có | Có | Không thay đổi trạng thái, cache được |
| HEAD, OPTIONS | Có | Có | |
| PUT | Không | **Có** | Thay thế toàn bộ resource; gửi nhiều lần cùng kết quả |
| DELETE | Không | **Có** | Lần 2 có thể trả 404, nhưng trạng thái server như nhau |
| POST | Không | **Không** | Tạo mới; retry có thể tạo bản ghi trùng |
| PATCH | Không | Không đảm bảo | Phụ thuộc định dạng (JSON Merge Patch RFC 7396, JSON Patch RFC 6902) |

Ví dụ làm rõ: `PUT /orders/42` với body `{status: "PAID", ...}` gửi 3 lần thì đơn 42 vẫn ở trạng thái như sau lần đầu, nên idempotent. `POST /orders` gửi 3 lần thì tạo 3 đơn, không idempotent. PATCH kiểu "tăng số lượng thêm 1" (`{"op": "increment"}`) gửi 3 lần thì tăng 3, nên PATCH không đảm bảo idempotent.

### 7.3. Idempotency-Key cho POST

**Bài toán**: người dùng bấm "Thanh toán", request tới server và server trừ tiền thành công, nhưng response bị mất do mạng chập chờn. App mobile timeout và tự retry. Không có cơ chế gì thì khách bị trừ tiền hai lần.

**Giải pháp**: client sinh một UUID cho mỗi **thao tác** (không phải mỗi lần gửi) và gửi trong header `Idempotency-Key`. Lần retry dùng lại đúng key đó. Server xử lý như sau:

1. Tra key trong một store (bảng DB có unique constraint trên key, hoặc Redis `SET NX` có TTL).
2. Nếu chưa có: ghi trạng thái "đang xử lý", thực hiện nghiệp vụ, lưu response kèm key.
3. Nếu đã có và đã hoàn tất: **trả lại đúng response đã lưu**, không xử lý lại. Nếu đang xử lý dở: trả `409`. Nếu cùng key mà body khác lần đầu: trả `422` (client dùng sai key).

```java
@Transactional
public OrderDto create(CreateOrderRequest req, String idemKey) {
    if (idemKey != null) {
        Optional<IdempotencyRecord> existing = idemRepo.findById(idemKey);
        if (existing.isPresent()) return existing.get().responseAs(OrderDto.class); // retry: trả response cũ
    }
    OrderDto result = doCreate(req);
    if (idemKey != null) {
        idemRepo.save(IdempotencyRecord.of(idemKey, result)); // PK unique: request song song sẽ lỗi trùng → rollback
    }
    return result;
}
```

Điểm tinh tế: hai request cùng key đến **cùng lúc** đều có thể không thấy key ở bước `findById`. Nhưng vì key là primary key, request thứ hai sẽ lỗi trùng khóa ở lúc commit và toàn bộ transaction của nó rollback, nên đơn hàng thứ hai không được tạo. Unique constraint của DB là tuyến phòng thủ cuối cùng.

### 7.4. Versioning

Khi API cần thay đổi không tương thích ngược (đổi tên field, bỏ field, đổi ý nghĩa), bạn cần version để client cũ không bị vỡ. Có bốn cách:

- **URI path** (`/api/v1/orders`): rõ ràng, dễ route ở gateway, dễ cache, dễ test bằng trình duyệt. Phổ biến nhất. Bị chê là "không thuần REST" vì URI lẽ ra chỉ định danh resource.
- **Query param** (`/orders?version=2`): đơn giản nhưng dễ quên, cache phức tạp.
- **Header tùy chỉnh** (`X-API-Version: 2`): URI sạch, nhưng khó test bằng trình duyệt.
- **Media type** (`Accept: application/vnd.acme.v2+json`): đúng tinh thần HTTP nhất, nhưng phức tạp với client.

| Cách | Ví dụ | Ưu | Nhược |
|---|---|---|---|
| URI path | `/api/v1/orders` | Rõ ràng, dễ route/cache, phổ biến nhất | "Không thuần REST" |
| Query param | `/orders?version=2` | Đơn giản | Dễ quên, cache phức tạp |
| Header tùy chỉnh | `X-API-Version: 2` | URI sạch | Khó test bằng trình duyệt |
| Media type | `Accept: application/vnd.acme.v2+json` | Chuẩn HTTP nhất | Phức tạp với client |

Spring Framework 7 (Boot 4) thêm hỗ trợ API versioning có sẵn (`@GetMapping(version = "1.1")` kết hợp `ApiVersionConfigurer`). Với Spring 6 bạn phải tự làm qua path, hoặc qua điều kiện `headers`/`produces` trong mapping.

Nguyên tắc: thay đổi **tương thích ngược** (thêm field optional) thì không cần version mới; client phải bỏ qua field lạ (nguyên tắc "tolerant reader"). Khi deprecate một version, công bố lịch trình và dùng header `Deprecation`/`Sunset`.

### 7.5. Pagination

**Offset/page-based** (`?page=2&size=20`, SQL `LIMIT 20 OFFSET 40`): đơn giản, nhảy tới trang bất kỳ được. Nhưng có hai vấn đề:
- `OFFSET` lớn rất chậm: muốn lấy trang 10.000, DB vẫn phải quét qua 200.000 dòng rồi bỏ đi.
- Kết quả bị lệch khi dữ liệu thay đổi giữa hai lần gọi: có bản ghi mới chèn vào đầu thì trang 2 sẽ lặp lại một phần tử đã thấy ở trang 1.

**Cursor/keyset-based** (`?after=2024-05-01T10:00:00Z_1234&size=20`): client gửi "vị trí cuối cùng đã thấy", server truy vấn `WHERE (created_at, id) < (:ts, :id) ORDER BY created_at DESC, id DESC LIMIT 20`. Với index phù hợp, DB nhảy thẳng tới vị trí đó, nên nhanh bất kể sâu tới đâu, và kết quả ổn định. Nhược điểm: không nhảy tới trang tùy ý được. Rất hợp cho infinite scroll, feed. Spring Data 3.1+ có `ScrollPosition`/`Window` hỗ trợ keyset.

Các điểm khác:
- Luôn giới hạn `size` tối đa (`spring.data.web.pageable.max-page-size`, mặc định 2000, nên giảm xuống), nếu không client có thể yêu cầu một triệu dòng.
- Trả kèm metadata: tổng số bản ghi và link next/prev. Lưu ý `COUNT(*)` rất đắt với bảng lớn; cân nhắc dùng `Slice` (chỉ biết còn trang sau hay không, không đếm tổng).
- Từ Spring Data 3.3, serialize trực tiếp `PageImpl` ra JSON sẽ log cảnh báo vì cấu trúc JSON của nó không được đảm bảo ổn định. Dùng `@EnableSpringDataWebSupport(pageSerializationMode = VIA_DTO)` hoặc tự định nghĩa DTO phân trang.

### 7.6. Các nguyên tắc khác

- **Không trả entity JPA trực tiếp**, dùng DTO (record). Trả entity gây lộ field nội bộ, `LazyInitializationException` hoặc N+1 khi serialize quan hệ lazy, vòng lặp vô hạn với quan hệ hai chiều, và trói API vào schema DB (đổi cột là vỡ API).
- **Filter/sort qua query param phải có whitelist** các field được phép. Cho sort theo cột tùy ý có thể gây lỗi hoặc lộ dữ liệu.
- **ETag**: ETag là một "dấu vân tay" phiên bản của resource. Kết hợp `If-None-Match` để cache (server trả `304 Not Modified` nếu không đổi), và `If-Match` để chống ghi đè (server trả `412` nếu resource đã bị người khác sửa). `ShallowEtagHeaderFilter` tự tính ETag từ body response, nhưng chỉ tiết kiệm băng thông, không tiết kiệm xử lý (server vẫn phải tạo toàn bộ response để băm).
- **Gzip**: `server.compression.enabled=true`.
- **Định dạng lỗi nhất quán** bằng ProblemDetail.

**Khi phỏng vấn, trả lời gọn như sau:** *"Resource đặt bằng danh từ số nhiều, hành động đặc biệt mô hình thành sub-resource. GET, PUT, DELETE idempotent; POST không, nên với thanh toán hay tạo đơn tôi dùng Idempotency-Key: lưu key với unique constraint, retry thì trả lại response cũ, cùng key khác body thì 422. Versioning tôi chọn URI path vì dễ route và cache, chỉ tăng version khi có breaking change. Phân trang offset đơn giản nhưng chậm khi sâu và lệch khi dữ liệu đổi; feed lớn thì dùng keyset. Luôn giới hạn page size, không trả entity mà dùng DTO, và dùng ETag với If-Match cho optimistic concurrency."*

---

## Phần 8: Jackson: cấu hình và cạm bẫy

**Jackson** là thư viện JSON mà Spring dùng mặc định để chuyển object Java thành JSON và ngược lại (qua `MappingJackson2HttpMessageConverter`).

### 8.1. Mặc định của Spring Boot khác Jackson gốc

Boot tự cấu hình một `ObjectMapper` (trong `JacksonAutoConfiguration`) với vài mặc định **khác** Jackson gốc. Biết những điểm này giúp bạn tránh bất ngờ:
- `DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES` **tắt**: field lạ trong JSON bị bỏ qua thay vì gây lỗi. Tốt cho tương thích ngược (client cũ gửi thêm field không làm vỡ server), nhưng **che giấu lỗi đánh máy tên field**: client gửi `"quantiy"` thay vì `"quantity"` thì field đó im lặng nhận giá trị mặc định.
- `SerializationFeature.WRITE_DATES_AS_TIMESTAMPS` **tắt**: `LocalDateTime` được ghi thành chuỗi ISO-8601 (`"2024-05-01T10:00:00"`) thay vì mảng số.
- `MapperFeature.DEFAULT_VIEW_INCLUSION` tắt (liên quan `@JsonView`).
- Tự đăng ký các module có trên classpath: `JavaTimeModule` (hỗ trợ `java.time`), `Jdk8Module` (`Optional`), `ParameterNamesModule`, Kotlin module...

### 8.2. Cấu hình

Cách đơn giản nhất là qua `application.yml`:

```yaml
spring:
  jackson:
    default-property-inclusion: non_null      # bỏ field null khỏi JSON
    serialization:
      indent-output: false
    deserialization:
      fail-on-unknown-properties: false
    time-zone: UTC
```

Khi cần tùy biến bằng code, dùng **customizer**, nó bổ sung lên cấu hình của Boot chứ không thay thế:

```java
// Tùy biến KHÔNG thay thế cấu hình của Boot
@Bean
public Jackson2ObjectMapperBuilderCustomizer jacksonCustomizer() {
    return builder -> builder
        .featuresToEnable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
        .serializerByType(Long.class, ToStringSerializer.instance); // xem bẫy Long bên dưới
}
```

> ⚠️ Nếu bạn tự định nghĩa `@Bean ObjectMapper`, auto-configuration của Boot sẽ **lùi lại** (vì nó chỉ tạo `ObjectMapper` khi bạn chưa có), và bạn **mất toàn bộ mặc định của Boot**. Triệu chứng điển hình: ngày tháng đột nhiên ra dạng số timestamp, field lạ bắt đầu gây lỗi. Hãy dùng customizer hoặc `spring.jackson.*`.

Ghi chú phiên bản: Boot 3.x dùng Jackson 2.x (package `com.fasterxml.jackson`). Boot 4 / Spring 7 chuyển sang **Jackson 3** (package `tools.jackson`), vẫn hỗ trợ Jackson 2 dạng deprecated.

### 8.3. Cạm bẫy thường gặp

**Entity quan hệ hai chiều.** `Order` có `List<OrderLine>`, mỗi `OrderLine` lại có field `order` trỏ ngược về. Jackson serialize `Order`, đi vào `lines`, mỗi line lại serialize `order`, rồi lại `lines`... vô hạn, cho tới `StackOverflowError` hoặc `JsonMappingException: Infinite recursion`. Giải pháp tốt nhất là dùng DTO; các cách vá khác là `@JsonManagedReference`/`@JsonBackReference`, `@JsonIgnore`, hoặc `@JsonIdentityInfo`.

**Serialize entity có quan hệ lazy.** Jackson chạm vào quan hệ lazy sau khi session đã đóng sẽ gây `LazyInitializationException`, hoặc gặp lỗi khi serialize proxy của Hibernate (`ByteBuddyInterceptor`). Giải pháp: DTO, hoặc fetch join; module `jackson-datatype-hibernate` có nhưng hạn chế.

**`Long` id lớn gửi tới JavaScript.** Kiểu `Number` của JavaScript là số thực double (IEEE 754), chỉ biểu diễn chính xác số nguyên tới 2^53 − 1. ID kiểu Snowflake 64-bit vượt ngưỡng này, nên frontend nhận `1234567890123456789` thành `1234567890123456800`. Gọi API với ID đó thì không tìm thấy. Giải pháp: serialize ID thành chuỗi.

**`BigDecimal` cho tiền tệ.** Có thể bị ghi dạng khoa học `1E+3`, hoặc client parse thành double và mất chính xác. Giải pháp: bật `WRITE_BIGDECIMAL_AS_PLAIN`, gửi dạng chuỗi, hoặc dùng số nguyên theo đơn vị nhỏ nhất (đồng, cent).

**Múi giờ.** `LocalDateTime` không có thông tin múi giờ, nên hai hệ thống ở hai múi giờ hiểu cùng một giá trị khác nhau. Dùng `Instant`/`OffsetDateTime` cho API và lưu trữ theo UTC.

**Field boolean `isActive`.** Jackson suy tên property từ getter `isActive()`, nên JSON ra `"active"` chứ không phải `"isActive"`. Giải pháp: `@JsonProperty("isActive")` hoặc đặt tên field là `active`. Record thì dùng đúng tên component.

**Polymorphism với `@JsonTypeInfo(use = CLASS)`.** Cho phép JSON chỉ định tên class cần tạo, mở ra lỗ hổng deserialization (kẻ tấn công chỉ định một class "gadget" có tác dụng phụ nguy hiểm). Dùng `Id.NAME` với `@JsonSubTypes` liệt kê whitelist, và không bật default typing toàn cục.

**Enum gặp giá trị lạ.** Server cũ nhận giá trị enum mới do client gửi sẽ ném `InvalidFormatException`. Giải pháp: `READ_UNKNOWN_ENUM_VALUES_USING_DEFAULT_VALUE` kết hợp `@JsonEnumDefaultValue`.

**Mass assignment.** Bind JSON thẳng vào entity, client gửi thêm `"role":"ADMIN"` và tự nâng quyền. Giải pháp: DTO chỉ chứa các field được phép sửa.

**Record**: Jackson hỗ trợ record từ 2.12; Boot 3 đã đủ mới.

| Bẫy | Hiện tượng | Giải pháp |
|---|---|---|
| Entity quan hệ hai chiều | `StackOverflowError` / `Infinite recursion` | DTO; `@JsonManagedReference`/`@JsonBackReference`; `@JsonIgnore`; `@JsonIdentityInfo` |
| Serialize entity lazy | `LazyInitializationException` hoặc lỗi serialize proxy Hibernate | DTO; fetch join |
| `Long` id vượt 2^53 tới JavaScript | Frontend nhận sai số | Serialize thành chuỗi |
| `BigDecimal` tiền tệ | Dạng `1E+3` hoặc client parse thành double | `WRITE_BIGDECIMAL_AS_PLAIN`; gửi chuỗi; số nguyên đơn vị nhỏ nhất |
| Múi giờ | `LocalDateTime` bị hiểu sai giữa hệ thống | `Instant`/`OffsetDateTime`, lưu UTC |
| Boolean `isActive` | JSON ra `active` | `@JsonProperty("isActive")` hoặc đổi tên field |
| `@JsonTypeInfo(use = CLASS)` | Lỗ hổng deserialization | `Id.NAME` + `@JsonSubTypes` whitelist |
| Record | Cần Jackson 2.12+ | Boot 3 đã đủ |
| Enum giá trị lạ | `InvalidFormatException` | `READ_UNKNOWN_ENUM_VALUES_USING_DEFAULT_VALUE` + `@JsonEnumDefaultValue` |
| Mass assignment | Client tự gán `"role":"ADMIN"` | DTO chỉ chứa field cho phép |

Các annotation hay dùng: `@JsonProperty`, `@JsonIgnore`, `@JsonInclude`, `@JsonFormat(pattern = ...)`, `@JsonCreator`, `@JsonView`, `@JsonNaming(SnakeCaseStrategy.class)`, `@JsonUnwrapped`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Boot cấu hình sẵn ObjectMapper khác Jackson gốc: bỏ qua field lạ, ghi ngày dạng ISO, tự đăng ký JavaTimeModule. Tôi tùy biến qua `spring.jackson.*` hoặc Jackson2ObjectMapperBuilderCustomizer, không tự tạo bean ObjectMapper vì sẽ mất các mặc định đó. Các bẫy tôi gặp nhiều nhất là vòng lặp vô hạn với entity hai chiều, lazy loading khi serialize, cả hai giải quyết bằng DTO; và ID Long vượt 2^53 bị JavaScript làm tròn nên phải serialize thành chuỗi. Polymorphic thì dùng Id.NAME với whitelist subtype để tránh lỗ hổng deserialization."*

---

## Phần 9: CORS

### 9.1. Bài toán: frontend gọi API bị trình duyệt chặn

Frontend chạy ở `https://app.example.com`, API ở `https://api.example.com`. Code JavaScript gọi `fetch("https://api.example.com/orders")` và nhận lỗi trong console: "has been blocked by CORS policy". Trong khi đó gọi bằng Postman hay curl thì bình thường. Vì sao?

Trình duyệt áp dụng **Same-Origin Policy** (chính sách cùng nguồn gốc): JavaScript của một trang chỉ được đọc response từ cùng **origin** (giao thức + domain + port). Đây là cơ chế bảo vệ người dùng: nếu không có nó, một trang độc hại bạn vô tình mở có thể dùng cookie đăng nhập của bạn để gọi API ngân hàng và đọc kết quả.

**CORS (Cross-Origin Resource Sharing)** là cơ chế để server **cho phép có chọn lọc** các origin khác được gọi mình, bằng cách trả về các header `Access-Control-Allow-*`.

### 9.2. Cơ chế: simple request và preflight

1. Với **request "đơn giản"** (GET/POST với vài header cơ bản và content type dạng form), trình duyệt gửi request kèm header `Origin`. Server trả về response kèm `Access-Control-Allow-Origin`. Nếu origin không được phép, trình duyệt chặn JavaScript đọc response (request vẫn đã tới server).
2. Với **request "không đơn giản"** (method PUT/DELETE/PATCH, có header `Authorization`, hoặc `Content-Type: application/json`, tức là hầu hết request REST), trình duyệt gửi trước một request **preflight** bằng method `OPTIONS` để hỏi: "origin này có được gọi method này với các header này không?". Chỉ khi server trả lời đồng ý, trình duyệt mới gửi request thật.

```
Browser                                    API server
   │── OPTIONS /orders  (preflight) ───────────▶│
   │   Origin: https://app.example.com           │
   │   Access-Control-Request-Method: POST       │
   │◀── 200, Access-Control-Allow-Origin: ... ───│
   │                                             │
   │── POST /orders  (request thật) ────────────▶│
   │◀── 201, Access-Control-Allow-Origin: ... ───│
```

### 9.3. Cấu hình trong Spring MVC

```java
@Configuration
public class CorsConfig implements WebMvcConfigurer {
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
            .allowedOrigins("https://app.example.com")
            .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE")
            .allowedHeaders("*")
            .exposedHeaders("Location", "X-Correlation-Id") // header mà JavaScript được phép đọc
            .allowCredentials(true)                          // cho phép gửi cookie / Authorization
            .maxAge(3600);                                   // trình duyệt cache kết quả preflight 1 giờ
    }
}
```

Hoặc dùng `@CrossOrigin(origins = "...")` trên controller hoặc method. Lưu ý `exposedHeaders`: mặc định JavaScript chỉ đọc được vài header cơ bản; muốn đọc `Location` sau khi tạo resource, phải khai báo ở đây.

### 9.4. Các bẫy

- **`allowCredentials(true)` cùng `allowedOrigins("*")` là không được phép**: Spring ném `IllegalArgumentException`, và trình duyệt cũng từ chối. Nếu cần nhiều origin, dùng `allowedOriginPatterns("https://*.example.com")`.
- **Có Spring Security**: request preflight `OPTIONS` không mang credential, nên Security chặn nó với 401 **trước khi** tới cấu hình CORS của MVC. Bạn phải bật `http.cors(Customizer.withDefaults())` trong cấu hình Security và cung cấp bean `CorsConfigurationSource` (hoặc để Security dùng lại cấu hình CORS của MVC nếu có `HandlerMappingIntrospector`).
- **CORS không phải cơ chế bảo mật phía server**: chỉ trình duyệt tuân thủ nó. curl, Postman, hay một server khác gọi API không bị CORS chặn. Đừng dùng CORS thay cho xác thực.
- **Cấu hình CORS ở cả API gateway lẫn service**: response có header `Access-Control-Allow-Origin` bị lặp, trình duyệt từ chối với lỗi "multiple values". Chỉ cấu hình ở một nơi.

> 💡 **Liên hệ .NET**: tương đương `AddCors` + `UseCors`. Ở .NET, thứ tự middleware quan trọng (`UseCors` phải đặt trước `UseAuthorization`); ở Spring, điểm cần nhớ là CORS và Security phải được cấu hình cùng nhau.

**Khi phỏng vấn, trả lời gọn như sau:** *"CORS là cơ chế để server cho phép trình duyệt gọi từ origin khác, qua các header Access-Control-Allow. Request REST thường không đơn giản nên trình duyệt gửi preflight OPTIONS trước. Trong Spring tôi cấu hình qua WebMvcConfigurer hoặc CorsConfigurationSource. Ba bẫy: không dùng `*` khi allowCredentials, phải dùng allowedOriginPatterns; có Spring Security thì phải bật `http.cors()` nếu không preflight bị 401; và chỉ cấu hình một nơi, không cả gateway lẫn service. CORS chỉ trình duyệt tuân thủ, không thay cho xác thực."*

---

## Phần 10: File upload/download

### 10.1. Upload và download cơ bản

```java
@PostMapping(path = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
public ResponseEntity<DocumentDto> upload(
        @RequestPart("file") MultipartFile file,
        @RequestPart("meta") @Valid DocumentMeta meta) throws IOException { // phần JSON đi kèm file
    if (file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Empty file");
    // KHÔNG tin file.getOriginalFilename() và getContentType(): client gửi gì cũng được
    String safeName = UUID.randomUUID() + extensionOf(file); // tránh path traversal ../../
    try (InputStream in = file.getInputStream()) {           // stream, không dùng getBytes() với file lớn
        storage.save(safeName, in, file.getSize());
    }
    return ResponseEntity.status(HttpStatus.CREATED).body(new DocumentDto(safeName));
}

@GetMapping("/documents/{id}")
public ResponseEntity<Resource> download(@PathVariable String id) {
    Resource resource = storage.load(id); // ví dụ FileSystemResource / InputStreamResource
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_OCTET_STREAM)
        .header(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename("report.pdf", StandardCharsets.UTF_8).build().toString())
        .body(resource); // ResourceHttpMessageConverter stream ra, hỗ trợ Range request
}
```

Giải thích các điểm an toàn:
- **Không tin `getOriginalFilename()`**: tên file do client gửi, có thể là `../../etc/passwd`. Nếu bạn ghép thẳng vào đường dẫn lưu trữ, kẻ tấn công có thể ghi đè file ngoài thư mục cho phép (lỗ hổng **path traversal**). Luôn tự sinh tên (UUID).
- **Không tin `getContentType()`**: client có thể gửi file `.exe` với content type `image/png`. Muốn kiểm tra thật thì đọc **magic bytes** (vài byte đầu đặc trưng cho từng định dạng), ví dụ bằng Apache Tika.
- **Dùng stream, không `getBytes()`**: `getBytes()` đọc cả file vào RAM; vài request upload file lớn cùng lúc có thể gây OOM.
- Khi download, trả về `Resource` để `ResourceHttpMessageConverter` stream nội dung ra mà không nạp toàn bộ vào bộ nhớ, và còn hỗ trợ **Range request** (tải tiếp khi bị ngắt). Header `Content-Disposition: attachment` báo trình duyệt tải file về thay vì hiển thị.

### 10.2. Cấu hình giới hạn

```yaml
spring:
  servlet:
    multipart:
      max-file-size: 20MB       # mặc định 1MB
      max-request-size: 25MB    # mặc định 10MB
      file-size-threshold: 2KB  # file lớn hơn ngưỡng này được ghi tạm ra đĩa thay vì giữ trong RAM
```

Vượt giới hạn sẽ ném `MaxUploadSizeExceededException`; xử lý nó trong `@ControllerAdvice` để trả `413 Payload Too Large` thay vì 500.

### 10.3. File rất lớn và export lớn

- **File rất lớn** (hàng trăm MB, vài GB): đừng cho đi qua service. Service cấp một **presigned URL** (URL có chữ ký, hết hạn sau vài phút) của object storage như S3/MinIO, client upload **thẳng** lên storage (có thể dùng multipart upload để resume). Khi upload xong, storage gửi sự kiện hoặc client gọi callback để service xử lý tiếp (quét virus, xử lý bất đồng bộ). Cách này không chiếm thread và băng thông của service.
- **Export lớn** (CSV hàng triệu dòng): dùng `StreamingResponseBody` để ghi dần ra output stream, không giữ toàn bộ trong RAM.

**Khi phỏng vấn, trả lời gọn như sau:** *"Upload tôi nhận MultipartFile qua `@RequestPart`, có thể kèm một phần JSON, cấu hình max-file-size và max-request-size, trả 413 khi vượt. Không tin tên file và content type từ client: tự sinh tên để tránh path traversal, kiểm tra magic bytes nếu cần. Luôn stream, không getBytes. Download trả Resource để stream và hỗ trợ Range. File rất lớn thì cho client upload thẳng lên S3 bằng presigned URL, service chỉ xử lý sự kiện khi upload xong."*

---

## Phần 11: HTTP client: RestTemplate, WebClient, RestClient, HTTP Interface, OpenFeign

### 11.1. Bài toán: gọi service khác bằng gì?

Trong microservice, `order-service` cần gọi `inventory-service` qua HTTP. Spring có tới năm lựa chọn, ra đời ở các thời điểm khác nhau. Interviewer hay hỏi "dùng cái nào cho code mới, vì sao".

### 11.2. Năm lựa chọn

- **`RestTemplate`**: client đồng bộ, kiểu "template method" (`getForObject`, `exchange`...). Ra đời sớm nhất, code cũ dùng rất nhiều. Đã ở **maintenance mode** từ Spring 5 (chỉ sửa lỗi, không thêm tính năng), và Spring team đã công bố lộ trình deprecate trong dòng 7.x.
- **`WebClient`**: client non-blocking, reactive, thuộc WebFlux. Cần dependency `spring-webflux`. Dùng được trong ứng dụng MVC bằng cách gọi `.block()`, nhưng như vậy kéo cả Reactor vào dự án chỉ để gọi HTTP đồng bộ.
- **`RestClient`**: client đồng bộ với **fluent API** hiện đại (giống phong cách WebClient nhưng blocking). Có từ **Spring 6.1 (Boot 3.2+)**, là lựa chọn được khuyên dùng cho code blocking mới. Dùng chung hạ tầng (message converter, interceptor) với RestTemplate, và rất hợp với virtual threads.
- **HTTP Interface** (`@HttpExchange`): bạn chỉ khai báo một interface Java với các annotation, Spring sinh proxy để gọi HTTP. Có từ Spring 6.0, dùng RestClient làm backend từ 6.1. Tương tự Feign nhưng nằm ngay trong Spring Framework.
- **OpenFeign** (Spring Cloud OpenFeign): cũng khai báo interface, tích hợp LoadBalancer và Resilience4j qua Spring Cloud. Nhưng Spring Cloud OpenFeign đã ở trạng thái **feature-complete** (chỉ bảo trì), và Spring khuyên chuyển sang HTTP Interface.

| Client | Kiểu | Trạng thái | Ghi chú |
|---|---|---|---|
| `RestTemplate` | Đồng bộ, template method | Maintenance mode từ Spring 5; có lộ trình deprecate trong dòng 7.x | Code cũ rất nhiều |
| `WebClient` | Non-blocking, reactive | Active | Cần `spring-webflux`; `.block()` trong MVC được nhưng kéo theo Reactor |
| `RestClient` | Đồng bộ, fluent API | Spring 6.1+ (Boot 3.2+), khuyên dùng cho code blocking mới | Dùng chung hạ tầng với RestTemplate; hợp với virtual threads |
| HTTP Interface (`@HttpExchange`) | Khai báo interface, Spring sinh proxy | Spring 6.0+ (backend RestClient từ 6.1) | Giống Feign nhưng thuộc Spring Framework |
| OpenFeign | Khai báo interface | Feature-complete, khuyên chuyển sang HTTP Interface | Tích hợp LoadBalancer, Resilience4j qua Spring Cloud |

### 11.3. Code ví dụ

```java
// RestClient
@Configuration
public class ClientConfig {
    @Bean
    RestClient inventoryRestClient(RestClient.Builder builder) { // builder do Boot cấu hình sẵn (Jackson, observation)
        var factory = new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()); // timeout kết nối
        factory.setReadTimeout(Duration.ofSeconds(5));                               // timeout đọc response
        return builder
            .baseUrl("http://inventory-service")
            .requestFactory(factory)
            .defaultHeader("X-Client", "order-service")
            .build();
    }
}

@Service
@RequiredArgsConstructor
public class InventoryClient {
    private final RestClient inventoryRestClient;

    public StockDto getStock(String sku) {
        return inventoryRestClient.get()
            .uri("/stocks/{sku}", sku)
            .retrieve()
            .onStatus(status -> status.value() == 404, (req, res) -> {
                throw new SkuNotFoundException(sku);   // đổi 404 thành exception nghiệp vụ
            })
            .body(StockDto.class);
    }
}
```

Kết quả: `getStock("ABC")` gửi `GET http://inventory-service/stocks/ABC`, parse JSON thành `StockDto`. Nếu inventory trả 404, ta ném `SkuNotFoundException` thay vì exception chung chung của HTTP. Nếu inventory không trả lời trong 5 giây, ném exception timeout thay vì treo thread mãi mãi.

```java
// HTTP Interface: chỉ khai báo
@HttpExchange("/stocks")
public interface InventoryApi {
    @GetExchange("/{sku}")
    StockDto getStock(@PathVariable String sku);

    @PostExchange("/reservations")
    ReservationDto reserve(@RequestBody ReserveRequest req);
}

@Bean
InventoryApi inventoryApi(RestClient inventoryRestClient) {
    HttpServiceProxyFactory factory = HttpServiceProxyFactory
        .builderFor(RestClientAdapter.create(inventoryRestClient)).build();
    return factory.createClient(InventoryApi.class); // Spring sinh implementation
}
```

Sau đó inject `InventoryApi` và gọi `inventoryApi.getStock("ABC")` như một method Java bình thường. Cấu hình timeout, base URL được kế thừa từ `inventoryRestClient`.

```java
// WebClient (reactive)
Mono<StockDto> stock = webClient.get().uri("/stocks/{sku}", sku)
    .retrieve()
    .bodyToMono(StockDto.class)
    .timeout(Duration.ofSeconds(3));
```

### 11.4. Điểm production cho mọi HTTP client

- **Luôn đặt timeout** (cả connect lẫn read/response). Mặc định của nhiều client là **vô hạn**. Hậu quả dây chuyền: downstream treo, thread gọi nó treo theo, thread pool cạn, toàn bộ ứng dụng ngừng phản hồi (cascading failure). Đây là nguyên nhân sự cố production rất phổ biến.
- **Connection pool** (Apache HttpClient 5, Reactor Netty): giới hạn số kết nối tới mỗi route để một downstream chậm không chiếm hết kết nối.
- **Retry chỉ cho thao tác idempotent**, kèm backoff (đợi tăng dần) và jitter (thêm ngẫu nhiên để các client không retry cùng lúc). Kết hợp **circuit breaker** (Resilience4j): khi downstream lỗi liên tục, tạm ngừng gọi và trả lỗi ngay.
- **Dùng `RestClient.Builder`/`WebClient.Builder` do Boot inject**, thay vì tự `RestClient.create()`, để có sẵn observation: metric `http.client.requests` và lan truyền trace id sang service khác.
- `ResponseErrorHandler` mặc định ném `HttpClientErrorException` cho 4xx và `HttpServerErrorException` cho 5xx.

> 💡 **Liên hệ .NET**: `RestClient`/`RestTemplate` tương đương `HttpClient` dùng qua `IHttpClientFactory`. HTTP Interface/OpenFeign tương đương thư viện **Refit**.

**Khi phỏng vấn, trả lời gọn như sau:** *"RestTemplate đang ở maintenance mode. Với ứng dụng MVC blocking mới tôi dùng RestClient của Spring 6.1, kết hợp HTTP Interface để khai báo client bằng interface; ứng dụng WebFlux thì dùng WebClient. OpenFeign đã feature-complete và Spring khuyên chuyển sang HTTP Interface. Dù dùng client nào, tôi luôn đặt connect và read timeout vì mặc định thường là vô hạn, giới hạn connection pool, chỉ retry thao tác idempotent kèm backoff, dùng circuit breaker, và dùng builder do Boot inject để có metric và trace."*

---

## Phần 12: OpenAPI với springdoc

**OpenAPI** (trước đây gọi là Swagger) là chuẩn mô tả REST API dưới dạng file JSON/YAML: có những endpoint nào, nhận tham số gì, trả về gì. Từ file đó có thể sinh tài liệu tương tác (Swagger UI), sinh code client, hoặc kiểm thử hợp đồng.

Boot 3 dùng **springdoc-openapi 2.x**. Thư viện cũ springfox không hỗ trợ Boot 3 và đã ngừng phát triển.

```xml
<dependency>
    <groupId>org.springdoc</groupId>
    <artifactId>springdoc-openapi-starter-webmvc-ui</artifactId>
    <version>2.x.x</version> <!-- chọn bản tương thích với phiên bản Boot -->
</dependency>
```

Sau khi thêm dependency:
- Spec JSON có ở `/v3/api-docs`; Swagger UI ở `/swagger-ui.html`.
- springdoc tự sinh spec từ mapping, constraint của `@Valid`, kiểu trả về. Bạn bổ sung mô tả bằng `@Operation`, `@ApiResponse`, `@Schema`, `@Parameter`, `@Tag`:

```java
@Operation(summary = "Lấy đơn hàng theo id")
@ApiResponse(responseCode = "200", description = "Thành công")
@ApiResponse(responseCode = "404", description = "Không tìm thấy",
             content = @Content(schema = @Schema(implementation = ProblemDetail.class)))
@GetMapping("/{id}")
public OrderDto get(@PathVariable Long id) { ... }
```

Một số lưu ý:
- Tắt ở production nếu API là nội bộ: `springdoc.api-docs.enabled=false`, `springdoc.swagger-ui.enabled=false`.
- Có hai hướng làm việc: **code-first** (viết code, springdoc sinh spec) và **contract/API-first** (viết spec trước, dùng `openapi-generator` sinh interface rồi implement). API-first phù hợp khi nhiều team phụ thuộc vào hợp đồng API và cần thống nhất trước khi code.

> 💡 **Liên hệ .NET**: springdoc tương đương Swashbuckle hoặc `Microsoft.AspNetCore.OpenApi` (.NET 9).

**Khi phỏng vấn, trả lời gọn như sau:** *"Với Boot 3 tôi dùng springdoc-openapi 2, springfox không còn hỗ trợ. Spec tự sinh ở `/v3/api-docs`, bổ sung bằng `@Operation`, `@ApiResponse`, `@Schema`, và khai báo ProblemDetail cho response lỗi. Tắt Swagger UI ở production nếu API nội bộ. Khi nhiều team phụ thuộc hợp đồng, tôi cân nhắc API-first: viết spec trước rồi sinh interface bằng openapi-generator."*

---

## Góc nhìn từ .NET

| Spring MVC | ASP.NET Core | Ghi chú |
|---|---|---|
| `DispatcherServlet` | Endpoint routing middleware + MVC | Điểm vào điều phối request |
| Servlet `Filter` | **Middleware** (`app.Use...`) | Cùng vị trí: trước framework MVC |
| `HandlerInterceptor` | **Action filter** / Resource filter (`IActionFilter`, `IAsyncResourceFilter`) | Biết action nào sẽ được gọi |
| `@ControllerAdvice` + `@ExceptionHandler` | Exception filter / `UseExceptionHandler` / `IExceptionHandler` (.NET 8) | Xử lý lỗi tập trung |
| `ProblemDetail` | `ProblemDetails` + `AddProblemDetails()` | Cùng chuẩn RFC 7807 |
| `@RestController` | `[ApiController]` + `ControllerBase` | `[ApiController]` tự trả 400 khi model invalid; Spring cần `@Valid` |
| `@GetMapping("/{id}")` | `[HttpGet("{id}")]` | |
| `@PathVariable`, `@RequestParam`, `@RequestBody`, `@RequestHeader` | `[FromRoute]`, `[FromQuery]`, `[FromBody]`, `[FromHeader]` | |
| `ResponseEntity<T>` | `ActionResult<T>`, `IResult` (`Results.Ok`, `CreatedAtAction`) | |
| Bean Validation `@NotNull`, `@Size` | DataAnnotations `[Required]`, `[StringLength]` / FluentValidation | |
| Custom `ConstraintValidator` | `ValidationAttribute` / FluentValidation | |
| `HttpMessageConverter` (Jackson) | Input/Output formatters (System.Text.Json) | |
| `WebMvcConfigurer.addCorsMappings` | `AddCors` + `UseCors` | Thứ tự middleware quan trọng ở .NET; ở Spring, CORS và Security cấu hình cùng nhau |
| `RestClient` / `RestTemplate` | `HttpClient` qua `IHttpClientFactory` | |
| HTTP Interface / OpenFeign | Refit | |
| springdoc | Swashbuckle / `Microsoft.AspNetCore.OpenApi` (.NET 9) | |
| Functional endpoints (`RouterFunction`) | Minimal APIs | |
| Tomcat thread-per-request | Kestrel + async/await trên thread pool | |

Ba khác biệt quan trọng nhất:

**Mô hình thread.** Trong ASP.NET Core, mọi thứ mặc định là async (`Task`, `async/await`): khi chờ I/O, thread được trả về pool. Spring MVC mặc định là **blocking thread-per-request**: một thread Tomcat bị giữ suốt thời gian request, kể cả khi đang chờ DB. Vì vậy Spring MVC dễ cạn thread hơn khi downstream chậm. Virtual threads (Java 21) thu hẹp khoảng cách này mà không cần đổi code sang reactive. Nếu muốn mô hình non-blocking giống .NET, Spring có WebFlux (file `02-webflux-reactive.md`).

**Validation không tự động.** `[ApiController]` tự kiểm tra model và trả 400. Spring **bắt buộc** bạn ghi `@Valid` hoặc `@Validated`; quên là dữ liệu đi thẳng vào service mà không được kiểm tra. Đây là lỗi dev .NET mới sang Java rất hay mắc.

**Thứ tự pipeline.** Ở .NET, thứ tự middleware được khai báo tuần tự trong `Program.cs`, đọc từ trên xuống là thấy. Ở Spring, filter được sắp theo `@Order`, Security có filter chain riêng với thứ tự riêng, và interceptor đăng ký trong `WebMvcConfigurer`. Khi debug, hãy bật log `DEBUG` cho `org.springframework.security` hoặc `org.springframework.web` để thấy thứ tự thực tế.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. `@Controller` và `@RestController` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`@RestController` là `@Controller` cộng `@ResponseBody`: giá trị trả về được ghi thẳng vào body (thường là JSON) thay vì được hiểu là tên view.

Với `@Controller` thuần, method trả về `String` được hiểu là tên view, `ViewResolver` sẽ tìm template (Thymeleaf...) để render HTML. Với `@RestController`, giá trị trả về đi qua `HttpMessageConverter` (Jackson) để ghi thành JSON theo header `Accept`. Xem Phần 1.3 và 3.1.

**Điểm cộng**: biết có thể dùng `@Controller` và đặt `@ResponseBody` trên từng method khi một controller vừa trả HTML vừa trả JSON.

</details>

**Q2. `@PathVariable` và `@RequestParam` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`@PathVariable` lấy giá trị từ URI template (`/orders/{id}`) và dùng để định danh resource; `@RequestParam` lấy từ query string hoặc form (`?status=PAID`) và dùng để lọc, sắp xếp, phân trang.

`@PathVariable` mặc định là bắt buộc. `@RequestParam` hỗ trợ `required = false` và `defaultValue`, và có thể nhận `List` (`?ids=1,2,3` hoặc `?ids=1&ids=2`). Xem Phần 3.2.

**Điểm cộng**: nhắc rằng tên tham số cần cờ compile `-parameters` (Boot cấu hình sẵn), và từ Spring 6.1 thiếu cờ này sẽ lỗi nếu không ghi tên tường minh.

</details>

**Q3. Mô tả luồng xử lý request trong Spring MVC.**
<details><summary>Đáp án</summary>

Request đi qua filter chain, vào DispatcherServlet, được HandlerMapping tìm handler và interceptor, rồi HandlerAdapter gọi controller; giá trị trả về được message converter ghi ra; exception được HandlerExceptionResolver xử lý.

Chi tiết: Filter chain, DispatcherServlet, HandlerMapping (trả về handler + interceptors), HandlerAdapter, `preHandle`, argument resolver và message converter tạo tham số (kèm `@Valid`), controller chạy, return value handler và message converter ghi response, `postHandle`, exception resolver hoặc view resolver, `afterCompletion`, filter chiều ra. Xem Phần 1.3.

**Điểm cộng**: nêu được hai hệ quả: với `@ResponseBody`, body đã ghi trước `postHandle`; exception trong filter không tới `@ControllerAdvice`.

</details>

**Q4. `ResponseEntity` dùng để làm gì?**
<details><summary>Đáp án</summary>

Để kiểm soát toàn bộ response: status, header và body.

Ví dụ `ResponseEntity.created(uri).body(dto)` trả 201 kèm header `Location`, `noContent().build()` trả 204, `ResponseEntity.of(optional)` trả 404 khi rỗng, và có thể thêm ETag hay Cache-Control. Khi status luôn cố định, có thể dùng `@ResponseStatus` trên method thay thế. Xem Phần 4.

**Điểm cộng**: chọn đúng status cho từng tình huống (401 với 403, 400 với 422, 409, 412).

</details>

**Q5. Làm sao validate request body?**
<details><summary>Đáp án</summary>

Thêm `spring-boot-starter-validation`, đặt constraint (`@NotBlank`, `@Size`...) trên DTO, và đánh `@Valid` trước `@RequestBody`.

Khi lỗi, Spring ném `MethodArgumentNotValidException`, xử lý trong `@RestControllerAdvice` để trả 400 với danh sách field lỗi. Object lồng nhau (hoặc phần tử của list) cần `@Valid` trên field để cascading validation. Xem Phần 5.

**Điểm cộng**: biết thiếu starter hoặc quên `@Valid` thì không có gì được kiểm tra, khác với `[ApiController]` của .NET.

</details>

**Q6. Xử lý exception toàn cục thế nào?**
<details><summary>Đáp án</summary>

Dùng `@RestControllerAdvice` chứa các method `@ExceptionHandler`, thường kế thừa `ResponseEntityExceptionHandler`, và trả về `ProblemDetail`.

`ResponseEntityExceptionHandler` xử lý sẵn các exception chuẩn của Spring MVC. Thêm handler cho exception nghiệp vụ, và một fallback cho `Exception` chỉ log đầy đủ ở server, không lộ chi tiết cho client. Xem Phần 6.

**Điểm cộng**: biết exception trong filter (Spring Security) không tới advice và cách xử lý bằng `AuthenticationEntryPoint`/`AccessDeniedHandler`.

</details>

**Q7. PUT và PATCH khác nhau thế nào? POST có idempotent không?**
<details><summary>Đáp án</summary>

PUT thay thế toàn bộ resource và idempotent; PATCH cập nhật một phần và không đảm bảo idempotent; POST không idempotent.

Gửi PUT nhiều lần với cùng body cho cùng kết quả. PATCH phụ thuộc định dạng: "đặt status thành PAID" thì idempotent, "tăng số lượng thêm 1" thì không. POST gửi nhiều lần có thể tạo nhiều bản ghi, nên khi client có thể retry (thanh toán, tạo đơn), cần dùng Idempotency-Key. Xem Phần 7.2 và 7.3.

**Điểm cộng**: nhắc tới JSON Merge Patch (RFC 7396) và JSON Patch (RFC 6902).

</details>

### Trung cấp

**Q8. Filter, Interceptor và AOP khác nhau thế nào? Khi nào dùng cái nào?**
<details><summary>Đáp án</summary>

Filter chạy trước DispatcherServlet với request/response thô; Interceptor chạy quanh handler và biết handler nào; AOP bọc method của bất kỳ bean nào, không liên quan HTTP.

Filter (chuẩn Servlet) dùng cho security, CORS, encoding, log request, correlation id, vì áp dụng cho mọi request kể cả static resource và có thể bọc request/response. Interceptor (Spring MVC) dùng khi cần biết method controller và annotation của nó: phân quyền theo annotation, locale, đo thời gian handler. AOP dùng cho transaction, cache, audit nghiệp vụ, retry ở tầng service. Xem Phần 2.

**Điểm cộng**: biết `postHandle` không sửa được header với REST, và Spring Security bản chất là một filter.

</details>

**Q9. `@Valid` và `@Validated` khác nhau thế nào?**
<details><summary>Đáp án</summary>

`@Valid` của Jakarta hỗ trợ cascading nhưng không hỗ trợ group; `@Validated` của Spring hỗ trợ group, và khi đặt trên class thì bật method validation qua AOP.

Method validation qua `@Validated` trên service ném `ConstraintViolationException`, mặc định thành 500 nếu không xử lý. Từ Spring 6.1, controller có built-in method validation khi constraint đặt trực tiếp trên tham số, ném `HandlerMethodValidationException`. Xem Phần 5.1 và 5.2.

**Điểm cộng**: biết bẫy group bỏ qua constraint thuộc `Default`, và lựa chọn thay thế là dùng DTO riêng cho create và update.

</details>

**Q10. ProblemDetail là gì? Lợi ích?**
<details><summary>Đáp án</summary>

ProblemDetail là định dạng lỗi chuẩn theo RFC 7807 (nay là RFC 9457), với các field `type`, `title`, `status`, `detail`, `instance` cộng field mở rộng, content type `application/problem+json`.

Spring 6 hỗ trợ sẵn qua `ProblemDetail`, `ErrorResponse`, `ErrorResponseException`, và mọi exception chuẩn của MVC đều implement `ErrorResponse`. Lợi ích: client xử lý lỗi thống nhất giữa các service, không phải mỗi team tự định nghĩa format. Xem Phần 6.3.

**Điểm cộng**: biết `spring.mvc.problemdetails.enabled` và cách kế thừa `ErrorResponseException` cho exception nghiệp vụ.

</details>

**Q11. Thiết kế phân trang cho API danh sách lớn?**
<details><summary>Đáp án</summary>

Offset dễ làm nhưng chậm khi đi sâu và lệch khi dữ liệu thay đổi; với danh sách lớn hoặc feed, tôi dùng keyset/cursor.

Offset lớn buộc DB quét qua các dòng bị bỏ; dữ liệu chèn thêm giữa hai lần gọi làm lặp hoặc sót phần tử. Keyset dùng `WHERE (created_at, id) < (:ts, :id)` với index phù hợp nên nhanh và ổn định, đổi lại không nhảy trang tùy ý. Luôn giới hạn page size, whitelist field sort, cân nhắc bỏ tổng số bằng `Slice`. Xem Phần 7.5.

**Điểm cộng**: biết `ScrollPosition`/`Window` của Spring Data 3.1+ và cảnh báo serialize `PageImpl` từ Spring Data 3.3.

</details>

**Q12. Các cách versioning API? Bạn chọn cách nào?**
<details><summary>Đáp án</summary>

Có bốn cách: URI path, query param, header tùy chỉnh, media type; tôi thường chọn URI path (`/v1`).

URI path rõ ràng, dễ route ở gateway, dễ cache và test. Chỉ tăng major version khi có breaking change; thay đổi thêm field optional thì giữ nguyên version và client phải bỏ qua field lạ (tolerant reader). Deprecate có lịch trình với header `Deprecation`/`Sunset`. Xem Phần 7.4.

**Điểm cộng**: biết Spring Framework 7 có hỗ trợ API versioning sẵn.

</details>

**Q13. Cấu hình CORS khi có Spring Security cần chú ý gì?**
<details><summary>Đáp án</summary>

Preflight `OPTIONS` không mang credential nên bị Security chặn trước khi tới MVC; phải bật `http.cors()` và cung cấp `CorsConfigurationSource`.

Ngoài ra không dùng `*` cùng `allowCredentials(true)` (dùng `allowedOriginPatterns`), và không cấu hình CORS trùng ở cả gateway lẫn service vì header bị lặp. Xem Phần 9.4.

**Điểm cộng**: nhấn mạnh CORS chỉ trình duyệt tuân thủ, không phải cơ chế bảo mật phía server.

</details>

**Q14. RestTemplate, WebClient, RestClient khác nhau gì? Code mới chọn gì?**
<details><summary>Đáp án</summary>

RestTemplate đồng bộ và đang ở maintenance mode; WebClient là reactive non-blocking; RestClient (Spring 6.1) đồng bộ với fluent API hiện đại. Ứng dụng MVC mới dùng RestClient, ứng dụng WebFlux dùng WebClient.

Có thể kết hợp RestClient với HTTP Interface (`@HttpExchange`) để khai báo client bằng interface. OpenFeign đã feature-complete, Spring khuyên chuyển sang HTTP Interface. Xem Phần 11.

**Điểm cộng**: luôn đặt timeout, và dùng builder do Boot inject để có metric và trace propagation.

</details>

**Q15. Jackson trong Boot có những cấu hình mặc định nào khác Jackson gốc? Vì sao không nên tự tạo `ObjectMapper` bean?**
<details><summary>Đáp án</summary>

Boot tắt `FAIL_ON_UNKNOWN_PROPERTIES`, tắt `WRITE_DATES_AS_TIMESTAMPS`, tắt `DEFAULT_VIEW_INCLUSION`, và tự đăng ký các module như JavaTimeModule. Tự tạo bean `ObjectMapper` làm auto-config lùi lại nên mất các mặc định đó.

Triệu chứng sau khi tự tạo bean: ngày tháng thành số timestamp, field lạ bắt đầu gây lỗi. Nên dùng `Jackson2ObjectMapperBuilderCustomizer` hoặc thuộc tính `spring.jackson.*`. Xem Phần 8.

**Điểm cộng**: nhắc Boot 4 chuyển sang Jackson 3 (package `tools.jackson`).

</details>

**Q16. Tại sao không trả entity JPA trực tiếp từ controller?**
<details><summary>Đáp án</summary>

Vì lộ field nội bộ, gây vòng lặp và lỗi lazy loading khi serialize, trói API vào schema DB, và mở ra mass assignment khi bind ngược.

Quan hệ hai chiều gây `StackOverflowError`; quan hệ lazy gây `LazyInitializationException` hoặc N+1; đổi cột DB là vỡ API; client gửi thêm field như `role` có thể ghi đè dữ liệu nhạy cảm. Dùng DTO (record) kèm mapper như MapStruct. Xem Phần 7.6 và 8.3.

**Điểm cộng**: liên hệ với `spring.jpa.open-in-view` che giấu lỗi lazy nhưng giữ connection suốt request.

</details>

### Senior

**Q17. Thiết kế endpoint thanh toán chống double-submit/retry.**
<details><summary>Đáp án</summary>

Bắt buộc header Idempotency-Key, lưu key trong bảng có unique constraint, request trùng thì trả lại response đã lưu.

Bảng idempotency gồm key (PK), hash của request, trạng thái, response, TTL. Xử lý trong transaction, insert key trước để unique constraint chặn request song song. Request trùng đã xong thì trả response cũ; cùng key khác body thì 422; đang xử lý thì 409. Truyền idempotency key tiếp xuống payment provider. Kết hợp outbox pattern nếu cần phát event. Xem Phần 7.3.

**Điểm cộng**: phân biệt idempotency phía server với deduplication phía consumer; đặt TTL cho key; scope key theo user để tránh đụng độ.

</details>

**Q18. Service gọi API bên ngoài chậm làm toàn bộ app không phản hồi. Phân tích.**
<details><summary>Đáp án</summary>

Với thread-per-request, mỗi request giữ một thread Tomcat chờ downstream; không có timeout thì 200 thread bị chiếm hết và mọi request khác, kể cả health check, phải xếp hàng.

Giải pháp: đặt connect và read timeout; circuit breaker và bulkhead (Resilience4j) để ngừng gọi khi downstream lỗi và giới hạn số thread dành cho nó; fallback; giới hạn connection pool; tách thread pool riêng cho tích hợp ngoài; dùng async hoặc virtual threads; cache. Liveness probe không nên phụ thuộc downstream, nếu không Kubernetes sẽ restart pod vô ích. Xem Phần 11.4.

**Điểm cộng**: gọi đúng tên hiện tượng cascading failure và giải thích bulkhead.

</details>

**Q19. Exception từ Spring Security filter không đi qua `@ControllerAdvice`. Làm sao thống nhất format lỗi?**
<details><summary>Đáp án</summary>

Vì filter chạy trước DispatcherServlet; tôi cấu hình `AuthenticationEntryPoint` (401) và `AccessDeniedHandler` (403) để ghi ProblemDetail.

Có thể inject `HandlerExceptionResolver` vào entry point và ủy quyền về `@ControllerAdvice`: `resolver.resolveException(req, res, null, ex)`, nhờ vậy dùng chung một nơi định nghĩa format. Lỗi khác trong filter đi tới `/error` (`BasicErrorController`), có thể tùy biến bằng `ErrorAttributes`. Xem Phần 6.4.

**Điểm cộng**: giải thích bằng sơ đồ luồng request ở Phần 1.

</details>

**Q20. Làm sao log request/response body cho debug mà không ảnh hưởng hiệu năng và bảo mật?**
<details><summary>Đáp án</summary>

Dùng một Filter với `ContentCachingRequestWrapper`/`ContentCachingResponseWrapper`, giới hạn kích thước, chỉ bật khi cần, và mask dữ liệu nhạy cảm.

Nhớ gọi `copyBodyToResponse()` ở cuối, nếu không client nhận body rỗng. Bỏ qua multipart, binary, streaming. Mask password, token, thông tin cá nhân. Cache body tốn bộ nhớ nên chỉ bật theo log level hoặc feature flag. Ở production ưu tiên trace và metrics hơn log body. Xem Phần 2.4.

**Điểm cộng**: biết request wrapper chỉ có dữ liệu sau khi downstream đã đọc body.

</details>

**Q21. API trả `Long` id cho frontend bị sai số. Vì sao và xử lý thế nào?**
<details><summary>Đáp án</summary>

Vì `Number` của JavaScript là double IEEE 754, chỉ chính xác tới 2^53 − 1; ID 64-bit kiểu Snowflake bị làm tròn.

Xử lý bằng cách serialize ID thành chuỗi: `@JsonSerialize(using = ToStringSerializer.class)` trên field, hoặc customizer toàn cục cho `Long`; hoặc dùng UUID dạng chuỗi. Xem Phần 8.3.

**Điểm cộng**: nhắc vấn đề tương tự với `BigDecimal` cho tiền tệ.

</details>

**Q22. Upload file 2GB qua API. Thiết kế thế nào?**
<details><summary>Đáp án</summary>

Không cho file đi qua service: cấp presigned URL để client upload thẳng lên object storage, rồi xử lý bất đồng bộ khi upload xong.

Client dùng multipart upload của S3/MinIO để có thể resume. Service nhận callback hoặc event khi hoàn tất, quét virus và xử lý bất đồng bộ. Nếu buộc phải đi qua service: stream (không buffer vào RAM), tăng giới hạn multipart, timeout phù hợp, kiểm tra content type thật bằng magic bytes. Xem Phần 10.3.

**Điểm cộng**: nêu lợi ích về thread, băng thông và khả năng scale.

</details>

**Q23. Optimistic concurrency cho API cập nhật — thiết kế thế nào?**
<details><summary>Đáp án</summary>

Entity có `@Version`; GET trả ETag bằng version; client gửi `If-Match` khi PUT/PATCH; không khớp thì trả 412.

Nếu Hibernate phát hiện xung đột ở lúc commit (ném `OptimisticLockException`), trả 409. Muốn bắt buộc client gửi `If-Match` thì trả 428 Precondition Required khi thiếu. Cách này tránh lost update khi hai người cùng sửa một bản ghi. Xem Phần 7.6.

**Điểm cộng**: phân biệt `If-None-Match` (cache, 304) với `If-Match` (concurrency, 412).

</details>

**Q24. So sánh pipeline Spring MVC với ASP.NET Core.**
<details><summary>Đáp án</summary>

Filter tương ứng middleware, DispatcherServlet tương ứng routing cộng MVC, HandlerInterceptor tương ứng action/resource filter, `@ControllerAdvice` tương ứng exception filter hoặc `IExceptionHandler`.

Message converter tương ứng formatter. AOP proxy không có tương đương trực tiếp trong .NET (thường dùng decorator hoặc filter). ASP.NET Core mặc định async, `[ApiController]` tự validate; Spring MVC mặc định blocking thread-per-request và cần `@Valid`. Xem Góc nhìn từ .NET.

**Điểm cộng**: nhắc virtual threads thu hẹp khoảng cách về mô hình thread.

</details>

**Q25. Khi nào dùng `DeferredResult`/`SseEmitter`/`StreamingResponseBody`?**
<details><summary>Đáp án</summary>

`DeferredResult`/`CompletableFuture` khi kết quả đến từ thread hoặc sự kiện khác; `SseEmitter` để đẩy sự kiện từ server tới client; `StreamingResponseBody` để ghi dữ liệu lớn dạng stream.

`DeferredResult` hợp với long polling hoặc chờ message từ queue, giúp giải phóng thread Tomcat trong lúc chờ. `SseEmitter` dùng cho thông báo, tiến độ xử lý. `StreamingResponseBody` dùng cho export CSV lớn. Cần cấu hình async timeout (`spring.mvc.async.request-timeout`) và một executor riêng (`AsyncTaskExecutor`) thay cho `SimpleAsyncTaskExecutor` mặc định. Xem Phần 1.6.

**Điểm cộng**: biết ThreadLocal (MDC, SecurityContext) không tự lan sang thread xử lý async.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

1. **Quên `@Valid`.**
   - *Câu trả lời sai*: "Đã có `@NotNull` trên DTO thì Spring tự kiểm tra."
   - *Vì sao sai*: constraint chỉ được kiểm tra khi có `@Valid`/`@Validated` và có starter validation.
   - *Trả lời đúng*: "Phải đặt `@Valid` trước `@RequestBody`, khác với `[ApiController]` của .NET."

2. **`ConstraintViolationException` không được xử lý.**
   - *Câu trả lời sai*: "Validation lỗi luôn trả 400."
   - *Vì sao sai*: method validation ở service ném `ConstraintViolationException`, không có handler mặc định nên thành 500.
   - *Trả lời đúng*: "Phải có `@ExceptionHandler(ConstraintViolationException.class)` trả 400."

3. **Sửa header trong `postHandle` với REST.**
   - *Câu trả lời sai*: "Thêm header ở postHandle của interceptor."
   - *Vì sao sai*: với `@ResponseBody`, body đã ghi và response có thể đã commit.
   - *Trả lời đúng*: "Dùng `ResponseBodyAdvice` hoặc Filter."

4. **Nghĩ `@ControllerAdvice` bắt được lỗi trong filter.**
   - *Vì sao sai*: filter chạy trước DispatcherServlet.
   - *Trả lời đúng*: "Lỗi Security xử lý bằng `AuthenticationEntryPoint`/`AccessDeniedHandler`; lỗi khác đi tới `/error`."

5. **Trả 200 với body `{"success": false}`.**
   - *Vì sao sai*: phá ngữ nghĩa HTTP, monitoring đếm lỗi theo status sẽ không thấy lỗi, retry và cache hoạt động sai.
   - *Trả lời đúng*: "Trả đúng status 4xx/5xx kèm ProblemDetail."

6. **Lộ stack trace ra client** (`server.error.include-stacktrace=always`).
   - *Vì sao sai*: lộ cấu trúc code, thư viện, có thể cả dữ liệu, giúp kẻ tấn công.
   - *Trả lời đúng*: "Chỉ log stack trace ở server, client nhận thông điệp chung."

7. **Trailing slash sau khi lên Spring 6.**
   - *Câu trả lời sai*: "`/orders/` và `/orders` là một."
   - *Vì sao sai*: từ Spring 6, trailing slash matching tắt mặc định, `/orders/` trả 404.
   - *Trả lời đúng*: "Cập nhật client hoặc xử lý redirect ở gateway/filter."

8. **CORS dùng `*` với credentials, hoặc cấu hình hai nơi.**
   - *Vì sao sai*: trình duyệt từ chối cả hai trường hợp.
   - *Trả lời đúng*: "Dùng `allowedOriginPatterns`, chỉ cấu hình ở một nơi."

9. **Tin `getOriginalFilename()`.**
   - *Vì sao sai*: tên file do client gửi, có thể chứa `../` gây path traversal.
   - *Trả lời đúng*: "Tự sinh tên file bằng UUID."

10. **HTTP client không timeout.**
    - *Vì sao sai*: mặc định thường vô hạn, downstream treo làm cạn thread pool.
    - *Trả lời đúng*: "Luôn đặt connect và read timeout, kèm circuit breaker."

11. **`@RequestBody` trên GET.**
    - *Vì sao sai*: nhiều proxy và cache bỏ qua body của GET, ngữ nghĩa HTTP không định nghĩa rõ.
    - *Trả lời đúng*: "Dùng query param, hoặc `POST /search` khi tiêu chí lọc phức tạp."

**Câu hỏi follow-up hay gặp**:
- "`@RequestParam List<Long> ids` nhận thế nào?" Client gửi `?ids=1,2,3` hoặc `?ids=1&ids=2`.
- "Một request chạy trên mấy thread?" Mặc định một thread Tomcat suốt request (trừ async MVC); các cơ chế ThreadLocal như MDC, SecurityContext, transaction dựa vào điều này.
- "Tại sao 401 lại gọi là Unauthorized?" Do lịch sử đặt tên; ý nghĩa thực là chưa xác thực; 403 mới là không có quyền.

---

## Bài tập thực hành

1. **Theo dõi luồng request**: viết một Filter, một Interceptor (log ở `preHandle`/`postHandle`/`afterCompletion`), một aspect quanh controller; gọi một endpoint thành công và một endpoint ném exception, quan sát thứ tự log và giải thích.
2. **CRUD hoàn chỉnh**: `/api/v1/products` với DTO record, validation (có một custom constraint), `201 + Location`, `204`, phân trang, `@RestControllerAdvice` trả ProblemDetail. Viết test `@WebMvcTest` + `MockMvc` kiểm tra JSON lỗi.
3. **Idempotency-Key**: hiện thực cho `POST /payments` bằng bảng H2/Postgres; viết test gửi song song 2 request cùng key (dùng `ExecutorService`) và xác nhận chỉ một bản ghi được tạo.
4. **ETag và If-Match**: thêm `@Version` vào entity, trả ETag, xử lý `If-Match` để trả 412 khi không khớp.
5. **RestClient và HTTP Interface**: gọi một service giả (WireMock) có độ trễ 10 giây; cấu hình timeout 2 giây, đổi lỗi thành exception nghiệp vụ; viết bản tương tự bằng `@HttpExchange`.
6. **CORS và Security**: dựng một frontend tĩnh ở origin khác, tái hiện lỗi preflight 401, sửa bằng `http.cors()`.

---

## Tài liệu tham khảo

- Spring Framework Reference — Web on Servlet Stack (Spring MVC): https://docs.spring.io/spring-framework/reference/
- Spring Boot Reference — Web, Validation, Jackson: https://docs.spring.io/spring-boot/
- RFC 9457 (Problem Details for HTTP APIs, thay RFC 7807): https://www.rfc-editor.org/rfc/rfc9457
- RFC 9110 (HTTP Semantics — method, status code, idempotency): https://www.rfc-editor.org/rfc/rfc9110
- Jakarta Bean Validation: https://beanvalidation.org/ — Hibernate Validator: https://hibernate.org/validator/
- Jackson: https://github.com/FasterXML/jackson
- springdoc-openapi: https://springdoc.org/
- MDN — Cross-Origin Resource Sharing (CORS): https://developer.mozilla.org/
- Microsoft Docs — ASP.NET Core Middleware và Filters: https://learn.microsoft.com/aspnet/core/
