# Spring Web (MVC, REST, WebFlux) — bản phân tích sâu

> Đọc trong khoảng 2–2,5 giờ. Bản đầy đủ: [Spring MVC và REST API](../06-spring-web/01-spring-mvc-rest-api.md), [WebFlux và Reactive](../06-spring-web/02-webflux-reactive.md). Code chạy thử: [06-spring-web/examples](../06-spring-web/examples/README.md). Phiên bản mục tiêu: Java 21, Spring Boot 3.5 (Spring Framework 6.2, Tomcat 10.1, Reactor 3.7). Mã nguồn Spring trích trong file lấy từ `spring-webmvc-6.2.19-sources.jar`, `spring-web-6.2.19-sources.jar` và `spring-boot-autoconfigure-3.5.16-sources.jar`; output `[TRACE]`/`[KẾT QUẢ]` là output thật khi chạy `mvn -q -f 06-spring-web/examples/pom.xml test`.

File này chỉ giữ những chủ đề gần như chắc chắn bị hỏi ở vòng senior, nhưng mỗi chủ đề được đi tới tận cơ chế: một request thật đi qua những method nào của Spring, giá trị cụ thể ở từng bước, vì sao Spring thiết kế như vậy, và sự cố production trông ra sao. Khoảng 2/3 dung lượng dành cho Spring MVC (mục 1–7), 1/3 cho WebFlux và Reactor (mục 8–11).

Xuyên suốt file, ví dụ là API đặt lệnh chứng khoán của module examples:

```http
POST /api/v1/orders
Content-Type: application/json
Idempotency-Key: 7f9c-001

{"symbol":"FPT","side":"BUY","quantity":200,"price":120000}
```

Controller tương ứng (rút gọn từ `06-spring-web/examples/src/main/java/com/tutorial/web/order/OrderController.java`):

```java
@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {
    @PostMapping
    public ResponseEntity<Order> place(@Valid @RequestBody PlaceOrderRequest req,
                                       @RequestHeader(name = "Idempotency-Key", required = false) String idemKey) {
        OrderService.PlaceResult result = service.place(req, idemKey);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(result.order().id()).toUri();
        return ResponseEntity.created(location)                       // 201 + Location
                .header("Idempotent-Replayed", String.valueOf(result.replayed()))
                .body(result.order());
    }

    @GetMapping("/{id}")
    public Order get(@PathVariable long id) { return service.find(id); } // không có -> OrderNotFoundException
}

public record PlaceOrderRequest(
        @NotNull @Pattern(regexp = "^[A-Z]{3}$", message = "symbol phải gồm 3 chữ cái in hoa") String symbol,
        @NotNull Order.Side side,
        @NotNull @Positive @LotSize(100) Integer quantity,      // custom constraint: bội số lô 100 (HOSE)
        @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal price) {}
```

## Mục lục

**Phần A — Spring MVC và REST**

- [1. Một request đi qua Spring MVC từ Tomcat tới controller](#1-một-request-đi-qua-spring-mvc-từ-tomcat-tới-controller)
- [2. Argument resolver, HttpMessageConverter và content negotiation](#2-argument-resolver-httpmessageconverter-và-content-negotiation)
- [3. Validation: Valid vs Validated và exception tương ứng](#3-validation-valid-vs-validated-và-exception-tương-ứng)
- [4. Xử lý exception: chuỗi HandlerExceptionResolver và ProblemDetail](#4-xử-lý-exception-chuỗi-handlerexceptionresolver-và-problemdetail)
- [5. Filter vs HandlerInterceptor vs AOP](#5-filter-vs-handlerinterceptor-vs-aop)
- [6. Thread-per-request, Tomcat thread pool và cascading failure](#6-thread-per-request-tomcat-thread-pool-và-cascading-failure)
- [7. Thiết kế REST: HTTP method, idempotency, phân trang, status code, versioning](#7-thiết-kế-rest-http-method-idempotency-phân-trang-status-code-versioning)

**Phần B — WebFlux và Reactor**

- [8. WebFlux: event loop và quy tắc không được block](#8-webflux-event-loop-và-quy-tắc-không-được-block)
- [9. Mono và Flux: lazy, subscribe, map vs flatMap](#9-mono-và-flux-lazy-subscribe-map-vs-flatmap)
- [10. publishOn, subscribeOn và cách bọc code blocking](#10-publishon-subscribeon-và-cách-bọc-code-blocking)
- [11. Backpressure](#11-backpressure)

**Ôn tập**

- [Các câu hỏi nhanh](#các-câu-hỏi-nhanh)
- [Tự kiểm tra](#tự-kiểm-tra)

---

## 1. Một request đi qua Spring MVC từ Tomcat tới controller

**Interviewer muốn kiểm tra gì.** Câu mở thường là "mô tả luồng xử lý một request trong Spring MVC". Người mới kể được tên `DispatcherServlet`, `HandlerMapping`, controller. Người hiểu cơ chế nói được thứ tự chính xác và các hệ quả: vì sao sửa header trong `postHandle` không có tác dụng, vì sao lỗi trong filter không tới `@ControllerAdvice`, `afterCompletion` nhận exception gì. Người từng debug production nhìn một stack trace là biết request đang kẹt ở tầng nào.

### 1.1. Bài toán cụ thể

Team bạn có ba "hiện tượng lạ" trong cùng một tuần:

1. Một interceptor thêm header `X-Processing-Time` trong `postHandle`, nhưng `curl -i` không bao giờ thấy header đó.
2. Một interceptor ghi metric "số request lỗi" trong `afterCompletion(..., Exception ex)` bằng cách đếm `ex != null`. Dashboard báo gần như 0 lỗi, trong khi log đầy `OrderNotFoundException` và client nhận 404 liên tục.
3. Token hết hạn thì client nhận body JSON kiểu khác hẳn mọi lỗi còn lại, dù team đã có `@RestControllerAdvice` trả `ProblemDetail` cho mọi exception.

Cả ba đều có chung một gốc: không nắm được thứ tự các bước bên trong `DispatcherServlet` và vị trí của filter so với nó. Phần dưới đi qua đúng mã nguồn để thấy cả ba là hệ quả tất yếu, không phải bug.

### 1.2. Bên trong hoạt động thế nào — đi từng bước

Cả ba hiện tượng ở trên đều phụ thuộc vào **thứ tự**: cái gì chạy trước, cái gì chạy sau, và lúc một bước chạy thì response đã được gửi đi hay chưa. Vì vậy ta sẽ đi theo đúng một request `POST /api/v1/orders` từ lúc nó chạm vào Tomcat cho tới khi response rời đi.

**Cần nhớ:** `DispatcherServlet`, `Filter`, `HandlerMapping`, `HandlerAdapter`, `HandlerInterceptor` (ba móc `preHandle` / `postHandle` / `afterCompletion`), và một ý: response **đã commit** ngay khi body được ghi, trước cả `postHandle`.

**Request đi từ socket tới Spring như thế nào?** Spring Boot nhúng sẵn Tomcat làm web server. Bên trong Tomcat có ba nhóm thread chia nhau việc:

- Thread **Acceptor** (tên `http-nio-8080-Acceptor`) chỉ làm một việc: nhận kết nối TCP mới.
- Thread **Poller** theo dõi rất nhiều socket cùng lúc (bằng `Selector` của Java NIO) và phát hiện socket nào đã có dữ liệu để đọc.
- Một **pool worker** (các thread `http-nio-8080-exec-1` tới `exec-200`) là những thread thực sự xử lý request.

Khi request đã có đủ dữ liệu, Poller giao socket cho một worker rảnh. Từ thời điểm này, **toàn bộ request chạy trên đúng thread worker đó** cho tới khi response được ghi xong. Mô hình này gọi là thread-per-request, và giới hạn của nó được phân tích ở [mục 6](#6-thread-per-request-tomcat-thread-pool-và-cascading-failure).

Worker đọc dòng đầu và header của HTTP request, đi qua vài tầng nội bộ của Tomcat, rồi chạy **chuỗi Servlet Filter**. Filter cuối cùng trong chuỗi mới gọi vào `DispatcherServlet`, điểm đầu tiên thuộc về Spring MVC. Tính từ đó, request đi qua ba tầng rõ rệt:

1. **Tầng filter.** Đầu tiên là vài filter Spring Boot tự đăng ký (đặt encoding UTF-8, đọc form, gắn request vào ThreadLocal), sau đó tới filter của Spring Security nếu app có, rồi tới filter do bạn viết. Mỗi filter có một số order; order càng nhỏ thì filter càng chạy sớm.
2. **Tầng servlet.** Phần đầu của `DispatcherServlet` gắn locale và request hiện tại vào ThreadLocal (để code ở đâu cũng lấy được request đang xử lý), rồi chuyển vào method điều phối chính.
3. **Tầng handler.** "Handler" là thứ thực sự xử lý request, ở đây là method controller. Adapter chuẩn bị tham số, rồi gọi method controller bằng reflection.

Điều đáng nhớ nhất: filter nằm **bên ngoài** `DispatcherServlet`. Mọi cơ chế của Spring MVC (interceptor, `@ControllerAdvice`) đều nằm bên trong. Hệ quả của điều này sẽ quay lại ở hiện tượng thứ ba.

> 📎 **Để tra mã nguồn (không cần thuộc):** các tầng Tomcat trước filter: `Http11Processor` → `CoyoteAdapter` → `StandardWrapperValve` → `ApplicationFilterChain.doFilter`. Ba filter Boot tự đăng ký: `CharacterEncodingFilter`, `FormContentFilter`, `RequestContextFilter` (order `-105`); filter Security là `DelegatingFilterProxy` (order `-100`). Tầng servlet: `FrameworkServlet.processRequest` → `doService` → `doDispatch`. Tầng handler: `RequestMappingHandlerAdapter` → `InvocableHandlerMethod.doInvoke`.

**Nếu muốn nhìn ba tầng này trên một stack trace thật:** đoạn dưới là stack khi method `boom()` của controller ném exception trong test. Trong test, MockMvc thay Tomcat bằng `MockFilterChain`; trên Tomcat thật, chỗ đó là `ApplicationFilterChain`. Stack trace đọc **từ dưới lên**: dòng dưới cùng là thứ chạy trước, dòng trên cùng là nơi exception xảy ra. Đây là phần để đối chiếu khi debug, không cần nhớ từng dòng; chỉ cần nhận ra ba khối: filter (dưới), servlet (giữa), handler (trên).

```
java.lang.IllegalStateException: secret internal detail: DB password=...
  at com.tutorial.web.order.OrderController.boom(OrderController.java:92)
  at o.s.web.method.support.InvocableHandlerMethod.doInvoke(InvocableHandlerMethod.java:258)
  at o.s.web.method.support.InvocableHandlerMethod.invokeForRequest(InvocableHandlerMethod.java:191)
  at o.s.web.servlet.mvc.method.annotation.ServletInvocableHandlerMethod.invokeAndHandle(...:118)
  at o.s.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter.invokeHandlerMethod(...:991)
  at o.s.web.servlet.mvc.method.AbstractHandlerMethodAdapter.handle(AbstractHandlerMethodAdapter.java:87)   <- tầng handler bắt đầu
  at o.s.web.servlet.DispatcherServlet.doDispatch(DispatcherServlet.java:1089)
  at o.s.web.servlet.DispatcherServlet.doService(DispatcherServlet.java:979)
  at o.s.web.servlet.FrameworkServlet.processRequest(FrameworkServlet.java:1014)
  at o.s.web.servlet.FrameworkServlet.doGet(FrameworkServlet.java:903)
  at jakarta.servlet.http.HttpServlet.service(HttpServlet.java:564)
  at o.s.web.servlet.FrameworkServlet.service(FrameworkServlet.java:885)   <- tầng servlet bắt đầu
  at com.tutorial.web.pipeline.RequestIdFilter.doFilterInternal(RequestIdFilter.java:47)   <- filter của bạn
  at o.s.web.filter.RequestContextFilter.doFilterInternal(RequestContextFilter.java:100)
  at o.s.web.filter.FormContentFilter.doFilterInternal(FormContentFilter.java:93)
  at o.s.web.filter.CharacterEncodingFilter.doFilterInternal(CharacterEncodingFilter.java:201)
  ... (Tomcat: ApplicationFilterChain, StandardWrapperValve, CoyoteAdapter, Http11Processor, NioEndpoint$SocketProcessor)
```

**Trái tim của Spring MVC là method điều phối của `DispatcherServlet`.** Mọi request đều đi qua method này, và thứ tự các bước trong nó giải thích được cả ba hiện tượng ở 1.1. Nó dùng bốn khái niệm:

- **`HandlerMapping`**: tra xem request này do ai xử lý. Với `@RequestMapping`, nó tìm ra method controller khớp URL và HTTP method.
- **Chuỗi thực thi (execution chain)**: kết quả của bước tra cứu, gồm handler (method controller) cộng danh sách interceptor áp dụng cho request đó.
- **`HandlerAdapter`**: biết cách *gọi* một loại handler cụ thể. Spring hỗ trợ nhiều kiểu handler khác nhau, mỗi kiểu cần một adapter riêng; method `@RequestMapping` có adapter riêng của nó.
- **`HandlerInterceptor`**: móc của bạn chạy quanh controller, có ba method `preHandle` (trước), `postHandle` (sau khi controller trả về) và `afterCompletion` (cuối cùng, giống `finally`).

Các bước, theo đúng thứ tự:

1. **Tìm handler.** Spring hỏi lần lượt từng `HandlerMapping`; mapping đầu tiên nhận request thì thắng, không xét tiếp. Không ai nhận thì đi nhánh 404.
2. **Tìm adapter** biết cách gọi handler đó, cũng theo kiểu "ai nhận trước thì thắng".
3. **Chạy `preHandle`** của các interceptor. Một interceptor trả `false` là dừng luôn, controller không chạy.
4. **Gọi controller** qua adapter. Bên trong bước này có ba việc: dựng tham số (đọc body, validate), gọi method, và **ghi body ra response ngay** khi method trả về.
5. **Chạy `postHandle`**, chỉ khi bước 4 không ném exception.
6. **Xử lý kết quả tập trung.** Nếu có exception thì giao cho chuỗi `HandlerExceptionResolver` (mục 4); có view thì render; cuối cùng gọi `afterCompletion`.
7. **Lưới an toàn.** Nếu exception không resolver nào xử lý được, nó được bắt ở vòng ngoài cùng, `afterCompletion` vẫn chạy (lần này nhận exception thật), rồi exception bay ra Tomcat.

Có hai điểm quan trọng hơn cả:

- **Thứ tự cố định:** tìm handler → tìm adapter → `preHandle` → gọi controller → `postHandle`.
- **Exception không bay ra ngoài ngay.** Khi controller ném lỗi ở bước 4, Spring chỉ *cất* exception vào một biến rồi chạy tiếp xuống bước 6. Nghĩa là `postHandle` bị nhảy qua, nhưng việc xử lý lỗi và dọn dẹp vẫn diễn ra ở một chỗ tập trung. Ngay cả `Error` (như `StackOverflowError`) cũng được bọc lại thành `ServletException` để đi cùng đường đó.

Vì "người đầu tiên thắng" ở bước 1, thứ tự trong danh sách mapping là quan trọng: nếu hai `HandlerMapping` cùng nhận được một URL, cái đứng trước sẽ thắng mà không có cảnh báo nào.

**Nếu muốn nhìn các bước này trong mã nguồn:** Spring 6.2.19, đã bỏ phần multipart, last-modified và async cho gọn. Các số (1) tới (7') ứng với 7 bước ở trên. Đây là phần để đối chiếu, không cần nhớ tên method:

```java
// org.springframework.web.servlet.DispatcherServlet#doDispatch (rút gọn)
protected void doDispatch(HttpServletRequest request, HttpServletResponse response) throws Exception {
    HandlerExecutionChain mappedHandler = null;
    try {
        ModelAndView mv = null;
        Exception dispatchException = null;
        try {
            mappedHandler = getHandler(processedRequest);            // (1) hỏi lần lượt các HandlerMapping
            if (mappedHandler == null) {
                noHandlerFound(processedRequest, response);          //     không có handler -> 404
                return;
            }
            HandlerAdapter ha = getHandlerAdapter(mappedHandler.getHandler()); // (2)
            if (!mappedHandler.applyPreHandle(processedRequest, response)) {   // (3) preHandle
                return;
            }
            mv = ha.handle(processedRequest, response, mappedHandler.getHandler()); // (4) gọi controller
            applyDefaultViewName(processedRequest, mv);
            mappedHandler.applyPostHandle(processedRequest, response, mv);     // (5) postHandle
        }
        catch (Exception ex) {
            dispatchException = ex;                                   // exception KHÔNG ném ra ngay
        }
        catch (Throwable err) {
            // As of 4.3, we're processing Errors thrown from handler methods as well
            dispatchException = new ServletException("Handler dispatch failed: " + err, err);
        }
        processDispatchResult(processedRequest, response, mappedHandler, mv, dispatchException); // (6)
    }
    catch (Exception ex) {
        triggerAfterCompletion(processedRequest, response, mappedHandler, ex);  // (7') lỗi không ai xử lý
    }
    ...
}
```

Bước (1) bên trong chỉ là một vòng lặp "ai nhận trước thì thắng":

```java
// DispatcherServlet#getHandler (nguyên văn)
protected HandlerExecutionChain getHandler(HttpServletRequest request) throws Exception {
    if (this.handlerMappings != null) {
        for (HandlerMapping mapping : this.handlerMappings) {
            HandlerExecutionChain handler = mapping.getHandler(request);
            if (handler != null) {
                return handler;     // mapping đầu tiên trả về khác null thắng
            }
        }
    }
    return null;
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** method điều phối là `DispatcherServlet.doDispatch`; bước 1 = `getHandler`, bước 2 = `getHandlerAdapter`, bước 6 = `processDispatchResult`, bước 7' = khối `catch` ngoài cùng gọi `triggerAfterCompletion`. "Chuỗi thực thi" là class `HandlerExecutionChain`; biến cất exception là `dispatchException`.

**Interceptor được gọi theo thứ tự nào?** Ba quy tắc, và cả ba đều nhằm mô phỏng các khối `try/finally` lồng nhau:

- `preHandle` chạy **xuôi** (interceptor 0, 1, 2...). Spring ghi nhớ **vị trí của interceptor cuối cùng đã `preHandle` thành công**. Interceptor nào trả `false` thì vòng lặp dừng, Spring gọi `afterCompletion` để dọn những interceptor đã chạy trước nó, rồi báo cho bước điều phối dừng lại.
- `postHandle` chạy **ngược** (từ cuối về 0), giống cách các khối lồng nhau được thoát ra từ trong ra ngoài.
- `afterCompletion` cũng chạy ngược, nhưng bắt đầu từ **vị trí đã ghi nhớ** chứ không phải từ cuối danh sách. Vì vậy interceptor nào chưa kịp chạy `preHandle` thì cũng không bị gọi `afterCompletion`. Nếu một `afterCompletion` ném lỗi, Spring chỉ ghi log rồi tiếp tục gọi các interceptor còn lại, để một interceptor hỏng không làm những cái khác mất cơ hội dọn dẹp.

**Nếu muốn nhìn ba quy tắc này trong mã nguồn** (nguyên văn, bỏ javadoc; để đối chiếu, không cần nhớ):

```java
// org.springframework.web.servlet.HandlerExecutionChain
boolean applyPreHandle(HttpServletRequest request, HttpServletResponse response) throws Exception {
    for (int i = 0; i < this.interceptorList.size(); i++) {
        HandlerInterceptor interceptor = this.interceptorList.get(i);
        if (!interceptor.preHandle(request, response, this.handler)) {
            triggerAfterCompletion(request, response, null);   // dọn các interceptor đã chạy
            return false;
        }
        this.interceptorIndex = i;                               // ghi nhớ vị trí preHandle thành công
    }
    return true;
}

void applyPostHandle(HttpServletRequest request, HttpServletResponse response, @Nullable ModelAndView mv)
        throws Exception {
    for (int i = this.interceptorList.size() - 1; i >= 0; i--) {   // chạy ngược
        HandlerInterceptor interceptor = this.interceptorList.get(i);
        interceptor.postHandle(request, response, this.handler, mv);
    }
}

void triggerAfterCompletion(HttpServletRequest request, HttpServletResponse response, @Nullable Exception ex) {
    for (int i = this.interceptorIndex; i >= 0; i--) {             // ngược, từ vị trí đã ghi nhớ
        HandlerInterceptor interceptor = this.interceptorList.get(i);
        try {
            interceptor.afterCompletion(request, response, this.handler, ex);
        }
        catch (Throwable ex2) {
            logger.error("HandlerInterceptor.afterCompletion threw exception", ex2);
        }
    }
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** ba method trên là `applyPreHandle` / `applyPostHandle` / `triggerAfterCompletion`; vị trí đã ghi nhớ là field `interceptorIndex`.

**Exception được xử lý ở đâu?** Ở bước 6. Bước này quyết định số phận của exception đã được cất lại, theo thứ tự:

- Nếu có exception, Spring đưa nó cho **chuỗi `HandlerExceptionResolver`** (các bộ xử lý lỗi, trong đó có cái gọi tới `@ExceptionHandler` của bạn, xem mục 4). Resolver ghi response lỗi.
- Render view chỉ chạy khi có view cần vẽ (trang HTML bằng Thymeleaf chẳng hạn). Với REST API, body đã được ghi thẳng ra response nên bước này bị bỏ qua.
- Cuối cùng gọi `afterCompletion` với tham số exception là **`null`**. Comment của chính Spring nói rõ lý do: exception (nếu có) đã được xử lý rồi. Đây là chi tiết giải thích hiện tượng thứ hai ở 1.1.

**Nếu muốn nhìn bước 6 trong mã nguồn** (để đối chiếu, không cần nhớ):

```java
// DispatcherServlet#processDispatchResult (rút gọn)
if (exception != null) {
    Object handler = (mappedHandler != null ? mappedHandler.getHandler() : null);
    mv = processHandlerException(request, response, handler, exception); // chuỗi HandlerExceptionResolver (mục 4)
    errorView = (mv != null);
}
if (mv != null && !mv.wasCleared()) {
    render(mv, request, response);              // chỉ khi có view (Thymeleaf...); REST thì mv == null
}
...
if (mappedHandler != null) {
    // Exception (if any) is already handled..
    mappedHandler.triggerAfterCompletion(request, response, null);   // <- truyền null!
}
```

**Ghép tất cả lại cho một request thành công.** Bảng dưới là output thật của test `FilterInterceptorOrderTest`. Trong test, filter `RequestIdFilter` và interceptor `TimingInterceptor` in ra một dòng `[TRACE]` ở mỗi bước, nên ta đặt được từng dòng output cạnh bước tương ứng ở trên:

| Bước | Dòng `[TRACE]` thật | Spring đang làm gì | Giải thích |
|---|---|---|---|
| 0 | `FILTER before POST /api/v1/orders` | Filter, trước khi chuyển request vào trong | Filter đặt `X-Request-Id` vào header và MDC. Nó chưa biết controller nào sẽ xử lý. |
| 1 | (không in) | Tìm handler | Mapping của `@RequestMapping` khớp `POST` + `/api/v1/orders` với `OrderController#place`, gói cùng `TimingInterceptor` (đăng ký cho `/api/**`) thành chuỗi thực thi. |
| 2 | (không in) | Tìm adapter | Handler là một method controller, nên adapter dành cho `@RequestMapping` nhận nó. |
| 3 | `INTERCEPTOR preHandle handler=OrderController#place` | `preHandle` | Interceptor biết tên method, filter thì không. Vị trí ghi nhớ = 0. |
| 4a | (không in) | Dựng tham số | Jackson đọc JSON thành `PlaceOrderRequest`, `@Valid` chạy Hibernate Validator, header `Idempotency-Key` được lấy ra (mục 2, 3). |
| 4b | `CONTROLLER place` | Gọi method controller | Method controller chạy, trả `ResponseEntity<Order>`. |
| 4c | (không in) | Ghi kết quả trả về | Spring đặt status 201, header `Location`, rồi converter Jackson ghi JSON và **flush** stream. Response đã **commit**: status và header đã gửi xuống socket. |
| 5 | `INTERCEPTOR postHandle committed=true` | `postHandle` | `res.isCommitted()` là `true`. Mọi `setHeader` từ đây bị Tomcat bỏ qua. Không có view vì đây là REST. |
| 6 | (không in) | Xử lý kết quả tập trung | Không có exception, không có view nên không render. |
| 7 | `INTERCEPTOR afterCompletion took=…us` | `afterCompletion` (với `ex = null`) | Chạy ngược từ vị trí ghi nhớ về 0. |
| 8 | `FILTER after status=201` | Filter, sau khi request đi ra | Quay ra filter như thoát khỏi các khối `try` lồng nhau. |

> 📎 **Để tra mã nguồn (không cần thuộc):** bước 1 = `RequestMappingHandlerMapping`; bước 2 = handler kiểu `HandlerMethod`, adapter `RequestMappingHandlerAdapter`; bước 4c = return value handler `HttpEntityMethodProcessor` (cho `ResponseEntity`).

Dòng quan trọng nhất trong bảng là bước 5: `committed=true`. Một response được gọi là **commit** khi status line và header đã được gửi xuống socket. Từ lúc đó, header không thể sửa được nữa, vì client đã nhận chúng rồi. Tomcat không báo lỗi khi bạn gọi `setHeader` sau thời điểm này, nó chỉ lặng lẽ bỏ qua.

**Vì sao response đã commit ngay ở bước 4c, trước cả `postHandle`?** Vì Spring ghi body ngay khi controller trả về, chứ không đợi tới cuối. Converter Jackson ghi body xong thì **flush** stream. Muốn flush body xuống socket thì phải gửi status line và header trước (HTTP quy định header đi trước body), nên lệnh flush này chính là thời điểm response bị commit. Nếu muốn nhìn trong mã nguồn, đó là hai dòng cuối của method ghi trong lớp cha chung của các converter JSON:

```java
// org.springframework.http.converter.AbstractGenericHttpMessageConverter#write (rút gọn)
else {
    writeInternal(t, type, outputMessage);
    outputMessage.getBody().flush();     // flush -> Tomcat gửi status line + header -> response committed
}
```

Cùng test có một chi tiết giúp hiểu rõ hơn. Endpoint `POST /api/v1/orders/12/fill-request` trả `ResponseEntity.status(ACCEPTED).build()`, tức là không có body, và nó in ra `INTERCEPTOR postHandle committed=false`. Không có body thì không có gì để flush, nên tới lúc `postHandle` response vẫn chưa commit. Vậy câu "sửa header trong `postHandle` không có tác dụng" đúng với mọi response **có body**, chứ không phải đúng tuyệt đối.

**Khi có lỗi thì luồng thay đổi ra sao?** Ba kịch bản dưới cũng là output thật của test. Hãy để ý dòng nào **biến mất** so với luồng thành công, vì đó là chỗ cho biết lỗi xảy ra ở bước nào:

| Kịch bản | Chuỗi `[TRACE]` | Vì sao |
|---|---|---|
| `GET /api/v1/orders/424242` (không tồn tại) | `FILTER before` → `preHandle` → `CONTROLLER get` → `afterCompletion` → `FILTER after status=404` | Controller ném `OrderNotFoundException` ở bước 4, exception bị cất lại nên **bỏ qua `postHandle`**. Bước 6 giao exception cho `@RestControllerAdvice`, xong thì gọi `afterCompletion` với `ex = null`. |
| `POST` body sai (quantity 150) | `FILTER before` → `preHandle` → `afterCompletion` → `FILTER after status=400` | **Không có dòng `CONTROLLER`**: lỗi xảy ra lúc dựng tham số (`MethodArgumentNotValidException`), method controller chưa bao giờ được gọi. |
| `GET /api/v1/orders/3` với `Accept: text/csv` | `FILTER before` → `preHandle` → `CONTROLLER get` → `afterCompletion` → `FILTER after status=406` | Controller chạy xong, lỗi xảy ra ở bước 4c khi không converter nào ghi được `text/csv` (`HttpMediaTypeNotAcceptableException`). |

Giờ quay lại ba hiện tượng ở 1.1, cả ba đều giải thích được bằng những gì vừa đọc:

1. Header trong `postHandle` biến mất vì response đã commit ở bước 4c, lúc Jackson flush body.
2. Metric đếm `ex != null` trong `afterCompletion` gần như luôn 0, vì bước 6 truyền **`null`** sau khi resolver đã xử lý exception. `afterCompletion` chỉ nhận exception khác `null` khi **không resolver nào xử lý được** (lưới an toàn ở bước 7').
3. Lỗi token xảy ra trong filter của Spring Security, **trước** khi vào `DispatcherServlet`, nên chuỗi resolver và `@RestControllerAdvice` không bao giờ thấy nó (phân tích ở [mục 4](#4-xử-lý-exception-chuỗi-handlerexceptionresolver-và-problemdetail)).

> 💡 Hình dung đời thường: `DispatcherServlet` là tổng đài công ty. Bảo vệ ở cổng (filter) kiểm tra mọi người nhưng không biết họ gặp ai. Tổng đài tra danh bạ (`HandlerMapping`), gọi đúng người biết cách nối máy (`HandlerAdapter`), lễ tân phòng ban (interceptor) có thể từ chối khách, và khi có sự cố thì chuyển cho phòng chăm sóc khách hàng (`HandlerExceptionResolver`).

> 💡 Liên hệ .NET: Servlet Filter tương đương middleware; `DispatcherServlet` tương đương endpoint routing cộng MVC; `HandlerInterceptor` gần với action filter; `@ControllerAdvice` gần với exception filter hoặc `IExceptionHandler` (.NET 8).

### 1.3. Vì sao thiết kế như vậy — trade-off

Những hành vi "lạ" ở trên không phải ngẫu nhiên. Mỗi cái là mặt trái của một quyết định thiết kế có lý do. Hiểu lý do thì bạn trả lời được câu "tại sao Spring không làm khác đi".

**Vì sao chỉ có một servlet nhận mọi request?** Đây là mẫu thiết kế **Front Controller**: một điểm vào duy nhất, rồi điểm vào đó giao việc cho các danh sách "chiến lược" có thể thay thế (`HandlerMapping`, `HandlerAdapter`, `HandlerExceptionResolver`, `ViewResolver`). Cách này mang lại hai lợi ích:

- Mọi request đi qua cùng một chỗ, nên các việc chung (locale, xử lý exception, interceptor) được áp dụng nhất quán, không controller nào bị sót.
- Nhờ tách riêng việc *tìm* handler (mapping) và việc *gọi* handler (adapter), nhiều kiểu handler rất khác nhau có thể cùng sống trong một app: method `@RequestMapping`, functional endpoint `RouterFunction`, static resource, mỗi loại có adapter riêng. `DispatcherServlet` không cần biết handler là kiểu gì, nó chỉ cần hỏi từng adapter "bạn có gọi được handler này không?" và dùng cái đầu tiên trả lời có.

Cái giá là thêm vài tầng gọi gián tiếp, nhưng chi phí đó tính bằng micro giây, không đáng kể so với thời gian I/O của một request.

> 📎 **Để tra mã nguồn (không cần thuộc):** ba adapter tương ứng là `RequestMappingHandlerAdapter`, `HandlerFunctionAdapter`, `HttpRequestHandlerAdapter`; câu hỏi "gọi được không" là method `supports(handler)`.

**Vì sao exception được giữ lại thay vì ném ra ngay?** Vì Spring muốn chỉ có **một chỗ** quyết định response lỗi trông thế nào. Method điều phối cất exception lại rồi xử lý tập trung ở bước 6. Ở chỗ đó, Spring có thể xóa phần response đang ghi dở (nếu response chưa commit) để ghi response lỗi sạch sẽ, và đảm bảo `afterCompletion` luôn chạy. Phương án khác là để exception bay thẳng ra Tomcat rồi dùng trang lỗi của Tomcat. Spring vẫn giữ đường đó, nhưng chỉ làm lưới an toàn cuối cùng khi không resolver nào xử lý được exception.

**Vì sao body được ghi ngay khi controller trả về, thay vì đợi tới cuối?** Spring hoàn toàn có thể gom cả response vào bộ nhớ rồi mới ghi sau `postHandle`. Nhưng khi đó mọi response lớn (export báo cáo, tải file) đều phải nằm trọn trong RAM. Ghi thẳng ra stream vừa tiết kiệm bộ nhớ, vừa giúp client nhận byte đầu tiên sớm hơn. Cái giá chính là hiện tượng thứ nhất ở 1.1: tới `postHandle` thì đã quá muộn để sửa header. Để bù lại, Spring cung cấp hai chỗ móc vào **trước khi** body được ghi: `ResponseBodyAdvice` (method `beforeBodyWrite` của nó chạy ngay trước khi converter ghi, xem mục 2) và filter bọc bên ngoài.

**Vì sao `afterCompletion` chạy ngược và chỉ cho những interceptor đã `preHandle` thành công?** Vì nó mô phỏng đúng ngữ nghĩa của các khối `try/finally` lồng nhau. Interceptor nào đã "mở tài nguyên" (bắt đầu bấm giờ, gắn MDC cho log) thì chắc chắn được "đóng". Interceptor chưa kịp mở thì không bị gọi để dọn một thứ nó chưa hề tạo ra.

### 1.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: header thêm trong interceptor không tới client.**
- Triệu chứng: code `response.setHeader("X-Processing-Time", ...)` trong `postHandle` hoặc `afterCompletion` không lỗi, không log, nhưng `curl -i` không thấy header.
- Chẩn đoán: log `response.isCommitted()` ở chỗ set header (giống `TimingInterceptor` của module examples). Nếu `true`, header đã gửi đi.
- Sửa: tùy header cần biết thông tin gì.
  - Header biết trước khi xử lý (correlation id): đặt trong filter, **trước** `chain.doFilter`, như `RequestIdFilter`.
  - Header phụ thuộc vào body: dùng `ResponseBodyAdvice`, vì nó chạy ngay trước khi body được ghi.
  - Header chỉ tính được sau khi xử lý xong (thời gian xử lý): trong filter, bọc response bằng `ContentCachingResponseWrapper`. Wrapper này giữ body trong bộ nhớ thay vì gửi đi ngay, nên bạn vẫn đặt được header, rồi gọi `copyBodyToResponse()` để gửi body thật. Cái giá là phải buffer cả body.

**Sự cố 2: metric lỗi sai vì dựa vào tham số `ex` của `afterCompletion`.**
- Triệu chứng: dashboard "error rate" gần 0 trong khi client nhận nhiều 4xx/5xx.
- Chẩn đoán: nhìn lại bước 6 ở 1.2. Khi exception đã được resolver xử lý (trường hợp thường gặp nhất), `afterCompletion` nhận `null`.
- Sửa: đếm lỗi theo `response.getStatus()` trong `afterCompletion`. Tốt hơn nữa là dùng sẵn metric `http.server.requests` của Micrometer/Actuator. Metric này có các tag `status`, `uri` và `outcome` (`SUCCESS`, `CLIENT_ERROR`, `SERVER_ERROR`), nên đếm lỗi theo đó là đủ và chính xác.

**Sự cố 3: sau khi nâng cấp Boot 2 lên Boot 3, một số client nhận 404.**
- Triệu chứng: client cũ gọi `/api/v1/orders/` (có dấu `/` cuối), trước chạy, giờ 404. Log Spring báo `No static resource api/v1/orders.` hoặc `No mapping for POST /api/v1/orders/`.
- Chẩn đoán: Spring 5 coi `/orders/` và `/orders` là một (gọi là trailing slash matching). Spring 6 tắt cơ chế này mặc định, nên `/orders/` không còn khớp với controller nào. Từ Spring 6.1, request không khớp controller thường rơi xuống handler phục vụ file tĩnh mà Boot map cho `/**`, handler này không tìm thấy file và ném `NoResourceFoundException`, kết quả là 404.
- Sửa: sửa client, hoặc thêm redirect/rewrite ở gateway hay trong một filter. Không nên bật lại cơ chế cũ vì nó đã bị deprecate.

### 1.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `postHandle` có chạy khi controller ném exception không? `afterCompletion` thì sao?**
Không. Khi controller ném exception ở bước 4, Spring cất exception lại và nhảy thẳng tới bước xử lý tập trung, nên `postHandle` bị bỏ qua. Còn `afterCompletion` thì luôn chạy cho các interceptor đã `preHandle` thành công. Tham số `ex` của nó là `null` nếu một `HandlerExceptionResolver` đã xử lý exception, và đó là trường hợp phổ biến khi app có `@RestControllerAdvice`. Nó chỉ khác `null` khi không ai xử lý được exception.

**Hỏi: Có ba interceptor A, B, C. B trả `false` trong `preHandle`. Chuyện gì xảy ra?**
`preHandle` của A chạy và trả `true`, nên Spring ghi nhớ vị trí thành công cuối cùng là 0 (A). Tới B thì trả `false`, nên Spring dọn dẹp ngược từ vị trí đã ghi nhớ: chỉ `afterCompletion` của A chạy. C không được gọi method nào, controller không chạy, `postHandle` cũng không chạy. Client nhận đúng những gì B đã ghi vào response, ví dụ `res.setStatus(403)`. Một lỗi hay gặp là B trả `false` mà quên ghi gì, khi đó client nhận 200 với body rỗng.

**Hỏi: Không có handler nào khớp URL thì sao?**
Không `HandlerMapping` nào nhận request, Spring đi nhánh "không tìm thấy handler". Từ Spring 6.1, cờ `throwExceptionIfNoHandlerFound` mặc định là `true`, nên nó ném `NoHandlerFoundException`. Tuy vậy, trong app Boot thường đã có handler phục vụ file tĩnh map cho `/**`, nên request không khớp controller nào sẽ rơi vào handler đó và kết thúc bằng `NoResourceFoundException`. Cả hai đều là exception chuẩn, và `ResponseEntityExceptionHandler` biến chúng thành 404 dạng `ProblemDetail`.

**Hỏi: Một request có thể đi qua filter chain hai lần không?**
Có, trong hai trường hợp. Thứ nhất, khi exception thoát ra khỏi `DispatcherServlet` và Tomcat chuyển request tới trang lỗi `/error`, đó là một **ERROR dispatch** mới, và nó đi qua filter chain thêm một lần. Thứ hai, với request bất đồng bộ (controller trả `DeferredResult` hay `CompletableFuture`), khi kết quả sẵn sàng sẽ có một **ASYNC dispatch** thứ hai. Đó là lý do nên kế thừa `OncePerRequestFilter`: nó gắn một attribute đánh dấu vào request để logic của bạn chỉ chạy một lần.

**Hỏi: `DispatcherServlet` được tạo và đăng ký thế nào trong Spring Boot?**
Một auto-configuration của Boot tạo bean `DispatcherServlet` và một bean đăng ký để map servlet đó vào đường dẫn `/` (tên class: `DispatcherServletAutoConfiguration`, `DispatcherServletRegistrationBean`; nói thêm được thì là điểm cộng). Mặc định `spring.mvc.servlet.load-on-startup=-1`, nghĩa là servlet chỉ được khởi tạo (nạp các `HandlerMapping`, `HandlerAdapter`...) khi request đầu tiên tới. Vì vậy request đầu tiên sau khi deploy chậm hơn hẳn. Đặt giá trị `1` nếu muốn khởi tạo ngay lúc app start.

**Hỏi: Controller ném `StackOverflowError` (là `Error`, không phải `Exception`) thì có tới `@ExceptionHandler` không?**
Có cơ hội. Từ Spring 4.3, method điều phối bắt cả `Throwable` và bọc nó thành `ServletException("Handler dispatch failed: ...")`, nên chuỗi resolver vẫn được gọi như bình thường. Tuy vậy, với `OutOfMemoryError` thì app đã ở trạng thái không đáng tin, cố trả một response lỗi "đẹp" lúc đó không còn nhiều ý nghĩa.

**Hỏi: Spring tìm method khớp URL thế nào, có quét danh sách mỗi request không?**
Không quét lại từ đầu. Lúc khởi động, mapping dành cho `@RequestMapping` quét các bean có `@Controller`/`@RequestMapping`. Với mỗi method, nó tạo một bản mô tả điều kiện khớp (pattern, HTTP method, params, headers, consumes, produces) và lưu vào một registry. Mỗi request chỉ cần tra trong registry đó. Nếu nhiều mapping cùng khớp, Spring chọn cái cụ thể nhất: pattern không có biến thắng pattern có biến. Nếu vẫn hòa giữa hai mapping, Spring báo lỗi "Ambiguous handler methods". Kết quả được gói vào chuỗi thực thi cùng các interceptor có path pattern khớp. (Nói thêm được tên `RequestMappingHandlerMapping` và `RequestMappingInfo` thì là điểm cộng.)

### 1.6. Trả lời mẫu

**Bản 30 giây.** "Spring MVC theo mẫu Front Controller. Request đi qua chuỗi Servlet Filter của Tomcat trước, rồi mới vào `DispatcherServlet`. Ở đó Spring tìm handler và interceptor qua các `HandlerMapping`, chọn `HandlerAdapter` phù hợp, chạy `preHandle`, rồi gọi controller. Lúc gọi, argument resolver và message converter đọc body thành object, và khi controller trả về thì body được ghi ra ngay. Sau đó là `postHandle`. Nếu có exception thì nó đi qua chuỗi `HandlerExceptionResolver`. Cuối cùng `afterCompletion` luôn chạy, giống một khối `finally`."

**Bản 2 phút.** "Tomcat nhận kết nối và giao cho một worker thread. Thread đó chạy chuỗi Servlet Filter, như encoding, Spring Security, correlation id, rồi mới tới `DispatcherServlet`.

Trong `DispatcherServlet`, Spring duyệt các `HandlerMapping`. Mapping của `@RequestMapping` trả về method controller cùng các interceptor khớp path. Tiếp theo Spring chọn `HandlerAdapter` phù hợp, và chạy `preHandle` của các interceptor theo thứ tự.

Adapter dùng argument resolver để dựng tham số. Với `@RequestBody`, converter Jackson đọc JSON, và `@Valid` validate ngay tại đó. Nếu validate lỗi, controller không bao giờ được gọi.

Khi controller trả về, return value handler ghi body và flush luôn, nên response đã commit trước khi tới `postHandle`. Đó là lý do sửa header trong `postHandle` không có tác dụng với response có body. Muốn sửa header thì phải dùng `ResponseBodyAdvice` hoặc filter.

Exception thì không được ném ra ngay. Spring giữ nó lại rồi đưa cho chuỗi `HandlerExceptionResolver`, trong đó có một resolver chuyên gọi `@ExceptionHandler` của controller hoặc của `@ControllerAdvice`. Xử lý xong, `afterCompletion` chạy theo thứ tự ngược và nhận `ex = null`. Vì vậy tôi không đếm lỗi bằng tham số đó mà dựa vào status code hoặc metric `http.server.requests`.

Cuối cùng, vì filter nằm ngoài `DispatcherServlet`, lỗi phát sinh trong filter, ví dụ lỗi xác thực của Spring Security, sẽ không bao giờ tới được `@ControllerAdvice`."

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=FilterInterceptorOrderTest` — in thứ tự Filter, Interceptor, Controller khi thành công, khi controller ném exception và khi body sai; dòng `committed=true` chứng minh body đã ghi trước `postHandle`.

📖 Bản full: [Phần 1: DispatcherServlet và luồng xử lý request](../06-spring-web/01-spring-mvc-rest-api.md#phần-1-dispatcherservlet-và-luồng-xử-lý-request)

---

## 2. Argument resolver, HttpMessageConverter và content negotiation

**Interviewer muốn kiểm tra gì.** "JSON trong body biến thành object Java thế nào?", "`@RequestParam` và `@RequestBody` khác nhau ra sao?", "khi nào ra 415, khi nào 406?". Họ dò xem bạn có biết có một **danh sách resolver** và một **danh sách converter** được duyệt theo thứ tự, và việc chọn định dạng response dựa trên `Accept` chứ không phải "Spring mặc định là JSON".

### 2.1. Bài toán cụ thể

Một ngày, team thêm thư viện xuất báo cáo, thư viện này kéo theo (transitive) `jackson-dataformat-xml`. Không ai đổi dòng code nào trong controller. Sáng hôm sau:
- App mobile vẫn nhận JSON bình thường.
- Nhưng ai mở `https://api.example.com/api/v1/orders/1` bằng trình duyệt để kiểm tra nhanh thì thấy **XML**.
- Một đối tác gửi `Content-Type: text/plain` (lỗi phía họ) nhận `415 Unsupported Media Type`, họ hỏi "tuần trước vẫn 400 cơ mà?" (thực ra tuần trước họ gửi đúng, nhưng không ai giải thích được 415 khác 400 ở đâu).

Để giải thích, bạn cần biết Spring chọn converter thế nào khi **đọc** và khi **ghi**.

### 2.2. Bên trong hoạt động thế nào — đi từng bước

Ở mục 1, bước 4 "gọi controller" được nói lướt qua. Thật ra bên trong bước đó có ba việc: dựng từng tham số cho method controller (bước A), đọc body JSON thành object (bước B), và sau khi controller trả về thì chọn định dạng để ghi response (bước C). Ba việc này dùng chung một kiểu cơ chế: một **danh sách ứng viên được duyệt theo thứ tự, ai nhận trước thì thắng**.

**Cần nhớ:** argument resolver (`HandlerMethodArgumentResolver`), `HttpMessageConverter`, content negotiation (`Content-Type` khi đọc, `Accept` khi ghi), `ResponseBodyAdvice` / `RequestBodyAdvice`, và cặp mã lỗi 415 / 406, cùng bảy annotation lấy dữ liệu từ request (`@PathVariable`, `@RequestParam`, `@RequestHeader`, `@CookieValue`, `@RequestBody`, `@ModelAttribute`, `@RequestPart`).

**Trước khi vào cơ chế: controller lấy dữ liệu từ request bằng những annotation nào?** Đây là câu hỏi nền mà interviewer hay hỏi trước ("liệt kê các cách nhận tham số trong controller"), và mọi phân tích phía dưới đều xoay quanh việc Spring xử lý từng annotation này ra sao. Một HTTP request có năm chỗ chứa dữ liệu: đường dẫn URL, query string, header (kể cả cookie), body, và form multipart. **Có bảy annotation chính, mỗi cái đọc từ một chỗ:**

1. **`@PathVariable`** đọc một đoạn của đường dẫn. Với `GET /api/v1/orders/42`, biến `{id}` nhận `42`.
2. **`@RequestParam`** đọc query string (`?symbol=FPT&page=0`) hoặc field của form `application/x-www-form-urlencoded`. Có `required`, `defaultValue`.
3. **`@RequestHeader`** đọc một header, như `Idempotency-Key` trong ví dụ đặt lệnh.
4. **`@CookieValue`** đọc một cookie theo tên.
5. **`@RequestBody`** đọc **toàn bộ body** (thường là JSON) thành một object, qua `HttpMessageConverter` (bước B bên dưới). Mỗi method chỉ có tối đa một tham số loại này.
6. **`@ModelAttribute`** tạo một object rồi gán các field của nó từ query param hoặc form field (gọi là *data binding*). Đây là cách nhận một bộ lọc nhiều field mà không cần body.
7. **`@RequestPart`** (hoặc `@RequestParam` với kiểu `MultipartFile`) đọc một phần của request `multipart/form-data`, dùng cho upload file.

Ngoài bảy annotation, controller còn nhận được một số kiểu **không cần annotation** vì Spring nhận ra chúng theo kiểu: `HttpServletRequest`/`HttpServletResponse`, `Principal` (người dùng đã đăng nhập), `Locale`, `UriComponentsBuilder`, và `HttpEntity<T>`/`RequestEntity<T>` (body cộng toàn bộ header).

Một method minh họa đủ các loại, đặt trong `OrderController` của ví dụ:

```java
@PostMapping("/{id}/attachments")
public ResponseEntity<Void> attach(
        @PathVariable long id,                                        // 1. /api/v1/orders/42/attachments -> 42
        @RequestParam(defaultValue = "false") boolean overwrite,      // 2. ?overwrite=true
        @RequestHeader("Idempotency-Key") String idemKey,             // 3. header
        @CookieValue(name = "SESSION", required = false) String sid,  // 4. cookie
        @RequestPart("meta") AttachmentMeta meta,                     // 7. phần JSON trong multipart
        @RequestPart("file") MultipartFile file,                      // 7. phần file trong multipart
        Principal user) {                                             //    nhận theo kiểu, không cần annotation
    ...
}

@GetMapping
public PageResponse<Order> search(@ModelAttribute OrderFilter filter) { ... } // 6. ?symbol=FPT&status=NEW -> filter

@PostMapping
public ResponseEntity<Order> place(@Valid @RequestBody PlaceOrderRequest req) { ... } // 5. body JSON
```

Đọc lại đoạn code: hai method đầu không có body JSON nên mọi dữ liệu đến từ URL, header, cookie và các phần của multipart. Method `attach` không dùng được `@RequestBody` cùng lúc với `@RequestPart`, vì body của request multipart đã được chia thành nhiều phần, và mỗi `@RequestPart` đọc đúng một phần theo tên. Method `search` nhận cả một object lọc từ query string nhờ `@ModelAttribute` (annotation này có thể bỏ, xem nhóm catch-all ở bước A). Với .NET, bảng tương ứng gần như một-một: `[FromRoute]`, `[FromQuery]`, `[FromHeader]`, `[FromBody]`, `[FromForm]`.

**Bước A: mỗi tham số của controller do một "argument resolver" tạo ra.** Argument resolver là một object biết cách tạo ra giá trị cho một loại tham số: cái này đọc `@PathVariable` từ URL, cái kia đọc `@RequestHeader`, cái khác đọc body. Adapter của `@RequestMapping` giữ một danh sách các resolver như vậy (interface `HandlerMethodArgumentResolver`). Với mỗi tham số, nó hỏi lần lượt từng resolver "bạn có xử lý được tham số này không?", và resolver đầu tiên trả lời "có" sẽ được dùng. Kết quả lần hỏi đầu được cache lại theo từng tham số, nên chỉ request đầu tiên phải duyệt cả danh sách.

Thứ tự trong danh sách quyết định ai thắng. Danh sách mặc định chia thành bốn nhóm, theo thứ tự: (1) nhóm **theo annotation** (`@RequestParam`, `@PathVariable`, `@RequestBody`, `@RequestHeader`...), (2) nhóm **theo kiểu** (`HttpServletRequest`, `HttpEntity`, `UriComponentsBuilder`...), (3) nhóm **custom** của bạn, (4) nhóm **catch-all** cho tham số không có annotation. Ba điều rút ra:

- **Tham số có annotation được xử lý trước.** Resolver **của bạn** (thêm qua `WebMvcConfigurer.addArgumentResolvers`) được chèn vào nhóm custom, tức là **sau** các resolver có sẵn. Hệ quả: bạn không thể "đè" cách Spring xử lý `@RequestBody` bằng một custom resolver, vì resolver có sẵn đã nhận tham số đó trước.
- **Tham số không có annotation rơi vào nhóm catch-all ở cuối.** Kiểu đơn giản như `int page` hay `String symbol` được coi như có `@RequestParam`. Kiểu phức tạp như `OrderFilter filter` được coi như có `@ModelAttribute`, nghĩa là Spring tạo object rồi gán các field của nó từ query param. Đó là vì sao `search(OrderFilter filter)` không có annotation nào vẫn nhận được `?symbol=FPT&status=NEW`.
- **Với method `place` trong ví dụ,** tham số `@RequestBody PlaceOrderRequest req` do resolver của `@RequestBody` xử lý (resolver này đọc body bằng converter, xem bước B), còn `@RequestHeader String idemKey` do resolver của header xử lý. Header luôn là chuỗi; nếu kiểu tham số khác chuỗi (ví dụ `long`), Spring dùng bộ chuyển kiểu (`ConversionService`) để chuyển, và chuyển không được thì ném `MethodArgumentTypeMismatchException`, client nhận 400.

**Nếu muốn nhìn danh sách này trong mã nguồn** (rút gọn; để đối chiếu, không cần nhớ tên từng resolver, chỉ cần thấy bốn comment chia nhóm):

```java
// RequestMappingHandlerAdapter#getDefaultArgumentResolvers (rút gọn)
// Annotation-based argument resolution
resolvers.add(new RequestParamMethodArgumentResolver(getBeanFactory(), false));
resolvers.add(new PathVariableMethodArgumentResolver());
resolvers.add(new ServletModelAttributeMethodProcessor(false));
resolvers.add(new RequestResponseBodyMethodProcessor(getMessageConverters(), this.requestResponseBodyAdvice)); // @RequestBody
resolvers.add(new RequestHeaderMethodArgumentResolver(getBeanFactory()));
...
// Type-based argument resolution
resolvers.add(new ServletRequestMethodArgumentResolver());
resolvers.add(new HttpEntityMethodProcessor(getMessageConverters(), this.requestResponseBodyAdvice));
resolvers.add(new UriComponentsBuilderMethodArgumentResolver());
...
// Custom arguments
if (getCustomArgumentResolvers() != null) {
    resolvers.addAll(getCustomArgumentResolvers());
}
// Catch-all
resolvers.add(new PrincipalMethodArgumentResolver());
resolvers.add(new RequestParamMethodArgumentResolver(getBeanFactory(), true));  // kiểu đơn giản không annotation
resolvers.add(new ServletModelAttributeMethodProcessor(true));                  // kiểu phức tạp không annotation
```

> 📎 **Để tra mã nguồn (không cần thuộc):** danh sách nằm trong `RequestMappingHandlerAdapter#getDefaultArgumentResolvers`; câu hỏi "xử lý được không" là `supportsParameter`; resolver của `@RequestBody` là `RequestResponseBodyMethodProcessor`, của header là `RequestHeaderMethodArgumentResolver`; chuyển kiểu đi qua `WebDataBinder`.

**Bước B: body được đọc bằng một "message converter", chọn theo `Content-Type`.** Message converter (interface `HttpMessageConverter`) là object biết chuyển giữa byte của HTTP và object Java cho một định dạng cụ thể: một cái cho JSON (dùng Jackson), một cái cho chuỗi thuần, một cái cho XML... Khi gặp tham số `@RequestBody`, Spring làm theo thứ tự:

- Đầu tiên lấy `Content-Type` của request. Nếu client không gửi header này, Spring coi body là `application/octet-stream` (một dãy byte không rõ định dạng).
- Sau đó duyệt danh sách converter và hỏi từng cái "bạn có đọc được body định dạng này thành kiểu `PlaceOrderRequest` không?". Cần thỏa **cả hai** điều kiện: đúng định dạng và đúng kiểu đích.
- Converter đầu tiên trả lời "có" sẽ đọc body, và vòng lặp dừng. Ngay trước và sau khi đọc là chỗ móc cho `RequestBodyAdvice` nếu bạn muốn can thiệp (ví dụ giải mã body).
- Nếu duyệt hết mà không ai nhận, Spring ném `HttpMediaTypeNotSupportedException`, tức là **415**.

**Nếu muốn nhìn các bước này trong mã nguồn** (rút gọn; để đối chiếu, không cần nhớ):

```java
// AbstractMessageConverterMethodArgumentResolver#readWithMessageConverters (rút gọn)
contentType = inputMessage.getHeaders().getContentType();
if (contentType == null) {
    noContentType = true;
    contentType = MediaType.APPLICATION_OCTET_STREAM;      // thiếu Content-Type -> coi là octet-stream
}
for (HttpMessageConverter<?> converter : this.messageConverters) {
    if (converter instanceof GenericHttpMessageConverter<?> genericConverter) {
        if (genericConverter.canRead(targetType, contextClass, contentType)) {   // đúng kiểu + đúng định dạng?
            converterTypeToUse = ConverterType.GENERIC;
        }
    }
    else if (targetClass != null && converter.canRead(targetClass, contentType)) {
        converterTypeToUse = ConverterType.BASE;
    }
    if (converterTypeToUse != null) {
        if (message.hasBody()) {
            HttpInputMessage msgToUse = getAdvice().beforeBodyRead(message, parameter, targetType, converterClass); // RequestBodyAdvice
            body = ... converter.read(...);                              // Jackson parse JSON ở đây
            body = getAdvice().afterBodyRead(body, msgToUse, parameter, targetType, converterClass);
        }
        break;                                                           // converter đầu tiên đọc được thắng
    }
}
if (body == NO_VALUE) {                                                  // không ai nhận
    ...
    throw new HttpMediaTypeNotSupportedException(contentType, ...);      // -> 415
}
```

**Danh sách converter gồm những ai và theo thứ tự nào?** Spring MVC đăng ký sẵn: converter cho `byte[]`, cho `String`, cho `Resource` (file), cho form, rồi **converter XML nếu classpath có `jackson-dataformat-xml`**, rồi tới **converter Jackson cho JSON**. Để ý: converter XML chỉ xuất hiện khi có thư viện XML trên classpath, và Spring thuần đặt XML **trước** JSON. Spring Boot sắp xếp lại điều này: nó đẩy converter XML xuống cuối danh sách. Chi tiết này sẽ là chìa khóa cho bài toán ở 2.1.

> 📎 **Để tra mã nguồn (không cần thuộc):** đọc body là `readWithMessageConverters`; danh sách mặc định nằm ở `WebMvcConfigurationSupport#addDefaultHttpMessageConverters`, theo thứ tự `ByteArrayHttpMessageConverter`, `StringHttpMessageConverter`, `ResourceHttpMessageConverter`, `ResourceRegionHttpMessageConverter`, `AllEncompassingFormHttpMessageConverter`, `MappingJackson2XmlHttpMessageConverter` (XML), `MappingJackson2HttpMessageConverter` (JSON); Boot đẩy XML xuống cuối ở `HttpMessageConverters#reorderXmlConvertersToEnd`.

Áp vào request mẫu (`Content-Type: application/json`, kiểu đích `PlaceOrderRequest`), Spring hỏi lần lượt như sau:

| Converter (thứ tự Boot) | Đọc được `PlaceOrderRequest` từ `application/json`? | Kết quả |
|---|---|---|
| Converter `byte[]` | Không: chỉ đọc `byte[]` | bỏ qua |
| Converter `String` | Không: chỉ đọc `String` | bỏ qua |
| Converter `Resource`, converter form | Không | bỏ qua |
| Converter Jackson (JSON) | **Có**: hỗ trợ `application/json` và `application/*+json`, kiểu bất kỳ | Jackson đọc stream thành `PlaceOrderRequest[symbol=FPT, side=BUY, quantity=200, price=120000]`, dừng vòng lặp |

Giờ đổi `Content-Type` thành `text/plain`, đúng như đối tác ở 2.1 (đây cũng là test `ValidationTest.sai_ContentType_tra415`). Converter `String` đọc được `text/plain`, nhưng chỉ đọc thành kiểu `String`, không phải `PlaceOrderRequest`. Jackson thì đọc được `PlaceOrderRequest` nhưng chỉ nhận JSON. Không ai thỏa cả hai điều kiện, nên Spring ném `HttpMediaTypeNotSupportedException` và client nhận **415**.

So sánh với trường hợp `Content-Type` đúng là JSON nhưng body hỏng, ví dụ `{"symbol":`. Lúc này Jackson **đã được chọn**, chỉ là parse thất bại. Jackson ném lỗi, Spring bọc thành `HttpMessageNotReadableException`, và client nhận **400**. Tóm lại: **415 nghĩa là "không ai hiểu định dạng này", 400 nghĩa là "hiểu định dạng nhưng nội dung sai"**.

**Chiều ngược lại: controller trả về những kiểu gì, và mỗi kiểu thành response ra sao?** Trước khi xem Spring chọn định dạng ghi ở bước C, cần biết những gì controller REST có thể trả về, vì interviewer hay hỏi "khi nào dùng `ResponseEntity`". **Có năm kiểu trả về hay gặp:**

1. **Object thường** (`Order`, `List<Order>`, record): Spring ghi object thành body, status mặc định **200**. Muốn status khác mà vẫn trả object thì thêm `@ResponseStatus(HttpStatus.CREATED)` lên method.
2. **`ResponseEntity<T>`**: tự đặt được cả status, header và body. Dùng khi cần 201 kèm `Location`, header tùy biến như `Idempotent-Replayed`, hay trả 204 không body.
3. **`ProblemDetail`**: body lỗi chuẩn RFC 9457 (mục 4), content type `application/problem+json`.
4. **`void`** (thường kèm `@ResponseStatus(HttpStatus.NO_CONTENT)`): không có body.
5. **Kiểu bất đồng bộ** (`CompletableFuture<T>`, `DeferredResult<T>`, `Callable<T>`, `SseEmitter`): giải phóng worker Tomcat trong lúc chờ, xem 6.3 và câu hỏi nhanh 9–10.

```java
@GetMapping("/{id}")
public Order get(@PathVariable long id) { ... }                       // 1. 200 + JSON

@PostMapping
public ResponseEntity<Order> place(...) {                             // 2. 201 + Location + header riêng
    return ResponseEntity.created(location).header("Idempotent-Replayed", "false").body(order);
}

@DeleteMapping("/{id}")
@ResponseStatus(HttpStatus.NO_CONTENT)
public void delete(@PathVariable long id) { ... }                     // 4. 204, không body
```

Với cả ba method trên, phần "ghi body" đều đi qua cùng một cơ chế chọn converter mô tả ngay dưới đây; `ResponseEntity` chỉ khác ở chỗ status và header được lấy từ object bạn trả về thay vì giá trị mặc định.

**Bước C: khi ghi response, định dạng được chọn theo header `Accept`.** Việc client và server thỏa thuận định dạng response được gọi là **content negotiation**: client nói "tôi chấp nhận những định dạng này" qua header `Accept`, server đối chiếu với những định dạng nó có thể tạo ra, rồi chọn một. Hãy hình dung nó như một phép giao hai tập hợp:

1. **Client chấp nhận gì?** Lấy từ header `Accept`. Trong Boot, mặc định chỉ nhìn header này, không nhìn đuôi `.json` trên URL hay tham số `?format=`.
2. **Server tạo được gì?** Tập các định dạng mà converter trong danh sách ghi được cho kiểu trả về (ở đây là `Order`).
3. **Giao hai tập.** Nếu giao rỗng thì ném `HttpMediaTypeNotAcceptableException`, tức **406**. Riêng `ProblemDetail` (body lỗi chuẩn, mục 4) có một lối thoát đặc biệt, được giải thích ở 2.5.
4. **Sắp xếp và chọn.** Phần giao được sắp theo độ cụ thể (loại khớp đích danh đứng trước loại khớp qua ký tự đại diện như `*/*`) và theo trọng số `q`. Trọng số `q` là con số từ 0 tới 1 mà client gắn vào từng định dạng để nói "tôi thích cái này tới mức nào"; không ghi thì mặc định là 1. Spring lấy loại cụ thể đầu tiên.
5. **Ghi.** Duyệt converter, cái đầu tiên ghi được định dạng đã chọn sẽ ghi body, sau khi cho `ResponseBodyAdvice` can thiệp (method `beforeBodyWrite` của nó).

**Nếu muốn nhìn năm bước này trong mã nguồn** (rút gọn; để đối chiếu, không cần nhớ):

```java
// AbstractMessageConverterMethodProcessor#writeWithMessageConverters (rút gọn)
List<MediaType> acceptableTypes = getAcceptableMediaTypes(request);           // (1) từ header Accept
List<MediaType> producibleTypes = getProducibleMediaTypes(request, valueType, targetType); // (2) converter nào ghi được Order
List<MediaType> compatibleMediaTypes = determineCompatibleMediaTypes(acceptableTypes, producibleTypes); // (3) giao

// For ProblemDetail, fall back on RFC 9457 format
if (compatibleMediaTypes.isEmpty() && ProblemDetail.class.isAssignableFrom(valueType)) {
    compatibleMediaTypes = determineCompatibleMediaTypes(this.problemMediaTypes, producibleTypes);
}
if (compatibleMediaTypes.isEmpty()) {
    if (body != null) {
        throw new HttpMediaTypeNotAcceptableException(producibleTypes);       // -> 406
    }
    return;
}
MimeTypeUtils.sortBySpecificity(compatibleMediaTypes);                        // (4) sắp xếp
for (MediaType mediaType : compatibleMediaTypes) {
    if (mediaType.isConcrete()) { selectedMediaType = mediaType; break; }   //     lấy loại cụ thể đầu tiên
    ...
}
for (HttpMessageConverter converter : this.messageConverters) {               // (5) ghi
    if (... converter.canWrite(valueType, selectedMediaType)) {
        body = getAdvice().beforeBodyWrite(body, returnType, selectedMediaType, ...); // ResponseBodyAdvice
        ... converter.write(body, selectedMediaType, outputMessage);
        return;
    }
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** chiều ghi là `AbstractMessageConverterMethodProcessor#writeWithMessageConverters`; hai tập hợp là biến `acceptableTypes` và `producibleTypes`.

Áp vào `GET /api/v1/orders/1` trong app Boot có thư viện XML: tập "server tạo được" gồm các loại JSON đứng trước, các loại XML đứng sau. Bảng dưới là bốn tình huống, ba cái đầu là test thật trong `ContentNegotiationTest`:

| `Accept` của client | Compatible sau khi giao và sắp | Chọn | Kết quả |
|---|---|---|---|
| Không gửi (coi như `*/*`) | Toàn bộ producible, JSON đứng đầu nhờ Boot đẩy XML xuống cuối | `application/json` | JSON |
| `application/xml` | Chỉ các loại XML | `application/xml` | `<Order><id>1</id><symbol>VIC</symbol>...</Order>` (output thật) |
| `text/csv` | Rỗng | (không có) | **406**, `FILTER after status=406` |
| Trình duyệt: `text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8` | Các loại XML khớp **trực tiếp** (`application/xhtml+xml` khớp `application/*+xml` của converter XML, `application/xml;q=0.9`), còn JSON chỉ khớp qua `*/*;q=0.8` | một loại XML | **XML trên trình duyệt**, đúng hiện tượng ở 2.1 |

Hàng cuối là lời giải cho bài toán 2.1. Trình duyệt "xin" đích danh các loại XML với `q` cao, còn JSON chỉ được chấp nhận gián tiếp qua `*/*;q=0.8`. Trước khi có `jackson-dataformat-xml`, server không ghi được XML nên phần giao chỉ còn JSON, và trình duyệt nhận JSON. Khi thư viện XML xuất hiện trên classpath, server ghi được XML, phần giao có thêm các loại XML khớp đích danh, và chúng thắng JSON. Mobile app gửi `Accept: application/json` nên phần giao chỉ có JSON, không bị ảnh hưởng gì.

Còn chuyện Boot đẩy XML xuống cuối danh sách thì sao? Nó chỉ giúp JSON thắng khi client **không ưu tiên gì** (`*/*`). Khi client ưu tiên XML rõ ràng như trình duyệt, thứ tự converter không cứu được.

### 2.3. Vì sao thiết kế như vậy — trade-off

**Vì sao dùng một danh sách converter thay vì "luôn trả JSON"?** Vì HTTP cho client quyền chọn định dạng qua `Accept`, và Spring tôn trọng điều đó bằng cách cho mọi converter có trên classpath tham gia. Lợi ích là muốn hỗ trợ thêm Protobuf, CSV hay XML, bạn chỉ cần thêm converter, không phải sửa controller nào. Cái giá là hành vi của API có thể thay đổi chỉ vì **classpath** thay đổi, đúng như bài toán 2.1. Với API nội bộ chỉ phục vụ JSON, nhiều team khai báo `produces = MediaType.APPLICATION_JSON_VALUE` trên `@RequestMapping` ở cấp class để khóa cứng định dạng.

**Vì sao chỉ dùng header `Accept` mà bỏ kiểu đuôi file?** Spring cũ cho phép gọi `/orders/1.json` hoặc `/orders/1.xml` để chọn định dạng. Cách này bị tắt mặc định từ Spring 5.3 và bị deprecate ở Spring 6 vì hai lý do. Thứ nhất, nó lẫn lộn với path thật: `/files/report.pdf` là tên file hay là yêu cầu định dạng PDF? Thứ hai, nó từng bị lợi dụng cho kiểu tấn công Reflected File Download (lừa trình duyệt tải về một "file" mà nội dung do kẻ tấn công điều khiển). Dùng header thì rõ ràng hơn, đổi lại khó thử nhanh bằng trình duyệt.

**Vì sao body chỉ đọc được một lần?** Converter đọc thẳng từ `InputStream` của request mà không lưu lại bản sao nào. Cách này tiết kiệm bộ nhớ, nhưng stream đã đọc thì không đọc lại được. Hệ quả là mỗi method chỉ có được một `@RequestBody`, và filter nào muốn log body phải bọc request bằng `ContentCachingRequestWrapper` (mục 5).

**`RequestBodyAdvice` và `ResponseBodyAdvice` để làm gì?** Đây là hai điểm móc nằm **ngay trong** vòng converter: một cái chạy quanh lúc đọc body (bước B), một cái chạy ngay trước khi ghi body (bước C). Chúng cho phép giải mã body, bọc response theo một khuôn chung, hay che dữ liệu nhạy cảm mà không phải sửa controller. Điểm mạnh so với filter là chúng biết kiểu Java của body và định dạng đã được chọn, còn filter chỉ thấy byte.

### 2.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: API đột nhiên trả XML.**
- Triệu chứng: như 2.1. Hoặc một biến thể: client gửi `Accept: */*` vẫn nhận JSON, nhưng client gửi `Accept: application/xml, */*` lại nhận XML.
- Chẩn đoán: chạy `mvn dependency:tree -Dincludes=com.fasterxml.jackson.dataformat` để tìm thư viện nào kéo `jackson-dataformat-xml` vào. Bật `logging.level.org.springframework.web=DEBUG`, bạn sẽ thấy dòng `Using 'application/xml', given [text/html, ..., */*;q=0.8] and supported [...]`. Dòng này do chính bước chọn định dạng (bước C ở 2.2) in ra, cho biết Spring đã chọn định dạng nào, client đòi gì và server có gì.
- Sửa: loại dependency nếu không cần, hoặc khóa `produces = "application/json"`.

**Sự cố 2: client gõ sai tên field, dữ liệu "biến mất" âm thầm.**
- Triệu chứng: client gửi `"quantiy": 200` (gõ thiếu chữ t), server nhận `quantity = null` và trả 400 "must not be null", trong khi client khẳng định "tôi có gửi quantity".
- Nguyên nhân: Jackson gốc mặc định báo lỗi khi gặp field lạ (`FAIL_ON_UNKNOWN_PROPERTIES` bật), nhưng Spring Boot cấu hình `ObjectMapper` với cờ này **tắt**, nên field lạ bị bỏ qua lặng lẽ. Điều này tốt cho tương thích ngược, vì client đời mới gửi thêm field sẽ không làm vỡ server đời cũ. Nhưng nó cũng che mất lỗi đánh máy.
- Sửa: chấp nhận hành vi này và dựa vào `@NotNull` để phát hiện thiếu field, hoặc với API nội bộ thì bật `spring.jackson.deserialization.fail-on-unknown-properties=true`. Khi cần tùy biến `ObjectMapper`, hãy dùng property hoặc bean `Jackson2ObjectMapperBuilderCustomizer`. **Đừng** tự khai báo một `@Bean ObjectMapper` mới trừ khi cố ý, vì bean đó thay thế hoàn toàn cấu hình của Boot, và bạn sẽ mất những thứ như `JavaTimeModule` hay định dạng ngày ISO.

**Sự cố 3: id 64-bit bị sai ở frontend.**
- Triệu chứng: id `1234567890123456789` hiển thị thành `1234567890123456800`.
- Nguyên nhân: kiểu `Number` của JavaScript là số thực double, chỉ biểu diễn chính xác số nguyên tới 2^53 − 1 (khoảng 9 triệu tỷ). Jackson ghi `long` ra JSON hoàn toàn đúng, chính phía JavaScript làm tròn khi parse.
- Sửa: ghi id dưới dạng chuỗi, bằng `@JsonSerialize(using = ToStringSerializer.class)` hoặc dùng `String` trong DTO. Số tiền cũng nên là `BigDecimal` ghi dạng chuỗi, hoặc số nguyên theo đơn vị nhỏ nhất.

### 2.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `@RequestParam` và `@RequestBody` khác nhau thế nào về cơ chế?**
`@RequestParam` lấy giá trị từ query string hoặc form field. Servlet container đã parse sẵn những thứ này thành một map tham số, Spring chỉ việc lấy ra và chuyển kiểu bằng `ConversionService`. `@RequestBody` thì đọc **toàn bộ body** qua một `HttpMessageConverter` được chọn theo `Content-Type`. Vì vậy `@RequestParam` không dính dáng gì tới Jackson, còn `@RequestBody` phụ thuộc vào converter và chỉ dùng được một lần trong một method (vì body chỉ đọc được một lần).

**Hỏi: Tham số không có annotation thì Spring làm gì?**
Nó rơi vào nhóm catch-all ở cuối danh sách resolver. Kiểu đơn giản (số, chuỗi, enum, ngày) được coi như `@RequestParam` không bắt buộc. Kiểu phức tạp được coi như `@ModelAttribute`, tức là Spring tạo object rồi gán field từ query hoặc form. Riêng các kiểu đặc biệt như `HttpServletRequest`, `Principal`, `UriComponentsBuilder`, `Locale` thì đã được các resolver nhận theo kiểu xử lý từ trước, nên không bao giờ tới catch-all.

**Hỏi: Muốn controller nhận `@CurrentTenant Tenant tenant` thì làm sao?**
Viết một `HandlerMethodArgumentResolver`. Trong `supportsParameter`, kiểm tra tham số có annotation `@CurrentTenant` không. Trong `resolveArgument`, đọc tenant từ header hoặc từ `TenantContext` mà một filter đã gắn trước đó. Cuối cùng đăng ký resolver trong `WebMvcConfigurer.addArgumentResolvers`. Lưu ý resolver này nằm ở nhóm "Custom arguments", sau các resolver có sẵn, nên chỉ dùng được cho annotation hoặc kiểu mà resolver có sẵn không nhận.

**Hỏi: 415 và 406 khác nhau thế nào?**
415 Unsupported Media Type xảy ra lúc **đọc** request: không converter nào đọc được định dạng trong `Content-Type` thành kiểu của tham số. 406 Not Acceptable xảy ra lúc **ghi** response: không converter nào tạo được định dạng nằm trong `Accept` của client. Nói gọn, 415 là vấn đề của thứ client gửi lên, 406 là vấn đề của thứ client đòi nhận về.

**Hỏi: Khi controller trả `ProblemDetail` mà client gửi `Accept: application/json`, response có content type gì?**
Câu trả lời là `application/problem+json`, và lý do khá tinh tế. Với kiểu `ProblemDetail`, converter Jackson chỉ khai báo **một** định dạng ghi được là `application/problem+json`. Nếu client gửi `Accept: */*` hoặc không gửi, phần giao là `application/problem+json`, không có gì đặc biệt. Nếu client gửi `Accept: application/json`, phần giao **rỗng**, và lẽ ra Spring phải ném 406. Nhưng mã nguồn ở bước C có một nhánh riêng với comment "For ProblemDetail, fall back on RFC 9457 format": khi body là `ProblemDetail`, Spring thử lại với `application/problem+json` và `application/problem+xml`, nên vẫn ghi được `application/problem+json`. Spring cố ý làm vậy để không biến một response báo lỗi thành một lỗi 406 khác. Đó là lý do test `ValidationTest` kiểm tra `contentType(APPLICATION_PROBLEM_JSON)`.

**Hỏi: Muốn bọc mọi response thành `{ "data": ..., "traceId": ... }` thì làm ở đâu?**
Dùng `ResponseBodyAdvice<Object>`. Method `supports` quyết định áp dụng cho controller nào, còn `beforeBodyWrite` nhận body cùng định dạng đã chọn và trả về object đã bọc. Có hai chỗ cần cẩn thận. Thứ nhất là controller trả `String`: lúc đó converter đã được chọn là converter `String`, nên nếu bạn trả về một object bọc thì sẽ lỗi `ClassCastException`. Thứ hai là `ProblemDetail`: thường không nên bọc, vì client mong nhận đúng định dạng chuẩn. Nhiều senior còn khuyên không bọc gì cả, vì HTTP status và header đã mang đủ metadata, bọc thêm chỉ làm client khó dùng các công cụ chuẩn.

### 2.6. Trả lời mẫu

**Bản 30 giây.** "Mỗi tham số của controller do một argument resolver tạo ra, Spring duyệt danh sách resolver theo thứ tự và lấy cái đầu tiên nhận. Với `@RequestBody`, Spring chọn `HttpMessageConverter` theo `Content-Type`; không converter nào đọc được thì trả 415. Khi ghi response, Spring lấy giao giữa những gì client chấp nhận trong `Accept` và những gì converter ghi được, chọn loại cụ thể nhất; giao rỗng thì 406. Trong Spring Boot, converter JSON đứng trước XML, nên client không đòi gì cụ thể thì nhận JSON."

**Bản 2 phút.** "Adapter của `@RequestMapping` giữ một danh sách argument resolver chia thành bốn nhóm. Đầu tiên là nhóm theo annotation như `@RequestParam`, `@PathVariable`, `@RequestBody`, `@RequestHeader`. Sau đó là nhóm theo kiểu như `HttpServletRequest`. Rồi tới custom resolver của mình. Cuối cùng là nhóm catch-all, coi kiểu đơn giản là `@RequestParam` và kiểu phức tạp là `@ModelAttribute`.

`@RequestBody` do một resolver riêng xử lý (tên là `RequestResponseBodyMethodProcessor`, nói thêm được thì là điểm cộng). Nó lấy `Content-Type`, lặp qua các converter, và cái đầu tiên đọc được kiểu đích sẽ thắng, thường là converter Jackson. Không ai nhận thì 415; nhận rồi nhưng parse lỗi thì 400.

Chiều ghi dùng content negotiation: Spring lấy danh sách client chấp nhận từ header `Accept`, danh sách server tạo được từ các converter, giao hai danh sách, sắp theo độ cụ thể và trọng số q, rồi chọn cái cụ thể đầu tiên. Giao rỗng thì 406.

Một sự cố tôi biết là một thư viện kéo `jackson-dataformat-xml` vào, và trình duyệt bắt đầu nhận XML, vì trình duyệt gửi `application/xml;q=0.9` còn JSON chỉ khớp qua `*/*`. Cách khóa lại là khai báo `produces = application/json`.

Ngoài ra còn hai điểm móc quanh converter là `RequestBodyAdvice` và `ResponseBodyAdvice`. Chúng chạy trước khi body được ghi, nên dùng để sửa response được, khác với `postHandle` vốn đã quá muộn."

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=ContentNegotiationTest` — cùng endpoint trả JSON hoặc XML theo `Accept`, `text/csv` thì 406. `-Dtest=ValidationTest` có ca 415 do sai `Content-Type` và 400 do JSON hỏng.

📖 Bản full: [Phần 1, mục 1.5 Content negotiation](../06-spring-web/01-spring-mvc-rest-api.md#phần-1-dispatcherservlet-và-luồng-xử-lý-request), [Phần 3: Controller, mapping và binding tham số](../06-spring-web/01-spring-mvc-rest-api.md#phần-3-controller-mapping-và-binding-tham-số), [Phần 8: Jackson](../06-spring-web/01-spring-mvc-rest-api.md#phần-8-jackson-cấu-hình-và-cạm-bẫy)

---

## 3. Validation: Valid vs Validated và exception tương ứng

**Interviewer muốn kiểm tra gì.** "`@Valid` và `@Validated` khác nhau thế nào?" là câu hỏi gần như bắt buộc. Câu trả lời thuộc lòng ("`@Validated` hỗ trợ group") chỉ đạt mức dùng được. Interviewer muốn nghe bạn chỉ ra validation **chạy ở đâu** (argument resolver, method validation tích hợp của Spring 6.1, hay AOP proxy), từ đó suy ra **exception nào** được ném và vì sao một lỗi validation có thể biến thành **500**.

### 3.1. Bài toán cụ thể

Sàn HOSE giao dịch theo lô 100 cổ phiếu. Request đặt lệnh `quantity = 150` phải bị từ chối với 400 và thông báo rõ ràng. Ba tình huống thật hay gặp trong team:

1. Một dev mới viết endpoint mới, khai báo đủ `@NotNull`, `@LotSize(100)` trên DTO nhưng quên `@Valid`. Lệnh 150 cổ phiếu lọt xuống sàn và bị sàn từ chối, đội vận hành phải xử lý tay.
2. Một service dùng chung có `@Validated` trên class và `@Max(100)` trên tham số `limit`. Client gửi `limit=500`, nhận **500 Internal Server Error** thay vì 400, và on-call bị gọi dậy lúc nửa đêm vì alert 5xx.
3. DTO có `List<OrderLine> lines`, `OrderLine` có `@Positive int quantity`, nhưng `quantity: -5` vẫn lọt.

Ba lỗi khác nhau, cùng một gốc: không biết validation được kích hoạt bởi cái gì và ở tầng nào.

### 3.2. Bên trong hoạt động thế nào — đi từng bước

Trong Spring MVC có **ba đường** khác nhau dẫn tới validation. Mỗi đường được kích hoạt bởi một thứ khác nhau, chạy ở một tầng khác nhau, và ném ra một loại exception khác nhau. Ba tình huống ở 3.1 ứng với ba chỗ người viết không biết mình đang đi đường nào. Ta đi lần lượt từng đường.

**Cần nhớ:** `@Valid`, `@Validated`, `ConstraintValidator` (để tự viết constraint), bộ ba `@NotNull` / `@NotEmpty` / `@NotBlank`, và ba exception ứng với ba đường: `MethodArgumentNotValidException`, `HandlerMethodValidationException`, `ConstraintViolationException`.

**Validation trong Spring dựa trên cái gì?** Spring không tự viết bộ validate. Nó dùng **Bean Validation** (tên chính thức hiện nay là Jakarta Validation), một **chuẩn** của Java định nghĩa các annotation như `@NotNull`, `@Size` và API để kiểm tra chúng. Thư viện **cài đặt** chuẩn đó, và cũng là thứ thực sự chạy, là **Hibernate Validator** (không liên quan tới Hibernate ORM ngoài cái tên). Quan hệ này giống JPA (chuẩn) và Hibernate ORM (cài đặt). Một chi tiết hay làm người mới mất nửa ngày: từ Spring Boot 2.3, `spring-boot-starter-web` **không** còn kéo theo Hibernate Validator. Bạn phải thêm `spring-boot-starter-validation`; thiếu nó thì `@Valid` không báo lỗi gì, chỉ đơn giản là không có validator nào chạy.

**Các constraint hay dùng nhất.** Interviewer rất hay hỏi "`@NotNull`, `@NotEmpty`, `@NotBlank` khác nhau thế nào", nên nhớ chính xác ba cái đầu tiên. **Có ba nhóm constraint chuẩn hay gặp:**

1. **Nhóm "có giá trị hay không":**
   - `@NotNull`: chỉ cấm `null`. Chuỗi rỗng `""` và list rỗng vẫn hợp lệ.
   - `@NotEmpty`: cấm `null` **và** rỗng. Áp dụng cho chuỗi, collection, map, mảng. Chuỗi `"   "` (toàn khoảng trắng) vẫn hợp lệ.
   - `@NotBlank`: chỉ dùng cho chuỗi; cấm `null`, rỗng **và** toàn khoảng trắng. Đây là lựa chọn đúng cho field kiểu tên, mã.
2. **Nhóm độ lớn và độ dài:** `@Size(min, max)` cho độ dài chuỗi hoặc số phần tử; `@Min`/`@Max` cho số nguyên; `@DecimalMin`/`@DecimalMax` và `@Digits(integer, fraction)` cho số thập phân như giá tiền; `@Positive`/`@PositiveOrZero`/`@Negative`.
3. **Nhóm định dạng và thời gian:** `@Pattern(regexp)`, `@Email`, `@Past`/`@Future`/`@PastOrPresent`.

Với ba giá trị cụ thể của field `symbol`, kết quả khác nhau như sau:

| Giá trị `symbol` | `@NotNull` | `@NotEmpty` | `@NotBlank` |
|---|---|---|---|
| `null` | trượt | trượt | trượt |
| `""` | qua | trượt | trượt |
| `"   "` | qua | qua | trượt |

DTO `PlaceOrderRequest` ở đầu file dùng ba nhóm trên: `@NotNull @Pattern` cho `symbol`, `@Positive` cho `quantity`, `@DecimalMin @Digits` cho `price`, cộng thêm một constraint tự viết là `@LotSize` (cách viết ở cuối đường 1). Mọi constraint chuẩn trừ nhóm 1 đều coi `null` là hợp lệ; vì vậy field bắt buộc luôn phải có thêm một annotation của nhóm 1.

Khai báo constraint trên DTO mới chỉ là mô tả. Câu hỏi thật sự là **ai kích hoạt việc kiểm tra**, và câu trả lời có ba đường.

**Đường 1: `@Valid @RequestBody`, cách phổ biến nhất.** Ở mục 2, ta đã thấy resolver của `@RequestBody` dùng Jackson để tạo object từ body. Validation chạy ngay sau đó, trong cùng resolver, theo thứ tự:

- Đọc body thành object (chính là bước B ở mục 2).
- Tạo một **binder** cho object vừa đọc. Binder là đối tượng giữ validator và gom lỗi vào một `BindingResult`.
- Quyết định **có validate hay không** bằng cách nhìn các annotation trên tham số, và chạy validator nếu có.
- Nếu có lỗi, ném `MethodArgumentNotValidException`, trừ khi controller tự xin nhận lỗi (giải thích ngay dưới).

Câu hỏi then chốt là bước thứ ba dựa vào đâu để quyết định. Spring nhận **bốn** kiểu annotation là tín hiệu "hãy validate": `@Validated` (kèm group nếu có), `@Valid` (group mặc định), một annotation tự viết có gắn `@Validated` bên trong, hoặc một annotation tự viết có tên bắt đầu bằng "Valid". Một **validation group** là một "nhãn" để chỉ chạy một phần constraint, ví dụ chỉ những constraint dành cho lúc tạo mới. Không có tín hiệu nào thì **không validator nào được gọi**, dù DTO đầy constraint. Đây là lời giải cho tình huống 1 ở 3.1, và là điểm khác với ASP.NET Core, nơi controller có `[ApiController]` tự validate mà không cần đánh dấu gì.

Còn "controller tự xin nhận lỗi" nghĩa là: nếu tham số **đứng ngay sau** có kiểu `BindingResult` hoặc `Errors`, Spring hiểu rằng controller muốn tự đọc lỗi, nên không ném exception mà vẫn gọi controller.

**Nếu muốn nhìn các bước này trong mã nguồn** (nguyên văn, Spring 6.2.19; để đối chiếu, không cần nhớ). Đầu tiên là resolver của `@RequestBody`:

```java
// org.springframework.web.servlet.mvc.method.annotation.RequestResponseBodyMethodProcessor#resolveArgument
parameter = parameter.nestedIfOptional();
Object arg = readWithMessageConverters(webRequest, parameter, parameter.getNestedGenericParameterType()); // đọc body

if (binderFactory != null) {
    String name = Conventions.getVariableNameForParameter(parameter);
    ResolvableType type = ResolvableType.forMethodParameter(parameter);
    WebDataBinder binder = binderFactory.createBinder(webRequest, arg, name, type);   // tạo binder
    if (arg != null) {
        validateIfApplicable(binder, parameter);                                     // có validate không?
        if (binder.getBindingResult().hasErrors() && isBindExceptionRequired(binder, parameter)) {
            throw new MethodArgumentNotValidException(parameter, binder.getBindingResult());
        }
    }
    ...
}
```

Rồi tới đoạn nhận ra bốn tín hiệu "hãy validate"; nó trả về mảng validation group, hoặc `null` nếu không phải tín hiệu:

```java
// org.springframework.validation.annotation.ValidationAnnotationUtils#determineValidationHints
if (ann instanceof Validated validated) {
    return validated.value();                              // @Validated(OnCreate.class) -> group
}
Class<? extends Annotation> annotationType = ann.annotationType();
if ("jakarta.validation.Valid".equals(annotationType.getName())) {
    return EMPTY_OBJECT_ARRAY;                             // @Valid -> group Default
}
Validated validatedAnn = AnnotationUtils.getAnnotation(ann, Validated.class);
if (validatedAnn != null) {
    return validatedAnn.value();                           // annotation có meta @Validated
}
if (annotationType.getSimpleName().startsWith("Valid")) {
    return convertValidationHints(AnnotationUtils.getValue(ann));   // annotation tự viết tên bắt đầu "Valid"
}
return null;                                               // KHÔNG có gì -> không validate
```

> 📎 **Để tra mã nguồn (không cần thuộc):** binder là `WebDataBinder`; bước "có validate không" là `validateIfApplicable` → `ValidationAnnotationUtils.determineValidationHints`; bước "controller có tự xin nhận lỗi không" là `isBindExceptionRequired`.

**Thử với một request sai.** Gửi body `{"symbol":"fpt","side":"BUY","quantity":150,"price":120000}` (lệnh curl số 5 trong README của examples). Body này có hai lỗi: symbol viết thường, và 150 không phải bội số của lô 100. Từng bước diễn ra như sau:

| Bước | Thành phần | Trạng thái | Giải thích |
|---|---|---|---|
| 1 | Jackson | `PlaceOrderRequest[symbol=fpt, side=BUY, quantity=150, price=120000]` | Parse thành công: JSON hợp lệ, enum `BUY` tồn tại. |
| 2 | Kiểm tra annotation trên tham số | group Default | Có `@Valid` nên validate. |
| 3 | Hibernate Validator duyệt **mọi** constraint | `symbol`: `@NotNull` qua, `@Pattern("^[A-Z]{3}$")` **trượt**; `quantity`: `@NotNull`, `@Positive` qua, `@LotSize(100)` **trượt** vì `150 % 100 = 50`; `price` qua | Bean Validation không dừng ở lỗi đầu tiên; test `nhieuLoi_traVeTatCaFieldLoiMotLan` gửi body có 4 lỗi và nhận đủ 4. |
| 4 | `BindingResult` | 2 `FieldError` | Thứ tự lỗi không được đảm bảo (validator gom vào `Set`). |
| 5 | Controller có tự xin nhận lỗi không? | Không (tham số sau là `String idemKey`, không phải `BindingResult`) | Ném `MethodArgumentNotValidException`. Method `place` không bao giờ chạy (trong trace không có dòng `CONTROLLER`). |
| 6 | `GlobalExceptionHandler.handleMethodArgumentNotValid` | 400 `application/problem+json` | Exception chuẩn của Spring 6 mang sẵn `ProblemDetail` (`detail = "Invalid request content."`); handler thêm `title` và danh sách `errors`. |

Hai điều đáng nhớ từ bảng: Bean Validation kiểm **mọi** constraint rồi mới trả kết quả, nên client nhận đủ danh sách lỗi trong một lần; và method controller không hề được gọi khi body sai. Response client nhận được:

```json
{
  "type": "about:blank",
  "title": "Validation failed",
  "status": 400,
  "detail": "Invalid request content.",
  "instance": "/api/v1/orders",
  "errors": [
    { "field": "symbol",   "message": "symbol phải gồm 3 chữ cái in hoa" },
    { "field": "quantity", "message": "khối lượng phải là bội số của lô 100" }
  ]
}
```

**Tự viết constraint như `@LotSize` thế nào?** Một custom constraint chỉ gồm hai mảnh: một annotation khai báo constraint, và một class `ConstraintValidator` chứa logic kiểm tra. Annotation trỏ tới validator qua `@Constraint(validatedBy = ...)`. Code dưới rút gọn từ `06-spring-web/examples/src/main/java/com/tutorial/web/validation/`:

```java
@Constraint(validatedBy = LotSizeValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface LotSize {
    int value();
    String message() default "khối lượng phải là bội số của lô {value}";
    Class<?>[] groups() default {};                       // message/groups/payload là bắt buộc theo chuẩn
    Class<? extends Payload>[] payload() default {};
}

public class LotSizeValidator implements ConstraintValidator<LotSize, Integer> {
    private int lot;
    @Override public void initialize(LotSize a) { this.lot = a.value(); }
    @Override public boolean isValid(Integer value, ConstraintValidatorContext ctx) {
        return value == null || value % lot == 0;         // null hợp lệ: "bắt buộc" là việc của @NotNull
    }
}
```

Chú ý validator coi `null` là hợp lệ. Đây là quy ước của Bean Validation: mỗi constraint chỉ kiểm một việc, còn "bắt buộc phải có" là việc của `@NotNull`. Nhờ vậy, nếu thiếu `quantity`, client chỉ nhận một lỗi "must not be null" thay vì hai lỗi trùng ý.

**Đường 2: method validation tích hợp sẵn trong Spring MVC (từ Spring 6.1).** Đường 1 chỉ áp dụng khi có một object để `@Valid`. Nhưng có khi constraint được đặt **thẳng** lên tham số controller, ví dụ `search(@RequestParam @Max(100) int size)`. Ở đây không có object nào để đánh dấu `@Valid`. Từ Spring 6.1, lúc khởi động, với mỗi method controller Spring kiểm tra xem method đó có cần "method validation" không. Điều kiện gồm ba ý: Bean Validation có trên classpath, controller **không** có `@Validated` trên class, và có ít nhất một tham số mang constraint (như `@Max`, `@NotBlank`).

Khi đã được đánh dấu, mỗi request adapter sẽ validate toàn bộ tham số trước khi gọi method, và nếu có lỗi thì ném `HandlerMethodValidationException`. `ResponseEntityExceptionHandler` đã xử lý sẵn exception này thành 400.

Có một chi tiết tinh tế dễ gây bất ngờ. Khi method validation được bật cho một method, Spring **tắt** validator ở đường 1 cho các tham số `@Valid` của chính method đó. Mục đích là để mọi lỗi, kể cả lỗi của `@Valid @RequestBody`, được gom vào **một** `HandlerMethodValidationException` duy nhất. Hệ quả: cùng một DTO sai, endpoint nào có thêm `@Max` trên một `@RequestParam` sẽ ném exception **khác** với endpoint không có. Handler lỗi của bạn phải xử lý được cả hai loại.

Để ý thêm ý thứ hai trong điều kiện: nếu controller có `@Validated` trên class, Spring **nhường** việc validate cho đường 3.

**Nếu muốn nhìn điều kiện trong mã nguồn** (rút gọn; để đối chiếu, không cần nhớ):

```java
// HandlerMethod.MethodValidationInitializer#checkArguments (rút gọn)
if (BEAN_VALIDATION_PRESENT && AnnotationUtils.findAnnotation(beanType, Validated.class) == null) { // class KHÔNG có @Validated
    for (MethodParameter param : parameters) {
        MergedAnnotations merged = MergedAnnotations.from(param.getParameterAnnotations());
        if (merged.stream().anyMatch(CONSTRAINT_PREDICATE)) {   // có @Max, @NotBlank... trên tham số
            return true;
        }
        ...
    }
}
return false;
```

> 📎 **Để tra mã nguồn (không cần thuộc):** điều kiện nằm ở `HandlerMethod.MethodValidationInitializer#checkArguments`; validate mỗi request do `RequestMappingHandlerAdapter` làm; việc tắt validator của đường 1 là `DefaultDataBinderFactory` gọi `binder.setExcludedValidators(...)`.

**Đường 3: `@Validated` trên class, chạy qua AOP proxy.** Spring Boot tự đăng ký một `BeanPostProcessor` chuyên việc này. Bean nào có `@Validated` trên class sẽ được bọc trong một proxy có gắn interceptor validate. Proxy là một object đứng chắn trước bean thật: mỗi lời gọi method **đi qua proxy** sẽ được validate tham số (và cả giá trị trả về) trước khi tới bean thật. Lỗi thì proxy ném `jakarta.validation.ConstraintViolationException`. Đây là cùng cơ chế proxy mà `@Transactional` dùng.

```java
@Service
@Validated
public class OrderQueryService {
    public List<Order> recent(@Min(1) @Max(100) int limit) { ... }
}
// orderQueryService.recent(500) qua proxy ->
// ConstraintViolationException: recent.limit: must be less than or equal to 100
```

Vấn đề nằm ở chỗ Spring MVC **không có** handler mặc định nào cho `ConstraintViolationException`. Đây là exception của chuẩn Jakarta, không phải của Spring, và nó không implement interface `ErrorResponse` (interface mà các exception web của Spring dùng để tự mô tả status code). Vì vậy bộ xử lý lỗi mặc định của Spring không biết phải trả status gì. Nếu bạn không viết `@ExceptionHandler` riêng cho nó, exception rơi xuống trang `/error` của Boot hoặc vào handler dự phòng `@ExceptionHandler(Exception.class)` của bạn, và client nhận **500**. Đó chính là tình huống 2.

> 📎 **Để tra mã nguồn (không cần thuộc):** BPP bọc proxy là `MethodValidationPostProcessor`, interceptor trong proxy là `MethodValidationInterceptor` (tên này hay hiện trong stack trace, xem 3.4); bộ xử lý lỗi mặc định là `DefaultHandlerExceptionResolver`.

Bảng dưới tổng hợp ba đường và các lỗi khác có thể xảy ra trước cả khi validate:

| Tình huống | Ai validate | Exception | Mặc định |
|---|---|---|---|
| `@Valid @RequestBody` (method không có constraint trực tiếp trên tham số) | Argument resolver + binder | `MethodArgumentNotValidException` | 400 |
| `@Valid @ModelAttribute` | Argument resolver | `MethodArgumentNotValidException` (kế thừa `BindException`) | 400 |
| Constraint trực tiếp trên tham số controller, Spring 6.1+ | Method validation của MVC | `HandlerMethodValidationException` | 400 |
| `@Validated` trên class (service, hoặc controller) | AOP proxy | `ConstraintViolationException` | **500 nếu không có handler** |
| JSON hỏng, enum không tồn tại (`"side":"HOLD"`) | Jackson | `HttpMessageNotReadableException` | 400 |
| `/orders/abc` cho `long id` | Bộ chuyển kiểu (`ConversionService`) | `MethodArgumentTypeMismatchException` | 400 |

**Vậy rốt cuộc `@Valid` và `@Validated` khác nhau ở đâu?** Cả hai đều bật được validation cho tham số controller. Khác biệt nằm ở ba việc mà chỉ một trong hai làm được:

| | `@Valid` (`jakarta.validation`) | `@Validated` (`org.springframework.validation.annotation`) |
|---|---|---|
| Kích hoạt validate tham số controller | Có | Có |
| Validation group | Không | Có: `@Validated(OnCreate.class)` |
| Cascading vào object lồng nhau (đặt trên field, phần tử list) | **Có**: `List<@Valid OrderLine> lines` | Không dùng cho việc này |
| Đặt trên class để bật method validation qua AOP | Không | **Có** |

Tình huống 3 ở 3.1 được giải thích bởi hàng "cascading". **Cascading** nghĩa là validator đi sâu vào bên trong object lồng nhau để kiểm cả constraint của nó. Hibernate Validator chỉ làm điều này khi field (hoặc phần tử list) được đánh dấu `@Valid`; nếu không, nó coi `OrderLine` như một giá trị bình thường và không nhìn vào bên trong. Cách sửa là `@NotEmpty List<@Valid OrderLine> lines`.

### 3.3. Vì sao thiết kế như vậy — trade-off

**Vì sao Spring bắt bạn ghi `@Valid` thay vì tự validate mọi `@RequestBody`?** Có hai lý do. Thứ nhất, validation tốn chi phí (dùng reflection, duyệt cả cây object) mà không phải body nào cũng cần. Thứ hai, quan trọng hơn, Spring cho bạn chọn **group** qua `@Validated(OnCreate.class)`, và điều đó chỉ làm được khi việc bật validation là tường minh. Cái giá là quên `@Valid` thì không có cảnh báo nào cả. ASP.NET Core chọn hướng ngược lại (tự validate khi có `[ApiController]`), an toàn hơn cho người mới.

**Vì sao `ConstraintViolationException` từ service mặc định ra 500?** Không phải Spring quên xử lý. Một service có thể được gọi từ nhiều nơi: scheduled job, Kafka listener, controller khác. Khi tham số truyền vào service sai, thường đó là **lỗi lập trình** của chính code gọi nó trong hệ thống, và 500 đúng nghĩa "server có bug". Chỉ bạn mới biết trong ngữ cảnh một request HTTP, lỗi đó nên là 400. Vì vậy nếu muốn 400, bạn phải tự viết `@ExceptionHandler(ConstraintViolationException.class)`. Nhưng nên cân nhắc cách chia việc: validate input ở **biên** (controller, DTO) là chính, còn method validation ở service chỉ là lưới an toàn.

**Vì sao method validation ở service phải dùng AOP proxy?** Vì Spring không sửa bytecode class của bạn, nên cách duy nhất để chèn logic trước một lời gọi method là đặt một proxy đứng chắn phía trước. Hệ quả giống hệt `@Transactional`: nếu trong cùng class bạn gọi `this.recent(500)`, lời gọi đó đi thẳng tới object thật, **không** qua proxy, nên không được validate.

**Vì sao Spring 6.1 thêm method validation riêng cho controller?** Trước 6.1, muốn validate `@RequestParam @Max(100)` thì phải đặt `@Validated` lên controller, tức là bọc controller bằng AOP proxy. Exception nhận được khi đó là `ConstraintViolationException`, không cho biết tham số sai là query param hay header, và mặc định ra 500. Cơ chế mới chạy ngay trong adapter, nơi biết rõ từng tham số là `@RequestParam` hay `@PathVariable`, nên lỗi mang đủ ngữ cảnh HTTP và mặc định là 400. Đổi lại là sự phức tạp đã nói ở trên: cùng một DTO có thể sinh ra hai loại exception khác nhau.

### 3.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: 500 cho lỗi lẽ ra là 400.**
- Triệu chứng: alert 5xx tăng; log có `jakarta.validation.ConstraintViolationException: recent.limit: must be less than or equal to 100`.
- Chẩn đoán: nếu stack trace có `MethodValidationInterceptor.invoke` và `CglibAopProxy`, lỗi đến từ đường 3 (validation qua proxy).
- Sửa: thêm `@ExceptionHandler` trả 400 kèm danh sách lỗi (lấy `propertyPath` và `message` của từng violation). Đồng thời xem lại có nên chuyển việc validate lên controller thay vì để ở service. Nếu controller có `@Validated` trên class chỉ để validate `@RequestParam`, hãy bỏ nó đi để dùng method validation tích hợp của Spring 6.1+, vốn trả 400 sẵn.

**Sự cố 2: object lồng nhau không được validate.**
- Triệu chứng: `quantity: -5` trong một phần tử của `lines` lọt vào DB, không có exception nào.
- Chẩn đoán: viết unit test gọi thẳng `Validator.validate(dto)` với DTO đó. Nếu không ra violation nào, nghĩa là thiếu `@Valid` để cascading.
- Sửa: dùng `List<@Valid OrderLine>`, hoặc đặt `@Valid` trên field object lồng nhau.

**Sự cố 3: validator "email chưa tồn tại" vẫn để lọt bản ghi trùng.**
- Triệu chứng: DB có hai user cùng email, dù DTO có `@UniqueEmail` và validator của nó gọi repository để kiểm tra.
- Nguyên nhân: "kiểm tra rồi mới insert" là một race condition kiểu **check-then-act**. Hai request chạy song song, cả hai cùng kiểm tra thấy "chưa có", rồi cả hai cùng insert.
- Sửa: để unique constraint ở DB làm nguồn sự thật, và bắt `DataIntegrityViolationException` để trả 409. Validator chỉ còn vai trò trả thông báo lỗi đẹp và sớm cho trường hợp thông thường.

### 3.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Validation group dùng thế nào, có bẫy gì?**
Cách dùng: khai báo các interface rỗng làm "nhãn" như `OnCreate`, `OnUpdate`, gắn `groups = OnCreate.class` cho những constraint chỉ áp dụng lúc tạo mới, rồi viết `@Validated(OnCreate.class) @RequestBody` ở controller. Bẫy nằm ở chỗ: khi bạn chỉ định một group, những constraint **không khai báo group** nào (mặc định thuộc group `Default`) sẽ **không chạy**. Muốn chúng vẫn chạy thì interface group phải kế thừa `jakarta.validation.groups.Default`. Vì quá dễ sai, nhiều team bỏ hẳn group và dùng hai DTO riêng cho create và update.

Đoạn code dưới cho thấy cả cách dùng lẫn cái bẫy. Lúc tạo mới, `id` phải rỗng; lúc cập nhật, `id` bắt buộc; còn `symbol` thì lúc nào cũng phải đúng định dạng:

```java
public interface OnCreate extends Default {}   // kế thừa Default: constraint không ghi group vẫn chạy
public interface OnUpdate extends Default {}

public record OrderDto(
        @Null(groups = OnCreate.class) @NotNull(groups = OnUpdate.class) Long id,
        @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String symbol) {}   // không ghi group -> thuộc Default

@PostMapping
public Order create(@Validated(OnCreate.class) @RequestBody OrderDto dto) { ... }

@PutMapping("/{id}")
public Order update(@PathVariable long id, @Validated(OnUpdate.class) @RequestBody OrderDto dto) { ... }
```

Đi qua một request: `POST` với `{"id": 5, "symbol": "fpt"}` chạy group `OnCreate`, nên `@Null` trên `id` trượt; và vì `OnCreate` kế thừa `Default`, `@Pattern` trên `symbol` cũng chạy và trượt, client nhận hai lỗi. Nếu xóa `extends Default` khỏi `OnCreate`, cùng request đó chỉ còn một lỗi ở `id`, còn `symbol = "fpt"` lọt qua mà không ai báo.

**Hỏi: Muốn controller tự xử lý lỗi validation thay vì ném exception?**
Khai báo một tham số `BindingResult` đứng **ngay sau** tham số `@Valid`, ví dụ `place(@Valid @RequestBody PlaceOrderRequest req, BindingResult br)`. Khi đó Spring thấy tham số kế tiếp là kiểu `Errors` (`BindingResult` kế thừa nó), nên không ném exception. Controller được gọi bình thường và tự đọc lỗi qua `br.getFieldErrors()`. Cách này ít dùng với REST, vì xử lý tập trung trong advice gọn hơn nhiều.

**Hỏi: Kiểm tra liên quan nhiều field (`startDate < endDate`) thì sao?**
Viết một constraint đặt trên class (`@Target(TYPE)`), để validator nhận cả object và so sánh được các field với nhau. Mặc định lỗi được gắn vào cả object chứ không gắn vào field nào. Nếu muốn client hiển thị lỗi ngay cạnh ô `endDate`, trong validator hãy tắt lỗi mặc định bằng `ctx.disableDefaultConstraintViolation()`, rồi tạo lỗi mới gắn vào field đó bằng `ctx.buildConstraintViolationWithTemplate(...).addPropertyNode("endDate").addConstraintViolation()`.

**Hỏi: `ConstraintValidator` có inject bean được không?**
Được. Spring tạo validator thông qua factory của chính container, nên constructor injection hoạt động bình thường. Nhưng như sự cố 3 đã cho thấy, validator gọi DB không thay được ràng buộc ở DB, và còn làm validation chậm đi vì mỗi request tốn thêm một query.

**Hỏi: Endpoint có `@Valid @RequestBody` và thêm `@RequestParam @Max(10) int priority`. Body sai thì exception gì?**
`HandlerMethodValidationException`, không phải `MethodArgumentNotValidException` như nhiều người đoán. Vì có constraint đặt thẳng trên tham số `priority`, method validation được bật cho cả method. Khi đó validator ở đường 1 bị tắt cho tham số `@Valid`, và lỗi của body cũng được gom vào `HandlerMethodValidationException`. Advice phải xử lý cả hai loại exception. Nếu client dựa vào cấu trúc `errors[].field` thì bạn phải map cả hai về cùng một định dạng.

**Hỏi: Validate ở controller hay ở domain?**
Cả hai, nhưng mỗi nơi một việc. Ở biên (DTO cộng `@Valid`) kiểm định dạng và các ràng buộc đơn giản: nhanh, và trả lỗi rõ ràng cho client. Các bất biến nghiệp vụ, như tài khoản đủ tiền hay lệnh còn ở trạng thái NEW, nằm trong domain hoặc service, được kiểm bằng code và ném exception nghiệp vụ, rồi map sang 409 hoặc 422. Đừng dồn logic nghiệp vụ vào annotation.

### 3.6. Trả lời mẫu

**Bản 30 giây.** "`@Valid` là annotation chuẩn của Jakarta, dùng để bật validation và để đi sâu vào object lồng nhau. `@Validated` là của Spring, hỗ trợ validation group, và khi đặt trên class thì bật method validation qua AOP proxy. Lỗi ở `@RequestBody` ném `MethodArgumentNotValidException`, ra 400. Constraint đặt thẳng trên tham số controller, từ Spring 6.1, ném `HandlerMethodValidationException`, cũng 400. Còn lỗi ở một service có `@Validated` thì ném `ConstraintViolationException`, và sẽ thành 500 nếu tôi không tự viết handler."

**Bản 2 phút.** "Validation trong Spring MVC có thể chạy ở ba chỗ.

Chỗ phổ biến nhất là trong argument resolver. Sau khi Jackson đọc body, resolver của `@RequestBody` tạo một binder và kiểm tra tham số có `@Valid` hay `@Validated` không. Không có thì không validate gì cả, khác với `[ApiController]` của .NET. Có lỗi thì nó ném `MethodArgumentNotValidException`, controller không chạy, và `ResponseEntityExceptionHandler` biến exception đó thành 400 dạng `ProblemDetail`.

Chỗ thứ hai, từ Spring 6.1, là method validation tích hợp trong MVC, bật lên khi có constraint đặt thẳng trên tham số, như `@Max` trên `@RequestParam`. Khi đó mọi lỗi của method, kể cả lỗi của `@RequestBody`, được gom vào `HandlerMethodValidationException`.

Chỗ thứ ba là `@Validated` đặt trên class. Spring bọc bean bằng một AOP proxy validate tham số, và lỗi là `ConstraintViolationException`. Spring không tự map exception này thành 400, vì với service thì tham số sai thường là lỗi lập trình. Nên trong ngữ cảnh HTTP tôi tự thêm handler trả 400.

Vài điều cần nhớ thêm: phải có `@Valid` trên field hoặc phần tử list thì validator mới đi vào object lồng nhau; chỉ định group thì các constraint thuộc group `Default` bị bỏ qua nếu group không kế thừa `Default`; custom constraint nên coi null là hợp lệ. Và validator kiểm tra trùng bằng repository không thay được unique constraint của DB."

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=ValidationTest` — custom constraint "bội số lô 100", nhiều lỗi trả về một lần, 400 do JSON hỏng, enum không tồn tại, 415 do sai `Content-Type`. Thí nghiệm: bỏ `@Valid` trong `OrderController#place`, lệnh 150 cổ phiếu được 201.

📖 Bản full: [Phần 5: Bean Validation](../06-spring-web/01-spring-mvc-rest-api.md#phần-5-bean-validation)

---

## 4. Xử lý exception: chuỗi HandlerExceptionResolver và ProblemDetail

**Interviewer muốn kiểm tra gì.** "Bạn xử lý exception toàn cục thế nào?" Ai cũng nói `@RestControllerAdvice`. Câu đào sâu là: advice được gọi bởi ai, theo thứ tự nào, chọn handler nào khi nhiều handler cùng khớp, `ProblemDetail` là gì, và **những lỗi nào không bao giờ tới advice**. Người từng làm production sẽ kể về 401 từ Spring Security có body khác format, hoặc lỗi khi response đã commit.

### 4.1. Bài toán cụ thể

Hệ thống có 6 microservice, mỗi team trả lỗi một kiểu: `{"error": "..."}`, `{"message": "..."}`, `{"code": 1001, "msg": "..."}`, có service lọt nguyên stack trace kèm câu `DB password=...`. Mobile app phải viết sáu bộ parse lỗi. Mục tiêu:
- Mọi lỗi của mọi endpoint có **cùng một định dạng chuẩn**.
- Code nghiệp vụ chỉ `throw new OrderNotFoundException(id)`, không tự dựng response.
- Lỗi không lường trước không lộ chi tiết nội bộ.
- Kể cả lỗi xác thực (token hết hạn) cũng cùng định dạng.

### 4.2. Bên trong hoạt động thế nào — đi từng bước

Ở mục 1 ta đã biết exception từ controller không bay ra ngay mà được cất lại rồi xử lý tập trung ở bước 6. Mục này đi tiếp từ chỗ đó: ai thực sự xử lý exception, theo thứ tự nào, và vì sao một số lỗi không bao giờ tới được advice của bạn.

Trong phần này, **resolver** là viết tắt của `HandlerExceptionResolver`: một object nhận exception và quyết định response lỗi. Spring có một danh sách resolver và hỏi lần lượt, giống cách nó hỏi danh sách `HandlerMapping`.

**Cần nhớ:** `HandlerExceptionResolver` (chuỗi xử lý lỗi), `@ExceptionHandler` + `@RestControllerAdvice`, `@ResponseStatus` / `ResponseStatusException`, `ResponseEntityExceptionHandler`, `ProblemDetail` (RFC 9457), và cặp `AuthenticationEntryPoint` / `AccessDeniedHandler` của Security.

**Trước khi vào cơ chế: Spring MVC cho bạn những cách nào để biến exception thành response lỗi?** Câu "có mấy cách xử lý exception trong Spring" là câu hỏi mở đầu rất hay gặp, và mỗi cách trong danh sách dưới ứng với một mắt xích của chuỗi resolver sẽ phân tích ngay sau. **Có năm cách, từ hẹp tới rộng:**

1. **`@ExceptionHandler` đặt trong chính controller**: chỉ bắt exception của controller đó.

   ```java
   @RestController
   class OrderController {
       @ExceptionHandler(OrderNotFoundException.class)
       ProblemDetail notFound(OrderNotFoundException ex) {
           return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
       }
   }
   ```

2. **`@ExceptionHandler` đặt trong một `@RestControllerAdvice`**: bắt exception của mọi controller (hoặc một nhóm, nếu giới hạn bằng `basePackages`). Đây là cách chuẩn trong dự án thật; `@RestControllerAdvice` chính là `@ControllerAdvice` cộng `@ResponseBody`. Code đầy đủ ở ngay dưới danh sách này.
3. **`@ResponseStatus` đặt trên class exception**: exception tự mang status code, không cần handler nào.

   ```java
   @ResponseStatus(HttpStatus.NOT_FOUND)
   public class OrderNotFoundException extends RuntimeException { ... }
   ```

   Lưu ý: nếu advice có handler dự phòng `@ExceptionHandler(Exception.class)`, handler đó khớp với cả exception này và chạy **trước** (vì resolver `@ExceptionHandler` đứng trước resolver `@ResponseStatus`, phân tích ngay dưới), nên `@ResponseStatus` bị bỏ qua và client nhận 500.

4. **Ném `ResponseStatusException` hoặc `ErrorResponseException`** ngay tại chỗ, không cần tạo class exception riêng: `throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order 42 does not exist")`.
5. **Tự viết một `HandlerExceptionResolver`** và đăng ký nó vào chuỗi. Rất hiếm khi cần, vì bốn cách trên đều được xây sẵn trên chính cơ chế này.

Ngoài năm cách trên còn một lưới an toàn nằm **ngoài** Spring MVC: trang `/error` của Spring Boot (`BasicErrorController`), nơi nhận những exception không ai xử lý. Phần cuối của 4.2 giải thích khi nào exception rơi xuống đó.

**Advice thật của module examples trông thế nào?** Đây là cách 2 ở dạng đầy đủ, rút gọn từ `06-spring-web/examples/src/main/java/com/tutorial/web/error/GlobalExceptionHandler.java`. Đọc nó trước sẽ giúp các bảng trace phía dưới dễ theo hơn:

```java
@RestControllerAdvice                                    // = @ControllerAdvice + @ResponseBody
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {  // có sẵn handler cho exception chuẩn của MVC

    @ExceptionHandler(OrderNotFoundException.class)       // exception nghiệp vụ -> 404
    public ProblemDetail handleNotFound(OrderNotFoundException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, ex.getMessage());
        pd.setTitle("Order not found");
        pd.setType(URI.create("https://api.example.com/problems/order-not-found"));
        pd.setProperty("orderId", ex.getOrderId());      // field mở rộng; "instance" Spring tự điền
        return pd;
    }

    @ExceptionHandler(OrderStateException.class)         // hủy lệnh đã hủy -> 409
    public ProblemDetail handleConflict(OrderStateException ex) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, ex.getMessage());
    }

    @Override                                            // tùy biến lỗi @Valid @RequestBody: thêm danh sách field lỗi
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
            HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail pd = ex.getBody();                 // exception chuẩn của Spring 6 mang sẵn ProblemDetail
        pd.setTitle("Validation failed");
        pd.setProperty("errors", ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> Map.of("field", fe.getField(), "message", String.valueOf(fe.getDefaultMessage())))
                .toList());
        return ResponseEntity.status(status).headers(headers).body(pd);
    }

    @ExceptionHandler(Exception.class)                   // lưới an toàn: log đủ ở server, client chỉ thấy câu chung
    public ProblemDetail handleUnknown(Exception ex) {
        log.error("Unhandled error", ex);
        return ProblemDetail.forStatusAndDetail(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected error");
    }
}
```

Đọc từ trên xuống, class này làm bốn việc. Hai handler đầu map exception nghiệp vụ sang 404 và 409, trả `ProblemDetail` nên body có định dạng chuẩn. Method override `handleMethodArgumentNotValid` không phải `@ExceptionHandler` mới mà là điểm mở rộng của lớp cha `ResponseEntityExceptionHandler`: lớp cha đã có sẵn handler cho khoảng hai chục exception chuẩn của MVC (JSON hỏng, sai method, sai content type...), và bạn chỉ override cái nào muốn đổi body. Handler cuối cùng bắt `Exception` làm lưới an toàn, và cố ý **không** đưa `ex.getMessage()` cho client. Câu hỏi còn lại là: khi `OrderNotFoundException` bay ra, ai gọi method nào trong class này, và vì sao `handleNotFound` thắng `handleUnknown` dù cả hai đều khớp. Phần dưới trả lời đúng câu đó.

**Spring hỏi các resolver thế nào?** Duyệt lần lượt, mỗi resolver trả lời theo một trong ba kiểu:

- **"Tôi không xử lý"** (trả `null`): Spring hỏi resolver tiếp theo.
- **"Tôi đã ghi response xong, không cần vẽ view"** (trả một kết quả rỗng): đây là trường hợp của REST API. Spring dừng vòng lặp và không render gì.
- **Không resolver nào nhận**: exception bị ném ra khỏi `DispatcherServlet`. Lúc đó Tomcat tiếp quản và chuyển tới trang `/error` (xem sơ đồ ở cuối 4.2).

Trước khi hỏi, nếu response chưa commit thì Spring xóa phần đã ghi dở và bỏ `Content-Type` đã đặt (vì response lỗi có thể cần content type khác response thành công).

**Danh sách resolver trong app Boot, theo thứ tự:**

0. Đầu tiên là một resolver của Boot chỉ **ghi lại** exception vào request attribute (để trang `/error` dùng nếu cần), rồi báo "tôi không xử lý".
1. Sau đó là một resolver **composite**, tức một resolver bọc ba resolver con bên trong. Thứ tự ba resolver con quyết định ai được ưu tiên:
   1. **Resolver `@ExceptionHandler`**: tìm và gọi các method `@ExceptionHandler` của bạn. Nó đứng đầu vì linh hoạt nhất.
   2. **Resolver `@ResponseStatus`**: xử lý exception có gắn `@ResponseStatus` hoặc là `ResponseStatusException`, tức những exception tự mang sẵn status code.
   3. **Resolver mặc định**: lưới an toàn, biết các exception hạ tầng của Spring MVC và gán status đúng, ví dụ sai HTTP method thành 405, sai `Content-Type` thành 415.

Vì resolver `@ExceptionHandler` chạy trước resolver mặc định, một `@ExceptionHandler(Exception.class)` quá rộng có thể "nuốt" cả các exception hạ tầng trước khi resolver mặc định kịp gán status đúng. Mục 4.3 sẽ quay lại chuyện này.

**Resolver `@ExceptionHandler` chọn handler thế nào?** Hai luật:

- **Trong chính controller trước, rồi mới tới các `@ControllerAdvice`.** Tìm thấy trong controller đang xử lý request là dùng luôn. Không thấy thì duyệt các advice: với mỗi advice, Spring kiểm tra advice đó có áp dụng cho controller này không (qua các thuộc tính `basePackages`, `assignableTypes`, `annotations` trên `@ControllerAdvice`), rồi mới tìm handler khớp bên trong. Advice đầu tiên có handler khớp sẽ thắng.
- **Trong một nơi, handler "gần nhất" thắng.** "Khoảng cách kế thừa" là số bậc từ exception thật đi lên tới kiểu mà handler khai báo. Handler nào khai báo kiểu gần với exception thật nhất sẽ được chọn, vì nó cụ thể nhất.

**Theo dõi một lỗi 404 từ đầu tới cuối.** Request là `GET /api/v1/orders/424242`. Controller gọi `service.find(424242)`, và service ném `OrderNotFoundException("Order 424242 does not exist")`. Từng bước diễn ra như sau:

| Bước | Spring đang làm gì | Chuyện gì xảy ra |
|---|---|---|
| 1 | Method điều phối bắt exception | Exception được cất lại, `postHandle` bị bỏ qua (mục 1). |
| 2 | Chuẩn bị xử lý lỗi | Response chưa commit nên Spring xóa phần đã ghi dở và bỏ `Content-Type` đã đặt. |
| 3 | Resolver 0 (của Boot) | Chỉ **lưu** exception vào request attribute, rồi báo "không xử lý". |
| 4 | Resolver `@ExceptionHandler` | Tìm trong `OrderController` trước, không có thì duyệt các `@ControllerAdvice`. Trong `GlobalExceptionHandler` có `handleNotFound(OrderNotFoundException)` và `handleUnknown(Exception)`. Khoảng cách kế thừa: `OrderNotFoundException` là 0, `Exception` là 2 (qua `RuntimeException`), nên `handleNotFound` thắng. |
| 5 | Gọi `handleNotFound` | Trả `ProblemDetail` status 404; Spring tự điền `instance` = path request. Converter Jackson ghi `application/problem+json`. Resolver báo "đã ghi xong". |
| 6 | Xử lý kết quả | Kết quả rỗng nên không render view. |
| 7 | `afterCompletion` | Interceptor nhận `ex = null` như đã phân tích ở mục 1. |

**Nếu muốn nhìn các luật trên trong mã nguồn** (rút gọn; để đối chiếu, không cần nhớ). Vòng lặp hỏi các resolver và ba kết cục:

```java
// DispatcherServlet#processHandlerException (nguyên văn phần chính)
// Check registered HandlerExceptionResolvers...
ModelAndView exMv = null;
if (this.handlerExceptionResolvers != null) {
    for (HandlerExceptionResolver resolver : this.handlerExceptionResolvers) {
        exMv = resolver.resolveException(request, response, handler, ex);
        if (exMv != null) {
            break;                          // có người nhận -> dừng
        }
    }
}
if (exMv != null) {
    if (exMv.isEmpty()) {                   // "đã ghi response xong" (REST)
        request.setAttribute(EXCEPTION_ATTRIBUTE, ex);
        return null;
    }
    ...
    return exMv;
}
throw ex;      // không ai xử lý -> exception thoát khỏi DispatcherServlet
```

Thứ tự ba resolver con trong composite:

```java
// WebMvcConfigurationSupport#addDefaultHandlerExceptionResolvers (rút gọn)
ExceptionHandlerExceptionResolver exceptionHandlerResolver = createExceptionHandlerExceptionResolver();
...
exceptionResolvers.add(exceptionHandlerResolver);              // 1. @ExceptionHandler (controller, @ControllerAdvice)

ResponseStatusExceptionResolver responseStatusResolver = new ResponseStatusExceptionResolver();
responseStatusResolver.setMessageSource(this.applicationContext);
exceptionResolvers.add(responseStatusResolver);                // 2. @ResponseStatus, ResponseStatusException

exceptionResolvers.add(new DefaultHandlerExceptionResolver()); // 3. exception chuẩn của MVC -> 4xx/5xx
```

Luật "controller trước, advice sau":

```java
// ExceptionHandlerExceptionResolver#getExceptionHandlerMethod (rút gọn)
if (handlerMethod != null) {
    // Local exception handler methods on the controller class itself.
    handlerType = handlerMethod.getBeanType();
    ExceptionHandlerMethodResolver resolver = this.exceptionHandlerCache.computeIfAbsent(
            handlerType, ExceptionHandlerMethodResolver::new);
    ... resolver.resolveExceptionMapping(exception, mediaType) ...   // có thì return luôn
}
for (Map.Entry<ControllerAdviceBean, ExceptionHandlerMethodResolver> entry : this.exceptionHandlerAdviceCache.entrySet()) {
    ControllerAdviceBean advice = entry.getKey();
    if (advice.isApplicableToBeanType(handlerType)) {               // basePackages, assignableTypes, annotations
        ... resolver.resolveExceptionMapping(exception, mediaType) ...
    }
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** vòng lặp là `DispatcherServlet#processHandlerException` (gọi từ `processDispatchResult`; bước xóa response dở là `resetBuffer()`); resolver 0 của Boot là `DefaultErrorAttributes` (`HIGHEST_PRECEDENCE`); composite là `HandlerExceptionResolverComposite`; ba resolver con là `ExceptionHandlerExceptionResolver`, `ResponseStatusExceptionResolver`, `DefaultHandlerExceptionResolver`; luật "gần nhất" do `ExceptionDepthComparator` tính.

Kết quả cuối cùng là response sau (output thật, test `OrderApiTest` kiểm tra các field `title`, `status`, `instance`, `orderId`):

```json
{
  "type": "https://api.example.com/problems/order-not-found",
  "title": "Order not found",
  "status": 404,
  "detail": "Order 424242 does not exist",
  "instance": "/api/v1/orders/424242",
  "orderId": 424242
}
```

**ProblemDetail là gì?** Đó là một định dạng body lỗi đã được chuẩn hóa, để mọi API trả lỗi giống nhau thay vì mỗi team một kiểu. Chuẩn này ban đầu là RFC 7807, nay được thay bằng **RFC 9457** (2023, tương thích ngược), với content type `application/problem+json`. Nó định nghĩa năm field:

- `type`: một URI định danh *loại* lỗi, ví dụ `.../problems/order-not-found`. Không đặt thì mặc định là `about:blank`.
- `title`: mô tả ngắn, cố định cho loại lỗi đó ("Order not found").
- `status`: HTTP status code.
- `detail`: mô tả cho *lần lỗi cụ thể này* ("Order 424242 does not exist").
- `instance`: URI của request gây ra lỗi.

Ngoài năm field này, bạn được thêm field tùy ý như `orderId`, `errors`, `traceId`. Spring 6 hỗ trợ sẵn qua class `ProblemDetail`, interface `ErrorResponse` và class `ErrorResponseException`. Mọi exception chuẩn của Spring MVC đều implement `ErrorResponse`, tức là chúng tự mang theo một `ProblemDetail` mô tả chính mình. Đó là lý do `MethodArgumentNotValidException.getBody()` ở mục 3 đã có sẵn `detail = "Invalid request content."`.

**Những lỗi nào không bao giờ tới được advice?** Mọi thứ ở trên chỉ áp dụng cho exception xảy ra **bên trong** `DispatcherServlet`. Còn hai đường khác mà exception đi vòng qua hoàn toàn chuỗi resolver:

```
Request ─► Filter chain ─► DispatcherServlet ─► Controller
           │                    └─ exception ở đây ─► chuỗi HandlerExceptionResolver ─► @RestControllerAdvice   (tới advice)
           │
           ├─ Spring Security (ExceptionTranslationFilter):
           │     AuthenticationException ─► AuthenticationEntryPoint (mặc định 401)                  (KHÔNG tới advice)
           │     AccessDeniedException   ─► AccessDeniedHandler (403)                                (KHÔNG tới advice)
           │
           └─ exception khác thoát khỏi filter, hoặc không resolver nào nhận:
                 Tomcat ─► ERROR dispatch tới /error ─► BasicErrorController của Boot
                 ─► {"timestamp":..., "status":500, "error":"Internal Server Error", "path":"..."}  (KHÔNG tới advice)
```

Đọc sơ đồ:

- **Đường của Spring Security.** Security là một filter, nằm ngoài `DispatcherServlet`. Bên trong nó có một filter chuyên bắt lỗi xác thực và phân quyền (tên trong sơ đồ: `ExceptionTranslationFilter`; nói thêm được thì là điểm cộng). Lỗi "chưa xác thực" (token thiếu, token hết hạn) được giao cho `AuthenticationEntryPoint`, mặc định trả 401. Lỗi "không đủ quyền" được giao cho `AccessDeniedHandler`, trả 403. Cả hai tự ghi response mà không hề biết `@RestControllerAdvice` tồn tại.
- **Đường của Tomcat.** Exception thoát ra từ một filter khác, hoặc không resolver nào nhận, sẽ bay tới Tomcat. Tomcat chuyển request tới `/error` (ERROR dispatch), và `BasicErrorController` của Boot trả về một JSON theo định dạng riêng của Boot.

Đây là lời giải cho hiện tượng 3 ở mục 1: token hết hạn được xử lý bởi `AuthenticationEntryPoint` của Security, một thế giới riêng không có `@RestControllerAdvice`, nên body lỗi có định dạng khác hẳn.

### 4.3. Vì sao thiết kế như vậy — trade-off

**Vì sao dùng một chuỗi resolver thay vì một bộ xử lý lỗi duy nhất?** Đây là mẫu **chain of responsibility**: mỗi mắt xích lo một loại việc, không lo được thì chuyển cho mắt xích sau. `@ExceptionHandler` linh hoạt nhất nên đứng đầu. `@ResponseStatus` lo những exception tự mô tả status. Resolver mặc định đứng cuối làm lưới an toàn, biến các exception hạ tầng của MVC thành status đúng (`HttpRequestMethodNotSupportedException` thành 405, `HttpMediaTypeNotSupportedException` thành 415...). Lợi ích là bạn thêm được resolver riêng mà không phá các cái có sẵn.

Cái giá là một handler dự phòng quá rộng ở mắt xích đầu sẽ "nuốt" mọi thứ. Comment trong `GlobalExceptionHandler` của module examples chỉ ra đúng điều này. Giả sử bạn bỏ `extends ResponseEntityExceptionHandler` nhưng giữ `@ExceptionHandler(Exception.class)`. Khi đó JSON hỏng, sai HTTP method, sai content type đều bị handler dự phòng bắt mất (vì resolver `@ExceptionHandler` chạy trước resolver mặc định), và tất cả thành **500**. Kế thừa `ResponseEntityExceptionHandler` giải quyết việc này: nó cung cấp sẵn handler riêng cho từng exception chuẩn, cụ thể hơn `Exception`, nên chúng thắng theo luật "gần nhất trong cây kế thừa".

**Vì sao handler trong controller thắng advice?** Lý do là handler viết riêng cho một controller hiểu ngữ cảnh của controller đó hơn. Nhưng trong thực tế, handler cục bộ làm định dạng lỗi bị phân tán khắp nơi, nên nhiều team cấm hẳn và chỉ cho phép advice.

**Vì sao Spring Security không dùng advice?** Vì Security phải chạy trước mọi thứ, kể cả trước khi biết request có handler nào. Nó còn phải bảo vệ cả những request không bao giờ đi vào MVC, như static resource, `/error`, actuator. Nếu gắn Security vào trong `DispatcherServlet`, những request đó sẽ lọt qua. Cái giá là bạn phải cấu hình định dạng lỗi ở hai nơi, hoặc làm cầu nối giữa hai nơi (xem 4.4).

**Vì sao dùng ProblemDetail thay vì định dạng tự chế?** Một định dạng chuẩn giúp client, API gateway và công cụ giám sát cùng hiểu lỗi theo một cách, trong khi field mở rộng vẫn cho phép mang dữ liệu riêng. Trade-off duy nhất là team phải thống nhất danh mục các URI `type`, việc mà team lớn nên làm dù sao đi nữa.

### 4.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: 401/403 có body khác mọi lỗi khác.**
- Triệu chứng: client nhận 401 với body rỗng (hoặc HTML), trong khi mọi lỗi khác là `application/problem+json`.
- Chẩn đoán: bật `logging.level.org.springframework.security=DEBUG`. Bạn sẽ thấy filter dịch exception của Security (`ExceptionTranslationFilter`) gọi entry point, và không có dòng log nào của resolver `@ExceptionHandler`, chứng tỏ advice không hề được hỏi tới.
- Sửa: có hai cách. Cách một là cấu hình `AuthenticationEntryPoint` và `AccessDeniedHandler` tự ghi ProblemDetail. Cách hai là làm cầu nối: inject bean `HandlerExceptionResolver` (tên bean là `handlerExceptionResolver`) vào entry point, rồi gọi `resolver.resolveException(request, response, null, authException)`. Như vậy lỗi của Security được đưa vào chính chuỗi resolver và tới `@RestControllerAdvice` của bạn.

**Sự cố 2: lỗi xảy ra giữa chừng khi đang stream một response lớn.**
- Triệu chứng: client nhận 200 kèm file CSV bị cắt cụt. Log có `IllegalStateException` kiểu "Cannot call sendError() after the response has been committed", hoặc handler lỗi có chạy nhưng không đổi được status.
- Nguyên nhân: response đã commit, tức header với status 200 đã được gửi đi. Bước xóa phần response ghi dở trước khi xử lý lỗi thất bại (Spring bắt `IllegalStateException` rồi bỏ qua). HTTP không cho phép đổi status sau khi đã gửi, nên không có cách nào báo lỗi cho client bằng status code nữa.
- Sửa: validate và lấy đủ dữ liệu **trước khi** bắt đầu ghi. Với export lớn, chuyển sang xử lý bất đồng bộ (trả 202 kèm job id), hoặc cho client cách tự kiểm tra tính toàn vẹn (checksum, hay số dòng ghi ở cuối file).

**Sự cố 3: lộ thông tin nội bộ, hoặc log đầy rác.**
- Triệu chứng 1: client thấy `detail: "secret internal detail: DB password=..."`, vì handler dự phòng trả nguyên `ex.getMessage()`. Test `boom_tra500KhongLoChiTiet` trong examples bảo vệ điều này: handler dự phòng chỉ trả "Unexpected error" cho client, còn chi tiết đầy đủ chỉ ghi vào log ở server.
- Triệu chứng 2: log ERROR đầy "Broken pipe". Lỗi này xảy ra khi client đóng kết nối sớm (mobile chuyển mạng, người dùng đóng tab), rồi bị handler dự phòng `Exception.class` bắt và log như lỗi server. Sửa: viết handler riêng cho lỗi ngắt kết nối, log ở mức DEBUG, và đừng cố ghi body vì client đã đi mất.

### 4.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `@ResponseStatus`, `ResponseStatusException` và `ErrorResponseException` khác nhau thế nào?**
Cả ba đều là cách gắn status HTTP vào exception, nhưng khác nhau ở mức linh hoạt:

- `@ResponseStatus(NOT_FOUND)` đặt trên class exception và được resolver `@ResponseStatus` xử lý. Đơn giản, nhưng không tùy biến được body.
- `throw new ResponseStatusException(NOT_FOUND, "...")` không cần tạo class exception riêng, tiện cho prototype. Nhược điểm là nó rải status HTTP vào tầng service, nơi lẽ ra không nên biết gì về HTTP.
- `ErrorResponseException` (Spring 6) mang sẵn status và một `ProblemDetail`, và được `ResponseEntityExceptionHandler` xử lý. Exception nghiệp vụ kế thừa nó thì không cần viết handler riêng.

Với codebase lớn, tôi thích để exception nghiệp vụ "thuần", không biết gì về HTTP, và map chúng sang status tập trung trong advice.

**Hỏi: Có hai `@RestControllerAdvice` cùng xử lý một exception thì cái nào thắng?**
Resolver `@ExceptionHandler` duyệt các advice theo thứ tự `@Order` (hoặc interface `Ordered`). Nếu không khai báo thứ tự thì không nên dựa vào thứ tự nào cả. Advice **đầu tiên** có handler khớp sẽ thắng, kể cả khi advice đứng sau có handler "gần" hơn. Nói cách khác, luật "gần nhất trong cây kế thừa" chỉ áp dụng **bên trong một** advice, không áp dụng giữa các advice. Muốn tránh xung đột, hãy thu hẹp phạm vi mỗi advice bằng `basePackages`, `assignableTypes` hoặc `annotations`.

**Hỏi: `spring.mvc.problemdetails.enabled=true` làm gì?**
Nó khiến Boot tự đăng ký một `@ControllerAdvice` kế thừa `ResponseEntityExceptionHandler`, để các exception chuẩn của MVC trả về ProblemDetail mà bạn không cần viết class nào. Mặc định là `false`. Nếu bạn đã tự viết advice kế thừa `ResponseEntityExceptionHandler` thì không cần bật.

**Hỏi: Exception ném trong filter của chính bạn (không phải Security) thì sao?**
Nó thoát ra tới Tomcat, Tomcat làm ERROR dispatch tới `/error`, và `BasicErrorController` của Boot trả JSON mặc định dạng `{timestamp, status, error, path}`. JSON này không có `message` hay `trace` trừ khi bạn bật các property `server.error.include-*`. Muốn lỗi này cùng định dạng với phần còn lại, có ba cách: bắt exception ngay trong filter và tự ghi ProblemDetail; gọi `HandlerExceptionResolver` như cách làm cầu nối với Security; hoặc tùy biến `ErrorAttributes`/`ErrorController` của Boot.

**Hỏi: Làm sao thêm `traceId` vào mọi ProblemDetail?**
Trong advice, viết một method dùng chung gọi `pd.setProperty("traceId", ...)`, lấy trace id từ MDC hoặc Micrometer Tracing, và gọi method này ở mọi handler. Để phủ cả các exception chuẩn, override `handleExceptionInternal` của `ResponseEntityExceptionHandler`. Còn lỗi từ filter và Security thì gắn `traceId` ở entry point hoặc `ErrorAttributes`. Mục tiêu là khi client báo lỗi kèm `traceId`, người trực sự cố tìm ra log trong vài giây.

**Hỏi: Khi nào trả 4xx, khi nào 5xx cho exception nghiệp vụ?**
Trả 4xx khi client có thể tự sửa request: dữ liệu sai (400), không có quyền (403), không tồn tại (404), xung đột trạng thái (409), vi phạm quy tắc nghiệp vụ (422). Trả 5xx khi lỗi nằm ở server hoặc ở hệ thống phía sau: bug (500), downstream trả lỗi (502), quá tải (503), downstream timeout (504). Phân biệt này quan trọng vì client và gateway thường chỉ retry với 5xx và 429, và SLO thường chỉ tính 5xx.

### 4.6. Trả lời mẫu

**Bản 30 giây.** "Exception trong controller được `DispatcherServlet` đưa qua một chuỗi `HandlerExceptionResolver`. Quan trọng nhất trong chuỗi là resolver gọi `@ExceptionHandler`: nó tìm `@ExceptionHandler` trong controller trước, rồi trong các `@RestControllerAdvice`, và chọn handler khai báo kiểu gần với exception nhất trong cây kế thừa. Tôi thường dùng một advice kế thừa `ResponseEntityExceptionHandler`, trả `ProblemDetail` theo RFC 9457, còn handler dự phòng cho `Exception` thì chỉ log chi tiết ở server. Lỗi xảy ra trong filter, như của Spring Security, không tới được advice, nên phải cấu hình riêng `AuthenticationEntryPoint` và `AccessDeniedHandler`."

**Bản 2 phút.** "Khi controller ném exception, `DispatcherServlet` không ném nó ra ngay mà giữ lại rồi hỏi lần lượt các `HandlerExceptionResolver` cho tới khi có một cái nhận xử lý.

Trong Boot, resolver đầu tiên chỉ ghi lại exception cho trang `/error` chứ không xử lý. Tiếp theo là ba resolver theo thứ tự: một cái cho `@ExceptionHandler`, một cái cho `@ResponseStatus`, và một cái mặc định cho các exception chuẩn của MVC. (Nói thêm được tên `ExceptionHandlerExceptionResolver`, `ResponseStatusExceptionResolver`, `DefaultHandlerExceptionResolver` thì là điểm cộng.)

Với `@ExceptionHandler`, handler trong chính controller được ưu tiên, sau đó mới tới các advice theo thứ tự `@Order`. Trong một advice, handler cho kiểu exception gần nhất sẽ thắng. Tôi kế thừa `ResponseEntityExceptionHandler` để mỗi exception chuẩn có handler riêng; nếu không, handler dự phòng cho `Exception` sẽ nuốt luôn cả lỗi JSON hỏng và biến nó thành 500.

Mọi lỗi đều trả `ProblemDetail` với `type`, `title`, `status`, `detail`, `instance`, cộng các field mở rộng như `errors` và `traceId`.

Có hai vùng mà advice không với tới. Thứ nhất là lỗi trong filter, đặc biệt là Spring Security, vốn dùng `AuthenticationEntryPoint` và `AccessDeniedHandler`; tôi cấu hình chúng ghi ProblemDetail, hoặc chuyển tiếp lỗi sang `HandlerExceptionResolver`. Thứ hai là lỗi xảy ra khi response đã commit, lúc đó không đổi được status nữa."

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=OrderApiTest` — body ProblemDetail cho 400/404/409/422/500, fallback không lộ "DB password" (handler ở `06-spring-web/examples/src/main/java/com/tutorial/web/error/GlobalExceptionHandler.java`).

📖 Bản full: [Phần 6: Xử lý exception toàn cục và ProblemDetail](../06-spring-web/01-spring-mvc-rest-api.md#phần-6-xử-lý-exception-toàn-cục-và-problemdetail)

---

## 5. Filter vs HandlerInterceptor vs AOP

**Interviewer muốn kiểm tra gì.** "Filter, Interceptor, AOP khác nhau thế nào, khi nào dùng cái nào?" Trả lời bằng bảng so sánh là mức cơ bản. Mức senior là chọn đúng công cụ cho một yêu cầu cụ thể và giải thích bằng **vị trí** của nó trong luồng request (mục 1): nó thấy được gì, chặn được gì, và cái gì xảy ra trước nó.

### 5.1. Bài toán cụ thể

Ba yêu cầu đến cùng một sprint cho API đặt lệnh:
1. Mọi request phải có correlation id `X-Request-Id` trong log và trong response, kể cả request tới `/actuator/health` và request bị Spring Security từ chối.
2. Các endpoint có annotation `@TradingHoursOnly` chỉ được gọi trong giờ giao dịch (9:00–15:00), ngoài giờ trả 403.
3. Mỗi lần `OrderService.place()` được gọi, dù từ REST, từ Kafka consumer hay từ job, phải ghi audit log kèm tham số và kết quả.

Chọn sai công cụ thì hoặc không làm được (filter không biết annotation trên method), hoặc làm sót (interceptor không thấy lời gọi từ Kafka).

### 5.2. Bên trong hoạt động thế nào — đi từng bước

Cách dễ nhất để chọn đúng công cụ là nhớ **mỗi cái nằm ở đâu** trong luồng request. Vị trí quyết định nó nhìn thấy được gì: tầng càng ngoài thì càng phủ rộng nhưng càng biết ít, tầng càng trong thì biết càng nhiều nhưng phủ càng hẹp.

**Cần nhớ:** `Filter` (thường kế thừa `OncePerRequestFilter`), `HandlerInterceptor`, Spring AOP (`@Around`), MDC, và hai cách đăng ký: `FilterRegistrationBean` / `WebMvcConfigurer.addInterceptors`.

Ba cơ chế lồng vào nhau như các lớp vỏ hành:

```
Tomcat worker thread
└─ Filter chain (Servlet, jakarta.servlet.Filter)               thấy: request/response thô
   các filter Boot tự đăng ký → Spring Security → RequestIdFilter (của bạn)
   └─ DispatcherServlet
      └─ HandlerInterceptor.preHandle / postHandle / afterCompletion   thấy: handler (class, method, annotation)
         └─ Controller (gọi bean service qua proxy)
            └─ AOP proxy (Spring AOP) quanh OrderService.place()        thấy: tham số, giá trị trả về, exception
               └─ OrderService.place() thật
```

Đọc sơ đồ từ ngoài vào trong:

- **Filter** nằm ngoài cùng, thuộc chuẩn Servlet. Nó chỉ thấy request và response ở dạng thô (URL, header, byte của body), vì lúc nó chạy Spring chưa tìm handler.
- **Interceptor** nằm trong `DispatcherServlet`, chạy sau khi đã tìm được handler, nên nó biết method controller nào sẽ chạy và method đó có annotation gì.
- **AOP** không gắn với HTTP. Nó bọc quanh một bean bất kỳ qua proxy, nên thấy được tham số Java, giá trị trả về và exception của từng lời gọi method, bất kể lời gọi đến từ đâu.

> 📎 **Để tra mã nguồn (không cần thuộc):** các filter Boot tự đăng ký là `CharacterEncodingFilter` → `FormContentFilter` → `RequestContextFilter`; Spring Security vào chuỗi qua `DelegatingFilterProxy` → `FilterChainProxy`; interceptor được gọi bên trong `DispatcherServlet.doDispatch`.

Output thật từ `FilterInterceptorOrderTest` xác nhận thứ tự này. Thụt lề cho thấy filter bọc ngoài interceptor, interceptor bọc ngoài controller:

```
FILTER before GET /api/v1/orders/4
  INTERCEPTOR preHandle handler=OrderController#get
    CONTROLLER get
  INTERCEPTOR postHandle committed=true
  INTERCEPTOR afterCompletion took=1844us
FILTER after status=200
```

Áp vào ba yêu cầu ở 5.1, mỗi yêu cầu chỉ có một công cụ đáp ứng được:

| Yêu cầu | Công cụ | Vì sao |
|---|---|---|
| 1. Correlation id cho **mọi** request | **Filter**, đặt order cao (trước Security) | Chỉ filter thấy được request bị Security từ chối, request tới actuator, static resource, `/error`. Interceptor chỉ thấy request đã tìm được handler. |
| 2. `@TradingHoursOnly` | **Interceptor** | Cần biết handler method có annotation gì: `handler instanceof HandlerMethod hm && hm.hasMethodAnnotation(TradingHoursOnly.class)`. Filter chưa biết handler. |
| 3. Audit `OrderService.place()` | **AOP** (`@Around`) | Phải bắt lời gọi từ mọi nguồn, không chỉ HTTP; cần tham số và kết quả Java, thứ filter/interceptor không có. |

Đây là filter cho yêu cầu 1, dựa trên `RequestIdFilter` của examples (rút gọn). Để ý ba chi tiết: header được đặt **trước** `chain.doFilter` (vì sau đó response có thể đã commit, như mục 1 đã chỉ ra), `@Order` đủ nhỏ để chạy trước Security, và MDC được dọn trong `finally`:

```java
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)          // chạy trước Security (-100) để request bị từ chối vẫn có id
public class RequestIdFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String requestId = Optional.ofNullable(req.getHeader("X-Request-Id")).orElseGet(() -> UUID.randomUUID().toString());
        res.setHeader("X-Request-Id", requestId);   // đặt TRƯỚC chain.doFilter, khi response chưa commit
        MDC.put("requestId", requestId);
        try {
            chain.doFilter(req, res);
        } finally {
            MDC.remove("requestId");                // bắt buộc: thread Tomcat được tái sử dụng
        }
    }
}
```

**MDC** (Mapped Diagnostic Context) là một map gắn với thread hiện tại, mà thư viện log đọc ra để in kèm mỗi dòng log. Đặt `requestId` vào MDC thì mọi dòng log trong request đó đều có id, không cần truyền tay. Vì MDC gắn với thread, và thread Tomcat được dùng lại cho request sau, nên bắt buộc phải xóa trong `finally`.

Bản trong examples không có `@Order` nên chạy sau các filter có order. Ở đây thêm `@Order` để đáp ứng yêu cầu "kể cả request bị Security từ chối".

**Yêu cầu 2 viết bằng interceptor trông thế nào?** Interceptor là class implement `HandlerInterceptor`, và điểm khác filter nằm ở tham số thứ ba `Object handler`: đó chính là method controller sắp chạy, nên ta đọc được annotation trên nó. Code dưới gồm hai phần, interceptor và chỗ đăng ký nó:

```java
@Retention(RetentionPolicy.RUNTIME) @Target(ElementType.METHOD)
public @interface TradingHoursOnly {}

@Component
public class TradingHoursInterceptor implements HandlerInterceptor {
    private static final LocalTime OPEN = LocalTime.of(9, 0), CLOSE = LocalTime.of(15, 0);

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws IOException {
        if (handler instanceof HandlerMethod hm && hm.hasMethodAnnotation(TradingHoursOnly.class)) {
            LocalTime now = LocalTime.now(ZoneId.of("Asia/Ho_Chi_Minh"));
            if (now.isBefore(OPEN) || now.isAfter(CLOSE)) {
                res.sendError(HttpServletResponse.SC_FORBIDDEN, "Ngoài giờ giao dịch");
                return false;                         // dừng: controller không chạy
            }
        }
        return true;                                  // cho đi tiếp
    }
}

@Configuration
public class WebConfig implements WebMvcConfigurer {
    private final TradingHoursInterceptor tradingHours;
    public WebConfig(TradingHoursInterceptor tradingHours) { this.tradingHours = tradingHours; }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(tradingHours).addPathPatterns("/api/**");   // không có dòng này thì interceptor không chạy
    }
}
```

Đi qua một request `POST /api/v1/orders` lúc 16:00 tới method có `@TradingHoursOnly`: filter chạy xong, `DispatcherServlet` tìm được handler `OrderController#place`, rồi gọi `preHandle`. Handler là `HandlerMethod` và có annotation, giờ hiện tại sau 15:00, nên interceptor ghi 403 và trả `false`. Như mục 1 đã phân tích, `false` làm Spring dừng ngay: controller không chạy, `postHandle` không chạy. Dòng `instanceof HandlerMethod` là bắt buộc, vì request tới file tĩnh có handler kiểu khác (xem 5.5). Hai việc khác cần nhớ: interceptor là bean nhưng **chỉ chạy khi được đăng ký** trong `addInterceptors` (đúng như `WebConfig` của examples), và `addPathPatterns` giới hạn nó vào các URL cần thiết.

**Yêu cầu 3 viết bằng AOP trông thế nào?** Một aspect là bean có `@Aspect`; method `@Around` của nó bọc quanh method đích và quyết định khi nào gọi method thật bằng `pjp.proceed()`. Cần thêm `spring-boot-starter-aop` vào dependency:

```java
@Aspect
@Component
public class AuditAspect {
    private static final Logger audit = LoggerFactory.getLogger("AUDIT");

    @Around("execution(* com.tutorial.web.order.OrderService.place(..))")   // pointcut: method nào bị bọc
    public Object audit(ProceedingJoinPoint pjp) throws Throwable {
        Object[] args = pjp.getArgs();                    // tham số Java thật: PlaceOrderRequest, idemKey
        try {
            Object result = pjp.proceed();                // gọi OrderService.place() thật
            audit.info("place args={} result={}", Arrays.toString(args), result);
            return result;
        } catch (Throwable ex) {
            audit.warn("place args={} failed={}", Arrays.toString(args), ex.toString());
            throw ex;                                     // không nuốt exception
        }
    }
}
```

Vì aspect bọc quanh **bean** `OrderService` chứ không gắn với HTTP, lời gọi `place()` từ controller, từ Kafka consumer hay từ job đều đi qua proxy và đều được ghi audit, đúng điều yêu cầu 3 cần. Giới hạn cũng đến từ proxy: nếu một method khác **trong chính `OrderService`** gọi `this.place(...)`, lời gọi đó không qua proxy và không được audit (self-invocation, giống `@Transactional`).

**Mỗi cơ chế được đăng ký và sắp thứ tự thế nào?** Ba cơ chế có ba cách bật khác nhau, và nhầm lẫn ở đây là nguồn của nhiều lỗi:

- **Filter** là bean `@Component` thì Boot **tự đăng ký cho mọi URL**. Thứ tự theo `@Order` hoặc `Ordered`; không khai báo thì mặc định là `LOWEST_PRECEDENCE`, tức chạy sau cùng. Muốn giới hạn URL hoặc tắt việc tự đăng ký, dùng `FilterRegistrationBean`. Spring Security đăng ký ở order `-100` (chỉnh được bằng `spring.security.filter.order`).
- **Interceptor** thì **không** tự chạy dù đã là bean. Bạn phải đăng ký nó trong `WebMvcConfigurer.addInterceptors`. Thí nghiệm trong examples: comment dòng `addInterceptor` thì mọi dòng `INTERCEPTOR` biến mất khỏi output.
- **AOP** chỉ có tác dụng khi bean được tạo qua Spring container và lời gọi đi qua proxy.

### 5.3. Vì sao thiết kế như vậy — trade-off

Ba cơ chế ra đời ở ba tầng khác nhau (chuẩn Servlet, Spring MVC, Spring core) nên mỗi cái chỉ biết những gì tầng của nó biết. Bảng dưới tóm tắt khác biệt:

| | Filter | HandlerInterceptor | Spring AOP |
|---|---|---|---|
| Thuộc về | Chuẩn Servlet (Jakarta) | Spring MVC | Spring core |
| Biết handler? | Không: chạy trước khi tìm handler | Có: `HandlerMethod` | Có: join point (method, tham số) |
| Thay được request/response? | **Có**: bọc bằng wrapper rồi truyền vào `chain.doFilter` | Không thay được object, chỉ đọc/ghi | Không liên quan HTTP |
| Phạm vi | Mọi request, kể cả không vào MVC | Chỉ request có handler trong MVC | Mọi lời gọi qua proxy, từ bất kỳ nguồn nào |
| Chặn bằng | Không gọi `chain.doFilter` | `preHandle` trả `false` | Không gọi `proceed()` |

Quy luật chung: tầng càng vào trong thì biết càng nhiều nhưng phủ càng ít. Filter phủ rộng nhất nhưng "mù" về Spring. Interceptor biết handler nhưng chỉ áp dụng cho request đi vào MVC. AOP biết sâu nhất về method nhưng hoàn toàn không biết HTTP. Đó là lý do không cái nào thay được cái nào.

Filter còn có một khả năng riêng: nó là chỗ duy nhất **thay** được object request/response, ví dụ bọc request bằng `ContentCachingRequestWrapper` hay bọc response để nén gzip. Lý do đơn giản: chính filter là người gọi `chain.doFilter(req, res)`, nên nó quyết định object nào được truyền xuống cho tầng trong.

### 5.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: MDC "rò" giữa các request.**
- Triệu chứng: log của request B lại mang `requestId` của request A trước đó, khiến việc điều tra sự cố bị dẫn sai hướng.
- Nguyên nhân: MDC lưu trong `ThreadLocal`, và thread Tomcat được dùng lại cho request kế tiếp. Nếu quên `MDC.remove` trong `finally` (hoặc exception thoát ra trước dòng dọn dẹp), giá trị cũ vẫn nằm đó chờ request sau.
- Sửa: luôn dùng `try/finally`. Viết test gửi hai request liên tiếp, request thứ hai không gửi header, và kiểm tra hai id khác nhau.

**Sự cố 2: log body trong filter làm controller nhận body rỗng.**
- Triệu chứng: sau khi thêm filter log request body, mọi `POST` trả 400 "Required request body is missing".
- Nguyên nhân: filter đã đọc hết `getInputStream()`, và stream thì không đọc lại được, nên tới lượt Jackson chỉ còn stream rỗng.
- Sửa: bọc request bằng `ContentCachingRequestWrapper`, và chỉ đọc nội dung đã cache **sau** `chain.doFilter`. Lý do là wrapper này không tự đọc trước; nó chỉ lưu lại bản sao khi tầng trong (Jackson) đọc body. Với response thì dùng `ContentCachingResponseWrapper` và **nhớ gọi `copyBodyToResponse()`**, nếu không body nằm mãi trong bộ nhớ và client nhận body rỗng. Ngoài ra nên giới hạn kích thước log, che dữ liệu nhạy cảm, và bỏ qua request multipart (upload file).

**Sự cố 3: filter chạy hai lần.**
- Triệu chứng: mỗi request có hai dòng log từ cùng một filter, hoặc rate limit bị trừ hai lần.
- Nguyên nhân hay gặp: có hai khả năng. Một là filter vừa là `@Component` (nên Boot đăng ký nó vào chuỗi filter của servlet) vừa được thêm vào Security bằng `http.addFilterBefore(...)`, tức nằm ở hai chuỗi cùng lúc. Hai là filter không kế thừa `OncePerRequestFilter`, nên chạy lại ở ERROR dispatch hoặc ASYNC dispatch.
- Sửa: kế thừa `OncePerRequestFilter`. Nếu filter chỉ dành cho chuỗi của Security thì tắt việc tự đăng ký bằng `FilterRegistrationBean#setEnabled(false)`.

### 5.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Spring Security là filter hay interceptor?**
Filter. Cụ thể, Spring Security đăng ký **một** Servlet Filter, filter này chuyển việc cho một bean bên trong có một hoặc nhiều `SecurityFilterChain`. Mỗi chain lại là một danh sách filter riêng của Security: filter xác thực, filter dịch exception thành 401/403, filter phân quyền... (Nói thêm được tên `DelegatingFilterProxy` → `FilterChainProxy` thì là điểm cộng.) Vì là filter, Security chặn được request trước khi nó chạm tới MVC, và cũng vì thế mà lỗi của nó không tới được `@ControllerAdvice`.

**Hỏi: `@PreAuthorize` thì thuộc tầng nào?**
AOP. Method security của Spring Security bọc bean bằng proxy và kiểm tra quyền trước khi gọi method, nên nó có cùng giới hạn self-invocation như `@Transactional` (gọi nội bộ trong cùng class thì không được kiểm tra). Điểm đáng chú ý là `AccessDeniedException` ném từ đây xảy ra **bên trong** `DispatcherServlet`, lúc gọi controller hay service. Vì vậy nó đi qua chuỗi resolver trước; chỉ khi không resolver nào nhận, nó mới bay tiếp ra tới filter dịch exception của Security và thành 403. Bẫy thật sự nằm ở đây: nếu advice có handler dự phòng `@ExceptionHandler(Exception.class)`, handler đó sẽ **nuốt** `AccessDeniedException` và trả 500. Cách sửa là khai báo handler riêng cho `AccessDeniedException` trả 403, hoặc ném lại nó.

**Hỏi: Interceptor có thấy request tới static resource hay `/error` không?**
Có, với static resource. File tĩnh được phục vụ bởi một handler riêng của Spring MVC (`ResourceHttpRequestHandler`), và handler này cũng được gọi qua `DispatcherServlet`, nên interceptor đăng ký cho `/**` vẫn thấy. Có điều handler lúc đó không phải `HandlerMethod`, đó là lý do code interceptor luôn phải kiểm tra `instanceof HandlerMethod` trước khi đọc annotation. Còn request đã bị một filter chặn từ trước thì interceptor không bao giờ thấy.

**Hỏi: Khi nào dùng `ResponseBodyAdvice` thay vì cả ba?**
Khi cần sửa body lúc nó **vẫn còn là object Java**, ngay trước khi converter ghi ra (ví dụ bọc response, che field nhạy cảm), hoặc khi cần thêm header phụ thuộc vào body. Ba công cụ kia đều không làm được: filter chỉ thấy byte, interceptor thì đã quá muộn (mục 1), còn AOP không biết định dạng response nào đã được chọn.

**Hỏi: Trong ASP.NET Core, ba thứ này tương ứng gì?**
Filter tương ứng middleware. HandlerInterceptor gần với action filter hoặc resource filter. AOP không có tương đương trực tiếp trong framework; người ta thường dùng decorator, `DispatchProxy`, hoặc thư viện như Castle DynamicProxy.

### 5.6. Trả lời mẫu

**Bản 30 giây.** "Filter thuộc chuẩn Servlet, chạy trước `DispatcherServlet`. Nó thấy mọi request nhưng không biết handler nào sẽ xử lý, và là chỗ duy nhất có thể bọc lại request hay response. Tôi dùng filter cho security, correlation id, CORS, log. Interceptor thuộc Spring MVC, chạy quanh handler và biết method cùng annotation của nó, nên hợp cho phân quyền theo annotation hay đo thời gian handler. AOP bọc method của bất kỳ bean nào qua proxy và không liên quan gì tới HTTP, nên dùng cho transaction, audit, retry."

**Bản 2 phút.** "Tôi chọn dựa theo vị trí của mỗi cái trong luồng request.

Filter nằm ngoài cùng, trong Tomcat. Nó thấy cả những request bị Security từ chối, request tới actuator hay static resource. Vì vậy correlation id tôi làm bằng filter có order nhỏ để chạy sớm, đặt header trước `chain.doFilter`, và dọn MDC trong `finally`.

Interceptor nằm trong `DispatcherServlet`, chạy sau khi đã tìm được handler. Nên muốn kiểm tra annotation như `@TradingHoursOnly` thì phải dùng interceptor. Hai điều cần nhớ: phải đăng ký nó trong `addInterceptors`, và `postHandle` không sửa được header khi response đã có body.

AOP nằm quanh bean, bắt được lời gọi dù đến từ REST, Kafka hay một job, nên audit nghiệp vụ tôi làm bằng AOP, chấp nhận giới hạn self-invocation. Còn khi cần sửa body trước khi ghi thì dùng `ResponseBodyAdvice`.

Các lỗi production tôi từng gặp: MDC rò sang request khác vì quên `finally`, filter đọc body làm controller nhận body rỗng, và filter chạy hai lần vì vừa là `@Component` vừa được thêm vào chuỗi của Security."

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=FilterInterceptorOrderTest` — filter bọc ngoài interceptor; comment dòng `addInterceptor` trong `WebConfig` để thấy interceptor không tự chạy.

📖 Bản full: [Phần 2: Filter vs HandlerInterceptor vs AOP](../06-spring-web/01-spring-mvc-rest-api.md#phần-2-filter-vs-handlerinterceptor-vs-aop)

---

## 6. Thread-per-request, Tomcat thread pool và cascading failure

**Interviewer muốn kiểm tra gì.** Câu kinh điển: "Service gọi một API bên ngoài bị chậm, toàn bộ app không phản hồi, kể cả endpoint không gọi API đó. Phân tích." Họ muốn nghe mô hình thread-per-request, con số của pool, cách tính bằng định luật Little, cách chẩn đoán bằng thread dump và metric, và giải pháp nhiều lớp (timeout, bulkhead, circuit breaker), rồi tới virtual threads thay đổi bức tranh ra sao.

### 6.1. Bài toán cụ thể

API đặt lệnh nhận khoảng 400 request/giây. 20% request (đặt lệnh) gọi sang dịch vụ kiểm tra hạn mức của ngân hàng qua `RestClient`, bình thường mất 50ms; 80% còn lại là `GET` đọc lệnh, mất 20ms và không gọi ngân hàng. Một sáng, ngân hàng gặp sự cố: kết nối vẫn mở nhưng không trả lời. Trong vòng vài giây, **cả** `GET /api/v1/orders/{id}` cũng treo, health check fail, Kubernetes restart pod liên tục, và pod mới cũng chết theo đúng kịch bản đó.

### 6.2. Bên trong hoạt động thế nào — đi từng bước

Để hiểu vì sao một downstream chậm kéo sập cả những endpoint không liên quan, cần nắm hai thứ: Tomcat có bao nhiêu thread để phục vụ request, và một request giữ thread đó trong bao lâu.

**Cần nhớ:** thread-per-request, `server.tomcat.threads.max` (mặc định 200), định luật Little, cascading failure, bộ ba timeout / bulkhead / circuit breaker, và virtual threads (`spring.threads.virtual.enabled`).

**Tomcat có bao nhiêu thread?** Các giá trị mặc định trong Spring Boot 3.5:

- `server.tomcat.threads.max = 200`: tối đa 200 worker thread xử lý request.
- `threads.min-spare = 10`: luôn giữ sẵn ít nhất 10 worker.
- `max-connections = 8192`: số kết nối Tomcat chấp nhận và theo dõi cùng lúc. Con số này lớn hơn nhiều so với số worker, nghĩa là Tomcat có thể *nhận* nhiều kết nối hơn khả năng *xử lý*.
- `accept-count = 100`: khi đã đủ `max-connections`, hệ điều hành xếp thêm tối đa 100 kết nối vào hàng đợi.

**Một request giữ thread trong bao lâu?** Từ đầu tới cuối, kể cả những lúc nó chỉ ngồi chờ socket của ngân hàng trả lời mà không làm gì. Đây là mô hình **thread-per-request** đã nhắc ở mục 1. Đổi lại, mọi thứ dựa trên `ThreadLocal` đều hoạt động tự nhiên: MDC cho log, `SecurityContextHolder` giữ người dùng đang đăng nhập, transaction của `@Transactional`, `RequestContextHolder` giữ request hiện tại.

**Cần bao nhiêu thread cho một mức tải?** Có một công thức đơn giản gọi là **định luật Little**: số request đang được xử lý cùng lúc `L = λ × W`, trong đó `λ` là số request đến mỗi giây và `W` là thời gian xử lý trung bình một request. Ví dụ 100 request/giây, mỗi cái mất 0,1 giây, thì lúc nào cũng có khoảng 10 request đang chạy, tức 10 worker đang bận. Với pool 200 worker, `L` không được vượt quá 200.

Áp vào bài toán 6.1, với 320 request `GET` (20ms) và 80 request đặt lệnh (gọi ngân hàng) mỗi giây:

| Tình huống | Tính | Worker bận | Kết quả |
|---|---|---|---|
| Bình thường | 320 req/s × 0,02s + 80 req/s × 0,05s | 6,4 + 4 ≈ **10** | Pool dư thừa |
| Ngân hàng chậm lên 2s | 6,4 + 80 × 2 | ≈ **166** | Sát giới hạn, p99 tăng |
| Ngân hàng treo, không timeout | 80 request/s mắc kẹt vĩnh viễn | 80, 160, **200** sau khoảng 2,5 giây | Pool cạn |

Hàng thứ ba là mấu chốt. Khi ngân hàng treo hẳn, `W` của request đặt lệnh thành vô hạn, nên số worker bận không dừng lại ở con số nào mà cứ tăng 80 mỗi giây cho tới khi chạm trần 200.

**Diễn biến sự cố theo thời gian** (trường hợp không đặt timeout):

| Thời điểm | Trạng thái | Giải thích |
|---|---|---|
| t = 0s | Ngân hàng ngừng trả lời | Kết nối TCP vẫn mở nên `connect` thành công, `read` chờ vô hạn. |
| t = 1s | ~80 worker kẹt | Mỗi giây có thêm 80 request đặt lệnh vào và không bao giờ ra. |
| t ≈ 2,5s | 200/200 worker kẹt | Từ đây **không còn thread** cho bất kỳ request nào. |
| t > 2,5s | `GET` đọc lệnh, `/actuator/health` xếp hàng | Tomcat vẫn nhận kết nối (tới 8192) nhưng không có worker xử lý; client thấy timeout dù CPU gần 0%. |
| t ≈ 10–30s | Liveness probe fail, pod bị restart | Pod mới nhận traffic dồn lại, chết nhanh hơn. Các service gọi API này cũng bắt đầu kẹt thread của chúng: lỗi lan ngược lên. |

Hiện tượng lỗi lan từ một downstream ra toàn bộ hệ thống như vậy gọi là **cascading failure** (lỗi dây chuyền). Gốc rễ của nó là một tài nguyên dùng chung, ở đây là pool 200 thread, bị một phụ thuộc chậm chiếm hết. Request `GET` không hề gọi ngân hàng, nhưng chúng cần thread, và thread thì đã hết.

**Làm sao nhận ra khi sự cố đang xảy ra?** Có hai nguồn bằng chứng:

- **Thread dump**, tức ảnh chụp stack của mọi thread tại một thời điểm. Chạy `jcmd <pid> Thread.print > dump.txt` (hoặc `jstack`), rồi đếm các thread tên `http-nio-8080-exec-*`. Bạn sẽ thấy gần như cả 200 thread có **cùng một stack**: trên cùng là lớp đọc socket của JDK (đang chờ dữ liệu), dưới nó là HTTP client (`RestClient`...), và dưới nữa là method gọi ngân hàng. "200 thread cùng đứng ở một chỗ" gần như là chữ ký của bệnh này.
- **Metric.** `tomcat.threads.busy` bằng đúng `tomcat.threads.config.max` (lưu ý Boot chỉ xuất metric thread của Tomcat khi bật `server.tomcat.mbeanregistry.enabled=true`). p99 của `http.server.requests` tăng vọt ở **mọi** URI, không riêng URI gọi ngân hàng. Trong khi đó CPU lại thấp. CPU thấp mà latency cao là dấu hiệu app đang "chờ" chứ không phải đang "tính".

**Sửa thế nào?** Không có một cách duy nhất, mà cần nhiều lớp bảo vệ chồng lên nhau:

1. **Timeout** cho mọi lời gọi ra ngoài. Ví dụ `spring.http.client.connect-timeout=1s` và `spring.http.client.read-timeout=2s` (Boot 3.4+, áp dụng cho `RestClient`/`RestTemplate` tạo từ builder của Boot), hoặc cấu hình trực tiếp trên request factory. Điều nguy hiểm là mặc định của nhiều HTTP client là **không có timeout**. Với timeout 2 giây, theo bảng ở trên, số worker bận tối đa chỉ khoảng 166, app sống sót.
2. **Bulkhead** (vách ngăn, như các khoang kín trên tàu thủy): giới hạn số lời gọi đồng thời tới ngân hàng, ví dụ 40, bằng semaphore của Resilience4j. Request thứ 41 bị từ chối ngay, nên ngân hàng giữ tối đa 40 worker, 160 worker còn lại vẫn phục vụ `GET` bình thường.
3. **Circuit breaker** (cầu dao): khi tỉ lệ lỗi hoặc timeout vượt ngưỡng, cầu dao "ngắt", mọi lời gọi tới ngân hàng bị trả lỗi ngay (503 hoặc dữ liệu dự phòng) trong một khoảng thời gian, rồi mới thử lại dần. Nhờ vậy app không tiếp tục dồn request vào một downstream đang chết.
4. **Health check đúng cách**: liveness probe không được phụ thuộc vào downstream. Nếu không, Kubernetes sẽ restart pod một cách vô ích, vì pod mới cũng gặp đúng downstream đó.

**Ba lớp đầu viết thành code thế nào?** Timeout là cấu hình của HTTP client; bulkhead và circuit breaker thường dùng thư viện Resilience4j (gói `resilience4j-spring-boot3`, cần thêm AOP vì nó hoạt động qua proxy). Đoạn dưới là client gọi ngân hàng trong bài toán 6.1:

```yaml
spring.http.client.connect-timeout: 1s       # Boot 3.4+: áp cho RestClient/RestTemplate tạo từ builder của Boot
spring.http.client.read-timeout: 2s

resilience4j:
  bulkhead.instances.bank:
    max-concurrent-calls: 40                 # tối đa 40 worker được đứng chờ ngân hàng cùng lúc
    max-wait-duration: 0                     # cuộc gọi thứ 41 bị từ chối ngay, không xếp hàng
  circuitbreaker.instances.bank:
    sliding-window-size: 50                  # xét 50 lời gọi gần nhất
    minimum-number-of-calls: 20              # cần ít nhất 20 lời gọi mới bắt đầu tính tỉ lệ lỗi
    failure-rate-threshold: 50               # >= 50% lỗi/timeout thì ngắt
    wait-duration-in-open-state: 30s         # ngắt 30 giây rồi cho thử lại vài lời gọi
```

```java
@Service
public class BankLimitClient {
    private final RestClient restClient;

    public BankLimitClient(RestClient.Builder builder) {          // builder do Boot inject: đã có timeout + metric
        this.restClient = builder.baseUrl("https://bank.example.com").build();
    }

    @Bulkhead(name = "bank")
    @CircuitBreaker(name = "bank", fallbackMethod = "limitUnavailable")
    public Limit checkLimit(String account) {
        return restClient.get().uri("/limits/{acc}", account).retrieve().body(Limit.class);
    }

    private Limit limitUnavailable(String account, Throwable ex) { // chạy khi lỗi, timeout, bị bulkhead từ chối hoặc cầu dao đang ngắt
        throw new ServiceUnavailableException("Bank limit service unavailable");  // exception của bạn, advice map sang 503
    }
}
```

Đi qua kịch bản ngân hàng treo với cấu hình này: mỗi lời gọi chỉ giữ worker tối đa 1 + 2 giây rồi ném lỗi timeout; trong lúc đó không bao giờ có quá 40 worker đứng chờ ngân hàng, lời gọi thứ 41 bị từ chối ngay và đi vào fallback; khi đã có ít nhất 20 lời gọi và một nửa trong số đó thất bại, cầu dao ngắt và trong 30 giây mọi lời gọi đi thẳng vào fallback mà không chạm tới mạng. Kết quả là 160 worker còn lại luôn rảnh cho `GET` và health check. Lưu ý thêm: vì Resilience4j dùng proxy, method có annotation phải được gọi từ **bean khác**, giống `@Transactional`.

> 📎 **Để tra mã nguồn (không cần thuộc):** annotation là `io.github.resilience4j.bulkhead.annotation.Bulkhead` và `io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker`; property timeout của Boot nằm ở `HttpClientProperties` (prefix `spring.http.client`).

**Virtual threads có giải quyết được không?** Từ Java 21 và Boot 3.2, bạn có thể bật `spring.threads.virtual.enabled=true`. **Virtual thread** là thread nhẹ do JVM quản lý, không ứng với một thread của hệ điều hành, nên tạo hàng triệu cái cũng được. Khi bật cờ này, Boot chỉ làm một việc: thay executor (bộ cấp thread) của Tomcat bằng một executor tạo virtual thread. Từ đó mỗi request chạy trên một virtual thread mới, tên dạng `tomcat-handler-N`, và cấu hình `threads.max` không còn tác dụng (javadoc của chính property này ghi rõ: "doesn't have an effect if virtual threads are enabled").

**Nếu muốn nhìn trong mã nguồn** (nguyên văn, `spring-boot-autoconfigure` 3.5.16; để đối chiếu, không cần nhớ):

```java
public class TomcatVirtualThreadsWebServerFactoryCustomizer
        implements WebServerFactoryCustomizer<ConfigurableTomcatWebServerFactory>, Ordered {
    @Override
    public void customize(ConfigurableTomcatWebServerFactory factory) {
        factory.addProtocolHandlerCustomizers(
                (protocolHandler) -> protocolHandler.setExecutor(new VirtualThreadExecutor("tomcat-handler-")));
    }
    ...
}
```

> 📎 **Để tra mã nguồn (không cần thuộc):** các giá trị mặc định của Tomcat nằm trong `ServerProperties`; stack thread kẹt trong dump thường có `sun.nio.ch.NioSocketImpl.read` (hoặc `park`) ở trên cùng, qua `HttpURLConnection`/`HttpClient`; executor virtual thread là `VirtualThreadExecutor`.

Điều làm virtual thread khác biệt là cách nó chờ. Virtual thread thực chất chạy "nhờ" trên một số ít thread hệ điều hành thật gọi là **carrier thread** (mặc định số lượng bằng số core CPU). Khi virtual thread phải chờ socket, JVM **tháo** (unmount) nó ra khỏi carrier, và carrier đi chạy virtual thread khác. Chờ I/O vì vậy gần như không tốn gì, và giới hạn 200 biến mất.

Nhưng virtual threads **không chữa** được cascading failure. Nó chỉ **dời** nút cổ chai sang chỗ khác:

- **Request kẹt vẫn tích tụ.** Giờ không phải 200 mà là hàng chục nghìn virtual thread, mỗi cái vẫn giữ bộ nhớ, socket và các tài nguyên khác. Timeout và bulkhead vẫn cần như cũ.
- **Nút cổ chai chuyển sang connection pool của DB.** HikariCP mặc định chỉ có 10 connection (`maximumPoolSize = 10`) và chờ tối đa 30 giây để lấy connection (`connectionTimeout = 30s`). Nếu 10.000 virtual thread cùng cần DB, 9.990 cái phải xếp hàng, và sau 30 giây sẽ nhận `SQLTransientConnectionException: HikariPool-1 - Connection is not available, request timed out after 30000ms`.
- **Pinning** (Java 21 tới 23). Virtual thread nào block khi đang ở trong khối `synchronized` sẽ bị "ghim" vào carrier, không tháo ra được. Nếu mọi carrier đều bị ghim, app đứng hẳn. Java 24 (JEP 491) đã sửa pinning do `synchronized`, nhưng lời gọi native vẫn gây ghim.

### 6.3. Vì sao thiết kế như vậy — trade-off

**Vì sao Tomcat chọn thread-per-request?** Mô hình này đổi hiệu quả lấy sự đơn giản. Code viết tuần tự từ trên xuống, stack trace đọc được, debugger dừng được ở bất kỳ dòng nào, và `ThreadLocal` dùng được. Chi phí là mỗi thread hệ điều hành (gọi là **platform thread**, để phân biệt với virtual thread) tốn bộ nhớ cho stack (mặc định khoảng 1MB không gian địa chỉ trên Linux 64-bit) và tốn chi phí chuyển đổi giữa các thread (context switch). Vì vậy pool phải có giới hạn, và chính giới hạn đó là thứ bị cạn. Tăng `threads.max` lên 2000 chỉ dời ngưỡng ra xa, tốn thêm bộ nhớ và context switch, và vẫn cạn nếu downstream treo đủ lâu.

**Có những cách nào thoát khỏi giới hạn này?** Có ba con đường:

1. **Async MVC**: controller trả `DeferredResult` hoặc `CompletableFuture`, worker được trả về pool trong lúc chờ. Nhược điểm là code phức tạp hơn, và `ThreadLocal` không tự đi theo sang thread khác.
2. **WebFlux**: không thread nào phải ngồi chờ I/O. Nhưng toàn bộ stack, từ HTTP client tới driver DB, phải non-blocking (mục 8).
3. **Virtual threads**: giữ nguyên code blocking quen thuộc, để JVM lo phần non-blocking bên dưới.

Với ứng dụng CRUD thông thường, phương án 3 thường thắng vì chi phí thay đổi code gần như bằng không.

**Timeout là một quyết định nghiệp vụ, không chỉ là kỹ thuật.** Đặt read timeout 2 giây nghĩa là bạn chấp nhận báo lỗi cho người dùng thay vì để họ chờ lâu hơn. Timeout này cũng phải nhỏ hơn timeout của client đang gọi mình. Nếu không, có lúc mình vẫn đang chờ downstream thì client đã bỏ đi và gửi lại request, làm tải tăng gấp đôi.

### 6.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: chính là kịch bản 6.1.** Chẩn đoán và sửa như đã trình bày ở trên. Để phòng ngừa: mọi HTTP client phải có timeout, và điều này phải được kiểm tra trong code review. Hãy tạo client từ builder do Boot inject, để có sẵn metric `http.client.requests` tách theo từng downstream, rồi đặt alert trên p99 của từng cái.

**Sự cố 2: bật virtual threads xong, lỗi `Connection is not available` hàng loạt.**
- Triệu chứng: throughput tăng lúc đầu, rồi xuất hiện hàng loạt lỗi Hikari timeout; metric `hikaricp.connections.pending` (số thread đang chờ connection) tăng vọt.
- Nguyên nhân: trước đó, pool 200 thread vô tình đóng vai một "giới hạn đồng thời" bảo vệ DB, vì không bao giờ có quá 200 request cùng lúc. Bỏ giới hạn đó đi thì pool DB 10 connection trở thành nút cổ chai.
- Sửa: định cỡ pool DB theo năng lực của DB, không theo số thread. Thêm giới hạn đồng thời tường minh (semaphore) cho những đoạn dùng DB nặng. Giảm thời gian giữ connection, đặc biệt là đừng gọi HTTP bên trong một transaction.

**Sự cố 3: app đứng sau khi bật virtual threads trên Java 21.**
- Triệu chứng: CPU thấp, không request nào hoàn tất. Thread dump cho thấy mọi carrier thread (`ForkJoinPool-1-worker-*`) đều đang chạy một virtual thread bị kẹt trong khối `synchronized` có I/O bên trong.
- Chẩn đoán: bật JFR và tìm event `jdk.VirtualThreadPinned`. Trên Java 21 tới 23 có thể chạy thêm cờ `-Djdk.tracePinnedThreads=full` để in stack mỗi khi pinning xảy ra.
- Sửa: lên Java 24 trở lên, hoặc thay `synchronized` bao quanh I/O bằng `ReentrantLock`, và cập nhật thư viện (driver JDBC đời cũ hay dùng `synchronized`).

### 6.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Một request MVC chạy trên mấy thread?**
Mặc định chỉ một: cùng một worker Tomcat chạy từ filter đầu tiên tới khi ghi xong response. Ngoại lệ là async MVC. Khi controller trả `DeferredResult`, `CompletableFuture` hoặc `Callable`, worker được trả về pool, phần việc còn lại chạy ở một thread khác, rồi một ASYNC dispatch hoàn tất response trên một worker (có thể là worker khác lúc đầu). Trong trường hợp đó, MDC và `SecurityContext` không tự đi theo sang thread mới; bạn phải tự truyền, hoặc dùng `TaskDecorator` hay thư viện context propagation.

**Hỏi: Tăng `server.tomcat.threads.max` lên 1000 có giải quyết được không?**
Không, chỉ dời ngưỡng ra xa. Khi downstream treo hẳn, 1000 thread cũng cạn sau vài giây: theo ví dụ ở 6.1, mỗi giây có 80 request kẹt thì khoảng 12,5 giây là hết. Thêm thread còn tốn thêm bộ nhớ và context switch, và có thể đè chết downstream đang yếu vì mở nhiều kết nối hơn tới nó. Giải pháp đúng vẫn là timeout, bulkhead và circuit breaker.

**Hỏi: Bulkhead khác circuit breaker thế nào?**
Bulkhead giới hạn **số lời gọi đồng thời** tới một phụ thuộc, để phụ thuộc đó không chiếm hết tài nguyên dùng chung. Nó có tác dụng cả khi downstream chỉ chậm chứ chưa lỗi. Circuit breaker thì theo dõi **tỉ lệ lỗi hoặc tỉ lệ chậm**, và khi vượt ngưỡng thì ngừng gọi hẳn trong một khoảng thời gian. Việc này cho downstream thời gian hồi phục, và giúp mình trả lỗi nhanh thay vì chờ. Hai cái nên dùng cùng nhau, cộng thêm timeout và retry có giới hạn (chỉ cho thao tác idempotent, có backoff và jitter).

**Hỏi: Với virtual threads có còn nên dùng `ThreadLocal`?**
`ThreadLocal` vẫn hoạt động đúng, mỗi virtual thread có bản riêng. Nhưng khi có hàng trăm nghìn virtual thread, `ThreadLocal` chứa object lớn sẽ tốn rất nhiều bộ nhớ. Thêm nữa, virtual thread không được dùng lại qua pool, nên kiểu "cache theo thread" (như giữ sẵn một `SimpleDateFormat` cho mỗi thread) mất ý nghĩa. Cho nhu cầu chia sẻ ngữ cảnh bất biến, Java có Scoped Values (preview từ Java 21 tới Java 24, chuẩn hóa ở Java 25).

**Hỏi: Có nên pool virtual thread không?**
Không. Virtual thread rất rẻ để tạo, nên cách dùng đúng là mỗi task một thread mới. Nếu mục đích là giới hạn truy cập vào một tài nguyên, hãy giới hạn chính tài nguyên đó (pool connection, semaphore), đừng giới hạn số thread.

### 6.6. Trả lời mẫu

**Bản 30 giây.** "Spring MVC mặc định chạy theo mô hình thread-per-request, với tối đa 200 worker Tomcat, và mỗi request giữ thread của nó kể cả lúc chỉ ngồi chờ I/O. Nếu một downstream treo mà không có timeout, các thread lần lượt bị kẹt, pool cạn, và mọi endpoint khác cũng treo theo dù CPU đang rảnh. Đó là cascading failure. Tôi chặn nó bằng timeout cho mọi lời gọi ra ngoài, bulkhead giới hạn số lời gọi đồng thời tới từng downstream, circuit breaker, và liveness probe không phụ thuộc downstream. Virtual threads làm việc chờ I/O trở nên rẻ, nhưng nút cổ chai sẽ chuyển sang connection pool."

**Bản 2 phút.** "Tomcat trong Boot mặc định có 200 worker, nhận tối đa 8192 kết nối, cộng hàng đợi 100.

Theo định luật Little, số worker bận bằng tốc độ request nhân với thời gian xử lý. Ví dụ 400 request mỗi giây, trong đó 20% gọi ngân hàng mất 50ms, thì chỉ khoảng 10 worker bận.

Nhưng nếu ngân hàng treo mà không có read timeout, mỗi giây có 80 worker bị kẹt vĩnh viễn, và sau khoảng 2,5 giây là hết pool. Lúc đó cả những `GET` không liên quan và health check cũng phải xếp hàng, Kubernetes restart pod, và lỗi lan ngược sang các service đang gọi mình.

Tôi chẩn đoán bằng thread dump: gần 200 thread `http-nio-exec` cùng đứng ở chỗ đọc socket bên dưới HTTP client. Metric thì cho thấy số thread bận bằng mức tối đa trong khi CPU thấp.

Cách sửa gồm nhiều lớp: connect timeout và read timeout, nhỏ hơn timeout của client gọi mình; bulkhead để mỗi downstream chỉ chiếm tối đa một phần worker; circuit breaker để trả lỗi nhanh; và retry có giới hạn, chỉ cho thao tác idempotent.

Virtual threads của Java 21 làm việc chờ I/O gần như miễn phí, vì JVM tháo virtual thread ra khỏi carrier khi nó chờ. Nhưng request kẹt vẫn tích tụ, nút cổ chai chuyển sang Hikari pool vốn mặc định chỉ có 10 connection, và trên Java 21 tới 23 còn phải cẩn thận chuyện pinning trong `synchronized`."

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=WebClientCallsMvcServerTest` — app MVC thật trên cổng ngẫu nhiên; README gợi ý thêm `Thread.sleep(500)` vào controller để so thời gian gọi song song và nối tiếp.

📖 Bản full: [Phần 1, mục 1.6 Threading và async](../06-spring-web/01-spring-mvc-rest-api.md#phần-1-dispatcherservlet-và-luồng-xử-lý-request), [Phần 11: HTTP client và timeout](../06-spring-web/01-spring-mvc-rest-api.md#phần-11-http-client-resttemplate-webclient-restclient-http-interface-openfeign), [WebFlux Phần 13: MVC vs WebFlux vs Virtual Threads](../06-spring-web/02-webflux-reactive.md#phần-13-webflux-vs-mvc-vs-virtual-threads--khi-nào-chọn-gì)

---

## 7. Thiết kế REST: HTTP method, idempotency, phân trang, status code, versioning

**Interviewer muốn kiểm tra gì.** Không còn là "GET dùng để đọc". Câu hỏi thật là: "Thiết kế endpoint thanh toán sao cho client retry không bị trừ tiền hai lần", "API danh sách 50 triệu bản ghi phân trang thế nào", "chọn status code nào và vì sao". Họ muốn thấy bạn hiểu **idempotency** gắn với retry, và giải pháp phải đúng cả khi có request **song song**.

### 7.1. Bài toán cụ thể

Khách bấm "Đặt lệnh mua 200 FPT". Request tới server, lệnh được tạo, nhưng response bị mất do mạng 4G chập chờn. App mobile timeout sau 10 giây và tự retry. Không có cơ chế gì thì khách có **hai lệnh**. Test `IdempotencyTest` của examples tái hiện đúng điều này, output thật:

```
[KẾT QUẢ] không có key: id lần 1 = 5, lần 2 = 6 -> khách bị đặt TRÙNG lệnh
[KẾT QUẢ] cùng key: id lần 1 = 8, retry = 8 -> chỉ một lệnh
[KẾT QUẢ] 16 request song song cùng key -> các id nhận được: [9]
```

### 7.2. Bên trong hoạt động thế nào — đi từng bước

Bài toán ở 7.1 xoay quanh một câu hỏi: gửi lại cùng một request có an toàn không? Để trả lời, trước hết cần hai khái niệm mà chuẩn HTTP định nghĩa cho từng method.

**Cần nhớ:** safe / idempotent (bảng bảy HTTP method), header `Idempotency-Key` + unique constraint ở DB, phân trang offset vs keyset (cursor), status code theo ý "client nên làm gì tiếp" (201 + `Location`, 409, 422, 429 + `Retry-After`), và bốn cách versioning (path, query param, header, media type).

**Safe và idempotent nghĩa là gì?**

- Method **safe** là method không làm thay đổi trạng thái server: GET, HEAD, OPTIONS.
- Method **idempotent** là method mà gửi một lần hay gửi N lần thì **trạng thái cuối cùng của server** vẫn như nhau. Response có thể khác nhau, nhưng trạng thái thì không.

Lấy ví dụ: `PUT /orders/42 {status: CANCELLED}` gửi ba lần thì lệnh vẫn ở trạng thái CANCELLED, nên PUT là idempotent. `DELETE` lần thứ hai trả 404 thay vì 204, nhưng trạng thái server (lệnh đã bị xóa) vẫn y như sau lần đầu, nên DELETE cũng idempotent. GET dĩ nhiên idempotent. Còn POST thì không: gửi ba lần là ba lệnh. PATCH thì tùy nội dung: "đặt status thành X" là idempotent, "tăng số lượng thêm 1" thì không.

Tính chất này quan trọng vì gateway, HTTP client và trình duyệt dựa vào nó để quyết định có **tự động gửi lại** khi lỗi mạng hay không. Với method idempotent, gửi lại là an toàn. Với POST, gửi lại mù quáng là tạo trùng.

**Gom lại thành một bảng cho bảy HTTP method hay dùng.** Interviewer thường hỏi thẳng "method nào safe, method nào idempotent", nên nên thuộc bảng này. Cột cuối là annotation Spring tương ứng và status thường trả, lấy theo API đặt lệnh:

| Method | Safe | Idempotent | Dùng để | Ví dụ với API lệnh | Spring | Status thường gặp |
|---|---|---|---|---|---|---|
| GET | Có | Có | Đọc resource | `GET /orders/42` | `@GetMapping` | 200, 404 |
| HEAD | Có | Có | Như GET nhưng chỉ lấy header | `HEAD /orders/42` | tự có từ `@GetMapping` | 200 |
| OPTIONS | Có | Có | Hỏi server hỗ trợ gì (CORS preflight) | `OPTIONS /orders` | Spring tự xử lý | 200 |
| POST | Không | **Không** | Tạo resource mới, hoặc hành động | `POST /orders` | `@PostMapping` | 201 + `Location`, 202 |
| PUT | Không | Có | Thay **toàn bộ** resource | `PUT /orders/42` | `@PutMapping` | 200, 204 |
| PATCH | Không | Tùy nội dung | Sửa **một phần** | `PATCH /orders/42 {"price":121000}` | `@PatchMapping` | 200, 204 |
| DELETE | Không | Có | Xóa | `DELETE /orders/42` | `@DeleteMapping` | 204, 404 |

Hai hàng đáng để ý: POST là method duy nhất trong bảng **chắc chắn không** idempotent, nên nó là method cần Idempotency-Key ở phần ngay dưới; còn PATCH chỉ idempotent khi nội dung là "đặt giá trị", không phải "cộng thêm" (7.5 có câu hỏi riêng về PUT và PATCH).

**Làm POST trở nên an toàn khi retry bằng Idempotency-Key.** Ý tưởng là để client đánh dấu "các lần gửi này là cùng một ý định". Client sinh một UUID cho mỗi **thao tác** (không phải cho mỗi lần gửi), gửi nó trong header `Idempotency-Key`, và khi retry thì dùng lại đúng key đó. Server ghi nhớ "key này đã ứng với kết quả nào", nên gặp lại key cũ thì trả lại kết quả cũ thay vì tạo mới.

Trong examples, nơi lưu key là một `ConcurrentHashMap`. Điểm mấu chốt là bước "kiểm tra key đã có chưa, chưa có thì tạo lệnh" phải diễn ra **nguyên tử**, tức là không thể có hai thread cùng chen vào giữa. `computeIfAbsent` đảm bảo điều đó (rút gọn từ `OrderService.place`):

```java
IdempotencyRecord rec = idempotency.computeIfAbsent(idempotencyKey, k -> {
    createdNow.set(true);
    return new IdempotencyRecord(req, create(req).id());   // chỉ MỘT thread chạy lambda cho mỗi key
});
if (!createdNow.get() && !rec.request().equals(req)) {
    throw new IdempotencyKeyReusedException(idempotencyKey); // cùng key, body khác -> 422
}
return new PlaceResult(orders.get(rec.orderId()), !createdNow.get()); // replayed=true -> header Idempotent-Replayed
```

Đọc đoạn này theo hai trường hợp:

- **Key chưa có:** `computeIfAbsent` chạy lambda, tạo lệnh mới và lưu cặp (body request, id lệnh) vào map. Biến `createdNow` được bật lên để biết lần này là lần tạo thật. `ConcurrentHashMap` đảm bảo với mỗi key, chỉ một thread được chạy lambda; nếu 16 thread cùng gửi một key, 15 thread còn lại sẽ chờ rồi nhận chung kết quả.
- **Key đã có:** lambda không chạy, `rec` là bản ghi cũ. Code so sánh body mới với body đã lưu. Giống nhau thì đây là retry hợp lệ, trả lại lệnh cũ với cờ `replayed = true` (thành header `Idempotent-Replayed`). Khác nhau thì client đang dùng lại key cho một thao tác khác, đó là lỗi của client, trả 422.

Ba lần gọi liên tiếp sẽ diễn ra như sau:

| Lần | Request | Trạng thái store | Response |
|---|---|---|---|
| 1 | key `7f9c-001`, quantity 200 | chưa có key → lambda chạy, tạo lệnh id 8, lưu `{7f9c-001 → (req, 8)}` | 201, `Idempotent-Replayed: false` |
| 2 (retry) | key `7f9c-001`, quantity 200 | đã có key, body giống | 201, cùng lệnh id 8, `Idempotent-Replayed: true` |
| 3 | key `7f9c-001`, quantity 300 | đã có key, body **khác** | 422 "Idempotency-Key '7f9c-001' was already used with a different request body" |

**Trong production thì sao?** `ConcurrentHashMap` chỉ sống trong một JVM. App thật chạy nhiều instance sau load balancer, và retry có thể rơi vào instance khác. Vì vậy cần một nơi lưu chung, thường là một **bảng DB có unique constraint** trên cột key:

```sql
CREATE TABLE idempotency_key (
  key          VARCHAR(64) PRIMARY KEY,
  user_id      BIGINT       NOT NULL,          -- scope theo user để key của hai user không đụng nhau
  request_hash CHAR(64)     NOT NULL,          -- SHA-256 của body đã chuẩn hóa
  status       VARCHAR(16)  NOT NULL,          -- IN_PROGRESS / COMPLETED
  response     JSONB,
  created_at   TIMESTAMPTZ  NOT NULL           -- dọn theo TTL (ví dụ 24h)
);
```

Luồng xử lý: **insert key trước tiên**, với trạng thái `IN_PROGRESS`, trong cùng transaction với việc tạo lệnh. Giả sử hai request cùng key đến **đúng cùng lúc**. Request thứ hai sẽ bị unique constraint chặn lại khi insert (hoặc khi commit). Transaction của nó rollback, nên không có lệnh thứ hai nào được tạo. Sau đó nó đọc bản ghi đã có: nếu vẫn `IN_PROGRESS` thì trả 409 (đang xử lý), nếu đã `COMPLETED` thì trả lại response đã lưu.

Điểm quan trọng nhất ở đây: **unique constraint của DB là tuyến phòng thủ cuối cùng**. Cách làm "SELECT xem key có chưa, chưa có thì INSERT" mà không có constraint là một race condition check-then-act: hai request cùng SELECT thấy "chưa có", rồi cùng INSERT. Thí nghiệm số 5 trong README của examples cho thấy đúng điều này: thay `computeIfAbsent` bằng `containsKey` rồi `put`, test song song lập tức thấy nhiều id khác nhau.

**Phân trang: offset hay keyset?** Có hai cách lấy "trang tiếp theo", và khác biệt giữa chúng chỉ lộ ra khi dữ liệu lớn. So sánh hai câu SQL:

```sql
-- Offset: trang 10.000, size 20
SELECT * FROM orders ORDER BY created_at DESC, id DESC LIMIT 20 OFFSET 199980;
-- DB phải đọc và bỏ 199.980 dòng rồi mới lấy 20: càng sâu càng chậm.

-- Keyset (cursor): client gửi lại vị trí cuối đã thấy
SELECT * FROM orders
WHERE (created_at, id) < ('2026-12-01 10:00:00', 123456)
ORDER BY created_at DESC, id DESC LIMIT 20;
-- Có index (created_at DESC, id DESC): DB nhảy thẳng tới vị trí, đọc đúng 20 dòng, bất kể sâu bao nhiêu.
```

Với **offset**, client nói "bỏ qua N dòng đầu". DB không có cách nào nhảy thẳng tới dòng thứ N, nên nó phải đọc rồi vứt đi N dòng. Trang càng sâu càng chậm. Với **keyset** (còn gọi là cursor), client nói "lấy các dòng đứng sau dòng cuối cùng tôi đã thấy". Với index phù hợp, DB nhảy thẳng tới vị trí đó và chỉ đọc đúng 20 dòng, dù trang sâu tới đâu.

Offset còn có một lỗi về ngữ nghĩa. Nếu giữa hai lần gọi có một lệnh mới được chèn vào đầu danh sách, mọi dòng bị đẩy lùi một vị trí, và trang 2 sẽ lặp lại dòng cuối của trang 1. Keyset không bị vậy vì nó dựa trên giá trị chứ không dựa trên vị trí. Đổi lại, keyset không nhảy thẳng tới "trang 500" được, nên nó hợp với feed, cuộn vô tận, hay đồng bộ dữ liệu.

Dù chọn kiểu nào, cũng cần ba biện pháp bảo vệ:

- **Giới hạn `size` tối đa**, để client không xin một trang một triệu dòng (examples chặn bằng `MAX_PAGE_SIZE`).
- **Whitelist các field được sort**, để client không sort theo field nhạy cảm hoặc field không có index (examples trả 400 khi gặp `sort=password,asc`).
- **Cân nhắc bỏ `COUNT(*)`**, vì đếm tổng số dòng rất đắt với bảng lớn. Spring Data có `Slice`, chỉ báo "còn trang sau hay không" mà không cần đếm.

**Chọn status code nào?** Interviewer không chỉ hỏi code nào, mà hỏi vì sao. Cách nghĩ đúng là: status code cho client biết **nên làm gì tiếp theo**.

| Code | Khi nào | Vì sao quan trọng |
|---|---|---|
| 201 + `Location` | POST tạo resource | Client biết URL resource mới mà không phải đoán. |
| 202 | Đã nhận, xử lý sau (gửi lệnh lên sàn) | Kèm link theo dõi trạng thái; không giữ kết nối chờ. |
| 204 | DELETE, PUT không trả body | |
| 400 / 422 | Request sai định dạng / đúng định dạng nhưng vi phạm nghiệp vụ | Quan trọng là thống nhất trong hệ thống. |
| 401 / 403 | Chưa xác thực / đã xác thực nhưng không đủ quyền | "Unauthorized" của 401 là tên lịch sử, nghĩa thật là chưa xác thực. |
| 409 | Xung đột trạng thái: hủy lệnh đã hủy (test `OrderApiTest`: lần 2 hủy trả 409), trùng unique, optimistic lock | Client biết phải tải lại rồi quyết định. |
| 412 / 428 | `If-Match` không khớp ETag / bắt buộc gửi `If-Match` | Chống lost update cho PUT/PATCH. |
| 429 + `Retry-After` | Rate limit | Client biết khi nào thử lại. |
| 500 / 502 / 503 / 504 | Bug / downstream lỗi / quá tải / downstream timeout | Gateway và client chỉ retry nhóm này (và 429). |

**Versioning API: có những cách nào?** Câu hỏi "bạn version API thế nào" gần như luôn đi kèm "có mấy cách". **Có bốn cách đặt version, khác nhau ở chỗ version nằm ở đâu trong request:**

1. **Trên URI path:** `/api/v1/orders`, `/api/v2/orders`. Phổ biến nhất, và API đặt lệnh trong file này đang dùng cách này.
2. **Trong query param:** `/api/orders?version=2`.
3. **Trong một header riêng:** `X-API-Version: 2`.
4. **Trong media type của header `Accept`** (còn gọi là content negotiation): `Accept: application/vnd.acme.v2+json`.

Với Spring 6.2 (Boot 3.5), cả bốn cách đều làm bằng điều kiện có sẵn của `@RequestMapping`, không cần thư viện thêm:

```java
@GetMapping("/api/v1/orders/{id}")                                       // 1. path
public OrderV1 getV1(@PathVariable long id) { ... }

@GetMapping(path = "/api/orders/{id}", params = "version=2")             // 2. query param
public OrderV2 getByParam(@PathVariable long id) { ... }

@GetMapping(path = "/api/orders/{id}", headers = "X-API-Version=2")      // 3. header riêng
public OrderV2 getByHeader(@PathVariable long id) { ... }

@GetMapping(path = "/api/orders/{id}", produces = "application/vnd.acme.v2+json")  // 4. media type
public OrderV2 getByMediaType(@PathVariable long id) { ... }
```

Cả bốn dòng đều dựa vào cơ chế tìm handler ở mục 1: lúc khởi động, Spring lưu điều kiện khớp của từng method (path, `params`, `headers`, `produces`), và mỗi request chọn method có điều kiện khớp. Vì vậy hai method cùng path `/api/orders/{id}` vẫn cùng tồn tại được, miễn điều kiện phụ khác nhau.

**Chọn cách nào và vì sao?** Path phổ biến nhất vì gateway route dễ, cache phân biệt được hai version theo URL, log nhìn là biết version, và thử bằng trình duyệt rất tiện; nhược điểm là URL của "cùng một resource" lại khác nhau giữa các version. Header và media type thì "đúng tinh thần REST" hơn (URL chỉ định danh resource), nhưng khó thử nhanh, và cache hay CDN phải được cấu hình `Vary` theo header đó, nếu không sẽ trả nhầm version. Query param nằm giữa, ít được dùng cho API công khai. Dù chọn cách nào, chỉ tăng version khi có thay đổi **phá vỡ tương thích** (xóa hoặc đổi tên field, đổi kiểu, đổi ý nghĩa). Thêm một field optional thì không cần tăng, miễn là client được viết để bỏ qua field lạ (nguyên tắc **tolerant reader**, và Jackson của Boot đã bỏ qua field lạ sẵn, xem 2.4). Spring Framework 7 (Boot 4) có thêm API versioning tích hợp sẵn; với Spring 6, bốn cách trên là cách làm chuẩn.

### 7.3. Vì sao thiết kế như vậy — trade-off

**Vì sao cần Idempotency-Key ở server, sao không bảo client "đừng retry"?** Vì mạng không đáng tin. Khi timeout, client không thể phân biệt "request chưa tới server" với "request đã tới, đã xử lý, nhưng response bị mất trên đường về". Bắt client không retry thì mất độ tin cậy, vì những request chưa tới sẽ không bao giờ được xử lý. Cho retry mà server không khử trùng thì mất tiền. Key phải do client sinh, vì chỉ client mới biết hai lần gửi là **cùng một ý định**.

Cái giá là mỗi request tốn thêm một lần ghi DB, phải có job dọn key cũ theo TTL, và phải định nghĩa rõ thế nào là "cùng body". Thường người ta hash body sau khi chuẩn hóa. Examples có ghi chú một cái bẫy ở đây: `BigDecimal.equals` coi `25000` và `25000.00` là khác nhau, vì nó so cả số chữ số thập phân.

**Offset hay keyset** là đánh đổi giữa sự tiện lợi cho giao diện (nhảy tới trang bất kỳ, biết tổng số trang) với hiệu năng và độ ổn định ở quy mô lớn. Nhiều hệ thống dùng offset cho màn hình quản trị ít dữ liệu, và keyset cho API công khai.

**Vì sao không trả entity JPA trực tiếp ra API?** Vì nó gây ra cả loạt vấn đề:

- Lộ các field nội bộ không nên cho client thấy.
- Khi Jackson chạm vào một quan hệ lazy, hoặc ném `LazyInitializationException` (session đã đóng), hoặc kích hoạt hàng loạt query N+1.
- Quan hệ hai chiều (Order trỏ tới Customer, Customer trỏ lại Order) làm Jackson lặp vô hạn.
- Khi bind ngược từ request vào entity, client có thể gửi thêm field như `role` để tự nâng quyền (lỗi **mass assignment**).
- API bị trói chặt vào schema DB: đổi tên một cột là vỡ client.

DTO (thường viết bằng record) tốn thêm code mapping, nhưng tách được hai thứ vốn thay đổi theo nhịp khác nhau: schema DB và hợp đồng API.

### 7.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: double charge dù đã có Idempotency-Key.**
- Triệu chứng: mỗi tuần có vài giao dịch bị trùng, và lần nào cũng là hai request cách nhau vài mili giây.
- Nguyên nhân: cách triển khai là "SELECT key, chưa có thì xử lý, cuối cùng mới INSERT key" mà **không có unique constraint**; hoặc key được lưu trong cache cục bộ của từng instance, nên hai instance không thấy key của nhau.
- Sửa: dùng nơi lưu chung, có unique constraint, và insert key trước khi xử lý. Truyền tiếp idempotency key xuống nhà cung cấp thanh toán (Stripe, VNPay... đều hỗ trợ) để lớp cuối cùng cũng khử trùng.

**Sự cố 2: API danh sách chậm dần theo thời gian.**
- Triệu chứng: p99 của `GET /orders?page=N` tăng theo N; log slow query đầy câu có `OFFSET` lớn; một job đồng bộ kiểu "đọc hết theo từng trang" chạy mỗi ngày một lâu hơn.
- Sửa: chuyển job và các API lớn sang keyset. Nếu buộc phải giữ offset thì giới hạn độ sâu tối đa client được phép xin.

**Sự cố 3: retry storm (cơn bão retry).**
- Triệu chứng: downstream vừa hồi phục thì lại sập ngay, traffic tới nó gấp 3 tới 4 lần bình thường.
- Nguyên nhân: mọi client đều retry ngay lập tức, cùng một lúc, và ở nhiều lớp chồng lên nhau (app retry, gateway retry, SDK cũng retry). Một request gốc có thể biến thành hàng chục request.
- Sửa: chỉ retry ở một lớp, có giới hạn số lần, dùng **exponential backoff + jitter** (thời gian chờ tăng gấp đôi sau mỗi lần, cộng thêm một khoảng ngẫu nhiên để các client không retry đồng loạt), tôn trọng header `Retry-After`, và chỉ retry thao tác idempotent.

### 7.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Request thứ hai cùng key đến khi request đầu đang xử lý dở thì trả gì?**
Trả 409 Conflict (hoặc 425/429, tùy quy ước của hệ thống) kèm thông báo "đang xử lý, thử lại sau", vì lúc này chưa có response nào để trả lại. Tuyệt đối không xử lý song song thêm một lần nữa. Với cách lưu bằng bảng DB, trạng thái `IN_PROGRESS` cho biết tình huống này. Cần thêm một cơ chế cho `IN_PROGRESS` hết hạn sau một thời gian, phòng khi instance đang xử lý bị chết giữa chừng; nếu không, key đó sẽ kẹt mãi.

**Hỏi: PUT và PATCH khác nhau thế nào?**
PUT thay thế **toàn bộ** resource bằng nội dung gửi lên, nên nó idempotent; field nào không gửi nghĩa là bị xóa hoặc đặt về mặc định. PATCH chỉ cập nhật **một phần**. Có hai định dạng PATCH phổ biến: JSON Merge Patch (RFC 7396) gửi giá trị tuyệt đối nên thường idempotent; JSON Patch (RFC 6902) có các thao tác như `add` vào mảng, gửi hai lần là thêm hai phần tử, nên không idempotent.

**Hỏi: Thiết kế optimistic concurrency cho API cập nhật?**
Mục tiêu là chống **lost update**: hai người cùng sửa một bản ghi, người lưu sau ghi đè mất thay đổi của người trước. Cách làm qua HTTP:

1. Entity có cột `@Version`.
2. `GET` trả version hiện tại trong header `ETag: "7"`.
3. Client gửi lại `If-Match: "7"` khi `PUT`.
4. Server so version. Không khớp nghĩa là đã có người sửa trước, trả 412. API bắt buộc `If-Match` mà client không gửi thì trả 428.

Nếu xung đột chỉ được phát hiện lúc commit (`OptimisticLockException`) thì trả 409. Đừng nhầm với `If-None-Match`, header đó dùng cho cache và trả 304.

**Hỏi: Hành động không phải CRUD như "hủy lệnh" thiết kế URL thế nào?**
Mô hình hóa hành động thành một sub-resource hoặc một resource trạng thái, ví dụ `POST /orders/42/cancellation` (examples dùng cách này), hoặc theo kiểu Google API là `POST /orders/42:cancel`. Tránh kiểu RPC như `POST /cancelOrder?id=42`. Quan trọng nhất là nhất quán trong toàn hệ thống.

**Hỏi: Có nên bọc mọi response trong `{"success": true, "data": ...}`?**
Không nên. Và tuyệt đối không trả `200 {"success": false}` cho lỗi, vì khi đó hệ thống giám sát đếm theo status sẽ thấy 100% thành công, còn cache và cơ chế retry đều hiểu sai. Hãy dùng status code đúng, và ProblemDetail cho body lỗi.

**Hỏi: Richardson Maturity Model là gì, API của bạn ở mức nào, có cần HATEOAS không?**
Đây là thang bốn mức mà Leonard Richardson dùng để đo một API "REST tới đâu". **Có bốn mức:**

0. **Một URL, một method cho mọi thứ:** mọi lời gọi là `POST /api` với tên thao tác trong body, kiểu SOAP hay JSON-RPC.
1. **Có resource:** mỗi thứ có URL riêng (`/orders/42`), nhưng vẫn dùng một method (thường là POST) cho mọi việc.
2. **Dùng đúng HTTP method và status code:** GET để đọc, POST để tạo và trả 201, DELETE để xóa... Đây là mức của gần như mọi "REST API" trong thực tế, kể cả API đặt lệnh trong file này.
3. **HATEOAS** (Hypermedia As The Engine Of Application State): response kèm link tới các hành động tiếp theo được phép, ví dụ một lệnh trạng thái NEW có `"_links": {"cancel": {"href": "/orders/42/cancellation"}}`, còn lệnh đã khớp thì không có link đó. Client đi theo link thay vì tự ghép URL.

Câu trả lời thực tế: phần lớn hệ thống dừng ở mức 2, vì mức 3 tăng kích thước response, và client (mobile, frontend) hầu như vẫn hard-code URL nên ít khi tận dụng được link. HATEOAS đáng cân nhắc cho API công khai, sống lâu, nơi server muốn đổi URL hay luồng nghiệp vụ mà không làm vỡ client. Spring có dự án Spring HATEOAS hỗ trợ việc này.

### 7.6. Trả lời mẫu

**Bản 30 giây.** "GET, PUT, DELETE là idempotent nên retry an toàn, còn POST thì không. Với đặt lệnh hay thanh toán, tôi bắt client gửi `Idempotency-Key`, và lưu key trong một bảng có unique constraint, kèm hash của body và response. Retry thì trả lại response cũ; cùng key mà khác body thì 422; lần đầu còn đang xử lý thì 409. Chính unique constraint là thứ chặn được hai request song song. Với danh sách lớn, tôi dùng keyset thay cho offset, và luôn giới hạn size cùng whitelist các field được sort."

**Bản 2 phút.** "Client không phân biệt được request bị mất với response bị mất, nên với POST tạo lệnh tôi dùng Idempotency-Key, do client sinh cho mỗi thao tác.

Phía server, tôi insert key trước với trạng thái đang xử lý, trong cùng transaction với nghiệp vụ. Key được phân theo user, lưu kèm hash body và response, và có TTL. Retry cùng key thì trả đúng response cũ, có thể kèm header báo đây là bản phát lại. Cùng key khác body là 422. Request trùng đến khi lần đầu chưa xong là 409.

Điểm quan trọng nhất là unique constraint ở DB: hai request song song cùng key thì cái thứ hai fail khi insert và rollback. Kiểm tra rồi mới insert mà không có constraint là race condition. Tôi cũng truyền key xuống payment provider để lớp cuối cùng khử trùng.

Về phân trang, offset sâu buộc DB đọc rồi bỏ đi hàng trăm nghìn dòng, và còn bị lệch khi dữ liệu thay đổi. Nên với API lớn tôi dùng keyset, kiểu `WHERE (created_at, id) < (...)`, kèm index tương ứng.

Status code thì tôi chọn theo việc client sẽ làm gì tiếp: 201 kèm Location, 202 cho xử lý bất đồng bộ, 409 cho xung đột trạng thái, 412 khi If-Match không khớp, 429 kèm Retry-After. Và chỉ retry với 5xx và 429, có backoff và jitter."

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=IdempotencyTest` — retry không key thì trùng lệnh, cùng key trả lệnh cũ, khác body 422, 16 thread song song chỉ một lệnh. `-Dtest=OrderApiTest` cho status 201/404/409/400/500/202 và phân trang có whitelist sort.

📖 Bản full: [Phần 4: ResponseEntity và HTTP status](../06-spring-web/01-spring-mvc-rest-api.md#phần-4-responseentity-và-http-status), [Phần 7: REST design best practices](../06-spring-web/01-spring-mvc-rest-api.md#phần-7-rest-design-best-practices)

---

## 8. WebFlux: event loop và quy tắc không được block

**Interviewer muốn kiểm tra gì.** "Khi nào chọn WebFlux thay MVC?" và "vì sao không được block trong WebFlux?". Người mới nói "WebFlux nhanh hơn". Người hiểu cơ chế nói được event loop là gì, có bao nhiêu thread, và **tính** được một lời gọi JDBC 100ms gây hại bao nhiêu. Người senior đặt WebFlux cạnh MVC + virtual threads và chọn theo bài toán.

### 8.1. Bài toán cụ thể

Team xây một gateway giá chứng khoán bằng WebFlux: nhận 20.000 kết nối SSE từ app, mỗi kết nối đẩy giá realtime. Chạy tốt trên máy 8 core với vài chục MB heap cho thread. Rồi một dev thêm endpoint `GET /api/v1/watchlist/{userId}` gọi repository **JPA** (blocking) mất khoảng 100ms. Giờ cao điểm, **toàn bộ** stream giá bị giật cục, độ trễ đẩy giá từ vài ms lên vài giây, trong khi CPU chỉ 15%.

### 8.2. Bên trong hoạt động thế nào — đi từng bước

Ở MVC, mỗi request có một thread riêng, nên một request chậm chỉ làm hại chính nó. WebFlux hoạt động theo một mô hình hoàn toàn khác, và hiểu mô hình đó là hiểu vì sao 100ms JDBC có thể làm giật cả 20.000 stream.

**Cần nhớ:** event loop (Reactor Netty, số loop = số core, tối thiểu 4), quy tắc "không được block trên event loop", BlockHound, Reactor `Context` thay cho `ThreadLocal`, và hai kiểu viết endpoint: annotated controller và functional endpoint (`RouterFunction`).

**Trước khi vào mô hình thread: code WebFlux trông thế nào?** Người chưa viết WebFlux thường nghĩ nó là một framework hoàn toàn khác. Thực ra phần lớn annotation giống hệt MVC; khác biệt là kiểu trả về (`Mono`/`Flux`, giải thích ở mục 9) và server chạy bên dưới. **Có hai cách viết endpoint trong WebFlux:**

1. **Annotated controller**, giống MVC: vẫn `@RestController`, `@GetMapping`, `@PathVariable`, `@RequestBody`, `@Valid`, `@RestControllerAdvice`. Chỉ khác là method trả `Mono<T>` (0 hoặc 1 kết quả) hoặc `Flux<T>` (nhiều kết quả, có thể là stream).

   ```java
   @RestController
   @RequestMapping("/api/v1/watchlist")
   public class WatchlistController {
       private final WatchlistRepository repo;   // repository reactive (R2DBC), trả Mono/Flux
       private final PriceStream prices;

       @GetMapping("/{userId}")
       public Mono<Watchlist> get(@PathVariable long userId) {
           return repo.findByUserId(userId);     // trả "công thức"; framework subscribe và ghi JSON khi có kết quả
       }

       @GetMapping(path = "/{userId}/prices", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
       public Flux<Price> stream(@PathVariable long userId) {
           return prices.forUser(userId);        // SSE: mỗi phần tử Flux là một event đẩy xuống client
       }
   }
   ```

2. **Functional endpoint**: khai báo route bằng code thay vì annotation. Một bean `RouterFunction` nối URL với một hàm nhận `ServerRequest` và trả `Mono<ServerResponse>`.

   ```java
   @Configuration
   public class WatchlistRoutes {
       @Bean
       RouterFunction<ServerResponse> watchlistRoutes(WatchlistRepository repo) {
           return RouterFunctions.route()
                   .GET("/api/v1/watchlist/{userId}", req -> {
                       long userId = Long.parseLong(req.pathVariable("userId"));
                       return repo.findByUserId(userId)
                               .flatMap(w -> ServerResponse.ok().bodyValue(w))
                               .switchIfEmpty(ServerResponse.notFound().build());
                   })
                   .build();
       }
   }
   ```

Hai cách cho cùng một kết quả và chạy trên cùng một hạ tầng. Annotated controller quen thuộc và hợp với đa số team đến từ MVC. Functional endpoint hợp khi muốn route được khai báo tường minh ở một chỗ, dễ test như một hàm thuần, và không phụ thuộc vào reflection trên annotation (Spring MVC từ 5.2 cũng có kiểu functional này, như mục 1.3 đã nhắc). Ở cả hai cách, method **không** tự chạy truy vấn: nó trả về một `Mono`/`Flux` mô tả việc cần làm, và framework subscribe vào đó. Chính vì code của bạn được chạy khi framework subscribe, trên thread của server, nên câu hỏi "server có bao nhiêu thread và code chạy trên thread nào" trở thành trung tâm của phần dưới.

> 📎 **Để tra mã nguồn (không cần thuộc):** trong WebFlux, vai trò của `DispatcherServlet` do `DispatcherHandler` đảm nhận (cũng dùng `HandlerMapping` / `HandlerAdapter` / `HandlerResultHandler`); route functional được gọi qua `RouterFunctionMapping` và `HandlerFunctionAdapter`.

**Event loop là gì và có bao nhiêu cái?** WebFlux mặc định chạy trên server Reactor Netty. Thay vì một thread cho mỗi request, Netty dùng một số rất ít thread gọi là **event loop**, mỗi thread phục vụ hàng nghìn kết nối cùng lúc. Số event loop bằng số core CPU, tối thiểu 4 (trừ khi bạn đặt system property để đổi). Máy 8 core có **8** event loop, tên `reactor-http-nio-1` tới `reactor-http-nio-8` (trên Linux, khi Netty dùng epoll native thì tên là `reactor-http-epoll-N`). Mỗi kết nối khi mở ra được **gắn cố định** vào một event loop và ở đó suốt đời. Nếu muốn nhìn công thức trong mã nguồn (nguyên văn, reactor-netty 1.2.18; để đối chiếu, không cần nhớ):

```java
// reactor.netty.resources.LoopResources
int DEFAULT_IO_WORKER_COUNT = Integer.parseInt(System.getProperty(
        ReactorNetty.IO_WORKER_COUNT,
        "" + Math.max(Runtime.getRuntime().availableProcessors(), 4)));   // max(số core, 4)
```

Mỗi event loop chạy một vòng lặp vô hạn, có thể hình dung bằng mã giả sau:

```
while (true) {
    events = selector.select();          // hỏi OS: kết nối nào có dữ liệu sẵn sàng / ghi được?
    for (event : events) {
        runHandler(event);               // decode HTTP, chạy pipeline Mono/Flux của bạn, encode response
    }                                    // mỗi handler PHẢI xong trong vài micro/mili giây
    runScheduledTasks();
}
```

Mỗi vòng, loop hỏi hệ điều hành "trong các kết nối của tôi, cái nào có dữ liệu mới hoặc sẵn sàng để ghi?", rồi lần lượt xử lý từng sự kiện. Mô hình này chỉ chạy được nếu **mỗi lần xử lý kết thúc rất nhanh**. Trong lúc loop đang bận với một sự kiện, nó không thể quay lại `select()`, nên mọi kết nối khác của nó phải chờ.

Điều quan trọng nhất: code trong pipeline của controller (các `map`, `flatMap`, `filter`) **mặc định chạy ngay trên event loop thread** đã nhận dữ liệu. Không có "thread riêng cho request" như MVC. Code của bạn chính là một phần của vòng lặp ở trên.

**Một lời gọi blocking gây thiệt hại bao nhiêu?** Quay lại bài toán 8.1. 20.000 kết nối chia đều cho 8 loop, mỗi loop gánh khoảng 2.500 kết nối. Endpoint watchlist gọi JDBC, block 100ms ngay trên event loop:

| Thời điểm | Loop `reactor-http-nio-3` | Hệ quả |
|---|---|---|
| t = 0 | Nhận request watchlist, gọi `repository.findByUserId()` (JDBC) | Thread đứng chờ socket DB. |
| t = 0 → 100ms | Không chạy `select()` | 2.500 kết nối SSE trên loop này **không nhận được tick giá nào**, request mới trên loop này không được đọc. |
| t = 100ms | Trả về, xử lý dồn các sự kiện tồn | Giá đẩy ra thành từng cục. |

Giờ nhân lên với tải giờ cao điểm. Nếu mỗi giây có 80 request watchlist rải đều cho 8 loop, mỗi loop nhận 10 request, mỗi cái block 100ms, tổng cộng 10 × 100ms = **1 giây bị block trong mỗi giây**. Loop gần như không còn thời gian cho việc gì khác, nên giá đẩy ra bị giật hàng giây. Và chỉ cần 8 request blocking xảy ra cùng lúc là cả 8 loop cùng đứng. Đó là lý do CPU chỉ 15%: thread không tính toán gì, chỉ ngồi chờ DB.

So sánh với MVC: Tomcat có 200 worker, một thread block chỉ ảnh hưởng đúng request của nó. WebFlux đánh đổi sự an toàn đó lấy hiệu quả: rất ít thread phục vụ rất nhiều kết nối, với điều kiện **tuyệt đối không block**.

**Có công cụ nào bắt được lỗi block không?** Reactor tự phát hiện được **một** loại: gọi `Mono.block()` hay `Flux.blockFirst()` (hai method chờ đồng bộ để lấy kết quả) trên một thread không được phép block. Reactor đánh dấu một số loại thread là "non-blocking": thread của `Schedulers.parallel()`, `Schedulers.single()` (hai bộ thread dành cho việc tính toán, xem mục 10) và event loop của Netty. Trước khi chờ, `block()` kiểm tra thread hiện tại; nếu là thread non-blocking, nó ném lỗi ngay thay vì chờ. Nếu muốn nhìn trong mã nguồn (nguyên văn, reactor-core 3.7.19; để đối chiếu, không cần nhớ):

```java
// reactor.core.publisher.BlockingSingleSubscriber#blockingGet
final T blockingGet() {
    if (Schedulers.isInNonBlockingThread()) {          // thread hiện tại là parallel/single/event loop?
        throw new IllegalStateException("block()/blockFirst()/blockLast() are blocking, which is not supported in thread " + Thread.currentThread().getName());
    }
    ...
}
```

Output thật của `SchedulersAndBlockingTest`:

```
[KẾT QUẢ] java.lang.IllegalStateException: block()/blockFirst()/blockLast() are blocking, which is not supported in thread parallel-2
```

Nhưng đó là tất cả những gì Reactor tự bắt được. JDBC, `Thread.sleep`, `RestTemplate`/`RestClient`, `Future.get()`, đọc file bằng `java.io` đều **không** bị phát hiện, và đây mới là những thứ hay gây sự cố. Công cụ cho việc này là **BlockHound**: một Java agent cài vào JVM, theo dõi các lời gọi blocking của JDK và ném `BlockingOperationError` khi chúng xảy ra trên thread non-blocking. Nên bật BlockHound trong test, không bật ở production. Cách đúng để gọi code blocking khi bắt buộc phải gọi được trình bày ở [mục 10](#10-publishon-subscribeon-và-cách-bọc-code-blocking).

**Vậy nên chọn MVC, MVC + virtual threads hay WebFlux?** Bảng dưới so sánh ba lựa chọn theo những tiêu chí thường quyết định trong thực tế:

| Tiêu chí | MVC (platform thread) | MVC + virtual threads | WebFlux |
|---|---|---|---|
| Code | Imperative, dễ đọc, dễ debug | Như MVC | Reactive, khó đọc, stack trace khó |
| Chờ I/O | Giữ thread (giới hạn ~200) | Gần như miễn phí | Không giữ thread |
| Thư viện | JDBC/JPA, mọi thứ | Như MVC (lưu ý pinning Java 21–23) | Phải non-blocking: R2DBC, WebClient, reactive Redis/Mongo |
| Backpressure, streaming | Hạn chế | Hạn chế | Có sẵn |
| Kết hợp (song song, timeout, retry, race) | Thủ công | Thủ công / structured concurrency | Operator phong phú |
| `ThreadLocal` (MDC, SecurityContext) | Hoạt động | Hoạt động | Không, dùng Reactor `Context` |

### 8.3. Vì sao thiết kế như vậy — trade-off

**Vì sao WebFlux dùng ít thread như vậy?** Vì thread của hệ điều hành không miễn phí: mỗi cái tốn bộ nhớ cho stack, và CPU tốn công chuyển qua lại giữa chúng (context switch). Mô hình event loop, giống như Node.js hay Nginx, giữ số thread bằng số core. Nhờ vậy CPU luôn bận việc có ích, và bộ nhớ dành cho thread gần như cố định dù có 10 hay 100.000 kết nối. Cái giá là một hợp đồng nghiêm ngặt: "mỗi handler phải xong thật nhanh". Một lần vi phạm ảnh hưởng tới hàng nghìn kết nối, và toàn bộ stack (driver DB, HTTP client, client của cache) đều phải non-blocking.

**Reactive không làm một request chạy nhanh hơn.** Query mất 100ms thì vẫn mất 100ms. Thứ reactive mang lại là **khả năng mở rộng**: phục vụ được tải I/O rất cao với ít tài nguyên, cộng thêm backpressure (mục 11) và khả năng kết hợp nhiều luồng bất đồng bộ. Với tải thấp, hoặc với việc nặng về tính toán CPU, WebFlux chỉ thêm phức tạp mà không đem lại gì.

**Virtual threads đã thay đổi bài toán.** Phần lớn lợi ích "không giữ thread khi chờ I/O" giờ có được với code imperative bình thường. WebFlux chỉ còn rõ lợi thế trong một số trường hợp:

- Streaming: SSE, WebSocket, gateway chuyển tiếp lượng dữ liệu lớn.
- Cần backpressure.
- Kết hợp phức tạp: gọi song song nhiều service, lấy kết quả về nhanh nhất, timeout riêng từng nhánh.
- Hệ thống đã reactive từ đầu tới cuối, như Spring Cloud Gateway bản WebFlux.

Và điều quan trọng nhất: **đừng trộn**. WebFlux mà gọi JDBC khắp nơi là nhận về cái tệ nhất của cả hai thế giới: phức tạp của reactive cộng với rủi ro block event loop.

### 8.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: đúng kịch bản 8.1.**
- Triệu chứng: latency tăng ở **mọi** endpoint, kể cả những endpoint không liên quan; CPU thấp; throughput tụt hẳn xuống.
- Chẩn đoán: trong thread dump, các thread `reactor-http-nio-*` đang đứng ở chỗ đọc socket JDBC hoặc ở `Thread.sleep`, và stack có Hibernate/JDBC. Chạy test tích hợp với BlockHound để nó chỉ ra đúng dòng code gây block.
- Sửa: chuyển sang thư viện non-blocking (R2DBC cho DB, WebClient cho HTTP). Nếu tạm thời buộc phải gọi code blocking, bọc nó bằng `fromCallable` + `subscribeOn(boundedElastic())` (mục 10). Nếu phần lớn code là blocking, hãy cân nhắc quay về MVC + virtual threads.

**Sự cố 2: `IllegalStateException: block()... not supported in thread reactor-http-nio-2`.**
- Nguyên nhân: có người gọi `webClient...block()` bên trong một handler WebFlux, thường là do copy code từ một app MVC sang.
- Sửa: nối tiếp các bước bằng `flatMap`, và trả `Mono` từ controller. Lưu ý rằng trong một app **MVC** có dùng `WebClient`, gọi `block()` là hợp lệ, vì thread Tomcat không bị đánh dấu non-blocking (dù trong trường hợp đó `RestClient` thường hợp hơn).

**Sự cố 3: MDC/traceId mất trong log WebFlux.**
- Nguyên nhân: một request WebFlux có thể nhảy qua nhiều thread khác nhau, trong khi MDC lại dựa trên `ThreadLocal`, nên giá trị đặt ở thread này không có ở thread kia.
- Sửa: dùng Reactor `Context` (giải thích ở 8.5) kèm context propagation, tức Micrometer Context Propagation và `Hooks.enableAutomaticContextPropagation()` (có từ Reactor 3.5.3). Cơ chế này tự chép giá trị từ `Context` vào ThreadLocal mỗi khi một operator chạy, nên MDC lại hoạt động.

### 8.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: App có cả `spring-boot-starter-web` và `spring-boot-starter-webflux` thì chạy server gì?**
Spring Boot chọn **MVC trên Tomcat**. Khi đó starter WebFlux chỉ đem lại `WebClient` và thư viện Reactor. Module examples được cấu hình đúng như vậy, và `application.yml` ghi rõ `spring.main.web-application-type: servlet`. Muốn chạy WebFlux thật thì bỏ starter-web, hoặc đặt `web-application-type: reactive`.

**Hỏi: WebFlux có chạy trên Tomcat được không?**
Được, nhờ cơ chế I/O non-blocking có từ Servlet 3.1. Nhưng mặc định và phổ biến nhất vẫn là Netty. Cách viết code giống nhau, chỉ khác ở mô hình thread bên dưới và hiệu năng.

**Hỏi: Vì sao `ThreadLocal` không dùng được, thay bằng gì?**
Vì một request WebFlux không gắn với một thread. Nó có thể bắt đầu trên event loop, chuyển sang thread `boundedElastic` khi gọi code blocking, rồi quay về một thread Netty khi `WebClient` nhận được response. Giá trị gắn vào ThreadLocal ở bước đầu sẽ không có ở bước sau, hoặc tệ hơn, rò sang một request khác đang dùng chung thread. Thứ thay thế là **Reactor `Context`**: một map bất biến gắn vào **subscription** chứ không gắn vào thread, nên nó đi theo pipeline dù pipeline chạy trên thread nào. Ghi vào bằng `contextWrite`, đọc ra bằng `Mono.deferContextual`. Spring Security bản WebFlux lưu `SecurityContext` trong đó (qua `ReactiveSecurityContextHolder`).

**Hỏi: Virtual threads có "giết" reactive không?**
Không giết, nhưng thu hẹp đất dụng võ của nó. Với CRUD và microservice thông thường, MVC + virtual threads đạt khả năng mở rộng gần bằng reactive mà code đơn giản hơn nhiều. Reactive vẫn mạnh ở streaming, backpressure, kết hợp nhiều luồng bất đồng bộ, và ở những stack đã reactive sẵn.

### 8.6. Trả lời mẫu

**Bản 30 giây.** "WebFlux chạy trên Reactor Netty với số event loop thread bằng số CPU, tối thiểu 4. Mỗi loop phục vụ hàng nghìn kết nối, và code pipeline của mình chạy ngay trên loop đó. Nên block 100ms là mọi kết nối trên loop đó đứng 100ms, và chỉ vài request blocking là cả server tê liệt. MVC thì khác, một thread bị block chỉ ảnh hưởng đúng một request. Tôi chọn WebFlux cho streaming, gateway, khi cần backpressure và khi cả stack non-blocking từ đầu tới cuối. CRUD với JPA thì tôi dùng MVC, cộng virtual threads nếu đã lên Java 21."

**Bản 2 phút.** "Reactor Netty tạo số event loop bằng `max(availableProcessors, 4)`. Mỗi loop lặp lại việc `select` rồi chạy handler cho các kết nối đã sẵn sàng, và các operator của tôi chạy ngay trên đó. Hợp đồng là mỗi handler phải xong rất nhanh.

Lấy ví dụ máy 8 core với 20.000 kết nối SSE, mỗi loop gánh 2.500 kết nối. Một endpoint gọi JPA 100ms ngay trên loop sẽ làm cả 2.500 kết nối đó đứng 100ms. Với 80 request như vậy mỗi giây, mỗi loop bị chiếm gần trọn thời gian, latency của mọi endpoint tăng vọt trong khi CPU vẫn thấp.

Reactor tự chặn `block()` trên thread non-blocking bằng `IllegalStateException`, nhưng JDBC hay `Thread.sleep` thì không; muốn bắt chúng phải dùng BlockHound trong test. Nếu buộc phải gọi code blocking, tôi bọc bằng `fromCallable` và `subscribeOn(boundedElastic)`, nhưng đó chỉ là lối thoát hiểm.

Reactive không làm một request nhanh hơn. Nó tăng khả năng mở rộng dưới tải I/O cao và cho backpressure. Từ Java 21, với CRUD tôi chọn MVC cộng virtual threads vì code đơn giản và dùng được JPA. WebFlux tôi dành cho streaming, gateway, fan-out phức tạp, và không bao giờ trộn WebFlux với JDBC khắp nơi."

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=SchedulersAndBlockingTest` — `block()` trên thread `parallel` bị Reactor chặn. (Module examples là app MVC nên không có event loop Netty chạy thật; xem README phần "Vì sao một module".)

📖 Bản full: [Phần 8: Threading model của WebFlux](../06-spring-web/02-webflux-reactive.md#phần-8-threading-model-của-webflux-netty-event-loop), [Phần 9: Không được block](../06-spring-web/02-webflux-reactive.md#phần-9-không-được-block-blockhound-và-cách-bọc-code-blocking), [Phần 13: WebFlux vs MVC vs Virtual Threads](../06-spring-web/02-webflux-reactive.md#phần-13-webflux-vs-mvc-vs-virtual-threads--khi-nào-chọn-gì)

---

## 9. Mono và Flux: lazy, subscribe, map vs flatMap

**Interviewer muốn kiểm tra gì.** "`Mono` và `Flux` khác nhau thế nào", "nothing happens until you subscribe nghĩa là gì", "`map` và `flatMap` khác nhau thế nào". Đây là nơi lộ rõ ai đã viết code reactive thật: người đó kể được bug "lời gọi HTTP không bao giờ chạy", "gọi API hai lần", "retry không gọi lại".

### 9.1. Bài toán cụ thể

Ba bug thật trong một service dùng `WebClient`:
1. `Mono<Price> p = Mono.just(priceClient.fetchBlocking("FPT")).retry(3);` — service giá lỗi chập chờn, nhưng retry **không bao giờ gọi lại**.
2. `orderMono.map(o -> notificationClient.send(o))` — thông báo **không bao giờ được gửi**, không có lỗi nào.
3. Một `Mono` gọi API tính phí được dùng ở hai chỗ trong pipeline: API tính phí bị gọi **hai lần** cho mỗi request.

### 9.2. Bên trong hoạt động thế nào — đi từng bước

Cả ba bug ở 9.1 có chung một gốc: người viết nghĩ rằng dòng code reactive chạy ngay khi được viết ra, như code Java bình thường. Thực tế không phải vậy, và phần này giải thích vì sao.

**Cần nhớ:** `Mono` / `Flux`, lazy (lắp ráp vs subscribe), `map` vs `flatMap` (và `concatMap`), `Mono.just` vs `fromCallable` / `defer`, cold vs hot và `cache()`.

**Mono và Flux là gì?** `Mono<T>` là một luồng phát ra 0 hoặc 1 phần tử rồi kết thúc (complete), hoặc kết thúc bằng lỗi (error). `Flux<T>` phát ra từ 0 tới N phần tử, có thể vô hạn. Cả hai đều là `Publisher`, tức "nguồn phát dữ liệu" theo đặc tả Reactive Streams.

**Điều quan trọng nhất: chúng lazy.** Một pipeline reactive có hai thời điểm tách biệt, và phải phân biệt được hai thời điểm này thì mới hiểu được các bug ở trên:

- **Lúc lắp ráp (assembly time).** Khi bạn viết `.map(...)`, `.flatMap(...)`, mỗi lời gọi chỉ tạo ra một object mô tả bước đó, bọc quanh bước trước. Kết quả là một "công thức" chưa được nấu. Chưa có dữ liệu nào chảy, chưa có lời gọi mạng nào xảy ra.
- **Lúc đăng ký (subscription time).** Khi có ai đó gọi `subscribe`, tín hiệu đăng ký đi **ngược lên** từng bước cho tới nguồn. Lúc đó nguồn mới bắt đầu phát, và dữ liệu chảy **xuôi xuống** qua từng bước.

Trong WebFlux, **framework** là bên subscribe vào `Mono`/`Flux` mà controller trả về. Code phía server gần như không bao giờ phải tự gọi `subscribe()`. Gọi tay là kiểu "bắn rồi quên": bạn mất cơ chế xử lý lỗi, mất khả năng tự hủy khi client ngắt kết nối, và mất `Context` của request.

**Bug 1: `Mono.just` tính giá trị ngay lập tức.** Đây là quy tắc của chính Java chứ không phải của Reactor: đối số được tính xong rồi mới gọi method. Vì vậy `Mono.just(callPriceService())` gọi service **ngay lúc lắp ráp**, đúng một lần, trên thread hiện tại (có thể là event loop). `Mono.just` chỉ nhận về giá trị đã tính sẵn. Output thật của `MonoFluxBasicsTest` cho thấy rõ, qua một bộ đếm `calls` tăng mỗi lần service được gọi:

| Dòng code | Bộ đếm `calls` sau dòng đó | Giải thích |
|---|---|---|
| `Mono<String> lazy = Mono.fromCallable(() -> callPriceService(calls));` | 0 | Chỉ là "công thức". |
| `Mono<String> eager = Mono.just(callPriceService(calls));` | **1** | Gọi ngay khi khai báo, dù chưa ai subscribe. |
| `StepVerifier.create(lazy).expectNext("FPT=120000").verifyComplete();` | 2 | Subscribe `lazy` thì callable mới chạy. |

```
[KẾT QUẢ] Mono.just tính ngay lúc khai báo, Mono.fromCallable chỉ chạy khi subscribe; eager=FPT=120000
```

Giờ hiểu vì sao `retry` vô dụng ở bug 1. `retry(n)` hoạt động bằng cách **subscribe lại** từ đầu khi gặp lỗi. Nếu nguồn là `Mono.just(giáTrịĐãTính)`, subscribe lại chỉ phát lại đúng giá trị (hoặc lỗi) đã có từ trước, chứ không gọi service thêm lần nào. Với nguồn lazy thì khác hẳn. Test `loiLaSignal_onErrorResume_retry_timeout` dùng `Mono.fromCallable(...)` ném lỗi ở hai lần đầu; `retry(2)` subscribe lại, callable chạy lại, và lần thứ ba trả `"FILLED"`, bộ đếm `attempts = 3`.

Cách sửa bug 1: `Mono.fromCallable(() -> priceClient.fetchBlocking("FPT")).subscribeOn(boundedElastic()).retry(3)`. Tốt hơn nữa là dùng `WebClient`, vốn đã trả về `Mono` lazy sẵn.

**Bug 2: dùng `map` với một hàm trả về `Mono`.** Hai operator này dành cho hai loại hàm khác nhau:

- `map` dành cho hàm **đồng bộ** `T -> R`: nhận một giá trị, trả ngay một giá trị.
- `flatMap` dành cho hàm `T -> Publisher<R>`: nhận một giá trị, trả về một `Mono`/`Flux` khác (gọi là publisher bên trong, **inner**). `flatMap` sẽ **subscribe** vào inner đó và đưa các phần tử của nó ra ngoài thành một luồng phẳng.

Ba dòng code trong test của examples cho thấy khác biệt:

```java
Mono<Integer> qty           = Mono.just("FPT").map(String::length);                       // 3
Mono<String>  price         = Mono.just("FPT").flatMap(sym -> Mono.just(sym + "=120000")); // "FPT=120000"
Mono<Mono<String>> wrong    = Mono.just("FPT").map(sym -> Mono.just(sym + "=120000"));     // phát ra một Mono!
```

Nhìn kiểu của `wrong`: `Mono<Mono<String>>`. Giá trị nó phát ra là **một object `Mono`**, và không ai subscribe vào object đó cả. Nếu `Mono` bên trong là `notificationClient.send(o)`, request HTTP **không bao giờ được gửi**, vì WebClient chỉ gửi khi có người subscribe. Không lỗi, không log, chỉ là không có gì xảy ra. Đó chính là bug 2.

Quy tắc để nhớ: hễ hàm của bạn trả về `Mono`/`Flux` (gọi DB, gọi HTTP) thì **luôn** dùng `flatMap` (hoặc `concatMap`, `then`...), không bao giờ dùng `map`.

**Trên Flux, `flatMap` và `concatMap` khác nhau thế nào?** Cả hai đều subscribe vào inner, nhưng khác nhau ở chỗ subscribe **cùng lúc** hay **lần lượt**. Test dưới dùng virtual time (thời gian giả lập, để test chạy tức thì) và cho phần tử `i` mất `i` giây để xử lý:

| Operator | `Flux.just(3, 1, 2)` phát ra | Tổng thời gian | Giải thích |
|---|---|---|---|
| `flatMap` | 1 (giây 1), 2 (giây 2), 3 (giây 3) | **3s** | Subscribe cả ba inner cùng lúc, ai xong trước phát trước: song song, không giữ thứ tự. |
| `concatMap` | 3 (giây 3), 1 (giây 4), 2 (giây 6) | **6s** | Inner trước complete mới subscribe inner sau: tuần tự, giữ thứ tự. |
| `flatMapSequential` | 3, 1, 2 | 3s | Song song nhưng giữ kết quả về sớm trong buffer để phát đúng thứ tự nguồn. |

Vì `flatMap` chạy song song, câu hỏi tiếp theo là: song song tối đa bao nhiêu? Nếu bạn không truyền tham số concurrency, mặc định là **256** (chỉnh được bằng system property `reactor.bufferSize.small`, tối thiểu 16). Nghĩa là một `Flux` gồm 10.000 id, gọi `flatMap(id -> webClient...)`, sẽ bắn tới 256 request đồng thời sang downstream. Con số này dễ làm sập một service phía sau không chuẩn bị cho tải đó (xem sự cố 2 ở 9.4).

> 📎 **Để tra mã nguồn (không cần thuộc):** hằng số mặc định là `Queues.SMALL_BUFFER_SIZE`, reactor-core 3.7.19 tính bằng `Math.max(16, Integer.parseInt(System.getProperty("reactor.bufferSize.small", "256")))`.

**Bug 3: một publisher "cold" bị subscribe hai lần.** `Mono`/`Flux` tạo từ `fromCallable`, `defer` hay `WebClient` đều là **cold**: **mỗi** subscriber khiến nguồn chạy lại từ đầu. Test `cold_moiSubscriberChayLai_cache_chiChayMotLan` minh họa: subscribe một `Mono` cold hai lần thì `calls = 2`; thêm `.cache()` thì `calls = 1`, vì `cache()` chạy nguồn một lần rồi phát lại kết quả đã lưu cho subscriber đến sau.

Bug 3 xảy ra khi dùng cùng một biến `Mono` ở hai nhánh của pipeline, ví dụ `Mono.zip(fee, fee.map(...))`. Trông như dùng lại một kết quả, nhưng thực ra là hai lần subscribe, tức hai lần gọi API tính phí. Cách sửa: thêm `.cache()` (hoặc `share()` nếu muốn biến thành hot), hoặc tổ chức lại pipeline để gọi một lần rồi `map` trên kết quả đó.

> 💡 Liên hệ .NET: `Task` của C# là **eager/hot**: gọi `GetPriceAsync()` là request đã đi, `await` hai lần không gọi lại. `Mono` là **lazy/cold**: không subscribe thì không chạy, subscribe hai lần thì chạy hai lần. Đây là khác biệt gây nhiều bug nhất khi chuyển từ .NET.

### 9.3. Vì sao thiết kế như vậy — trade-off

**Vì sao Reactor chọn lazy?** Vì lazy biến pipeline thành một "công thức" có thể chạy lại. Các operator như retry, repeat, timeout đều hoạt động bằng cách subscribe lại hoặc hủy subscription, và điều đó chỉ có nghĩa khi việc thực thi tách rời khỏi việc khai báo. Lazy còn cho phép **hủy**: khi client ngắt kết nối, framework hủy subscription, và những lời gọi DB hay HTTP chưa bắt đầu sẽ không bao giờ chạy. Cái giá là những bug như ở 9.1, và người viết phải luôn nhớ rằng "gọi một method trả về Mono" không đồng nghĩa với "thực thi việc đó".

**Vì sao `flatMap` mặc định chạy song song?** Vì mục đích chính của reactive là không phải chờ tuần tự. Cái giá là mất thứ tự và có thể dồn tải lên downstream. Đó là lý do Reactor cung cấp cả `concatMap` lẫn tham số concurrency để bạn tự điều chỉnh.

### 9.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: side effect "biến mất".** Đây là bug 2, hoặc biến thể của nó: `doOnNext(o -> repo.save(o))` với repository reactive trả về `Mono` mà không ai subscribe. Triệu chứng là không lỗi, không log, nhưng dữ liệu không được ghi. Cách phát hiện: viết test bằng `StepVerifier` có kiểm tra side effect, và khi code review thì tìm những chỗ `map` hoặc `doOnNext` gọi method trả `Mono`. Cách sửa: dùng `flatMap` hoặc `then`.

**Sự cố 2: downstream bị dội 256 request đồng thời.** Triệu chứng: ngay khi job xử lý một danh sách lớn chạy, service phía sau trả 429/503, hoặc connection pool của `WebClient` cạn (`PoolAcquirePendingLimitException`). Cách sửa: giới hạn concurrency theo năng lực của downstream, ví dụ `flatMap(fn, 8)`, kết hợp với `limitRate`.

**Sự cố 3: `switchIfEmpty(loadFromDb(key))` gọi DB cả khi cache đã có dữ liệu.** Lại là quy tắc của Java: đối số `loadFromDb(key)` được tính ngay lúc lắp ráp, bất kể cache có trống hay không. Nếu `loadFromDb` làm gì đó ngay khi được gọi (ghi log, tăng counter, gọi đồng bộ) thì việc đó luôn xảy ra. Cách sửa: `switchIfEmpty(Mono.defer(() -> loadFromDb(key)))`, để việc tạo `Mono` cũng được trì hoãn tới khi thật sự cần.

### 9.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `Mono.just`, `Mono.fromCallable`, `Mono.defer` khác nhau thế nào?**
- `just` nhận một giá trị **đã tính sẵn**, tức là eager.
- `fromCallable` nhận một hàm và chỉ chạy hàm đó khi có subscribe. Nếu hàm ném exception, exception được chuyển thành tín hiệu `onError`. Dùng để bọc một lời gọi đồng bộ.
- `defer` cũng chạy khi subscribe, nhưng hàm của nó trả về **một `Mono` khác** chứ không phải giá trị. Dùng để trì hoãn chính việc *tạo* `Mono`, ví dụ nhánh dự phòng trong `switchIfEmpty`. Mỗi subscriber nhận một `Mono` mới tinh.

**Hỏi: `Mono.zip` có gì cần cẩn thận?**
`zip` subscribe vào tất cả các nguồn cùng lúc (chạy song song, giống `Task.WhenAll` bên .NET), nên tổng thời gian bằng thời gian của nguồn chậm nhất. Có hai bẫy. Nếu **một nguồn rỗng** (complete mà không phát phần tử nào), cả `zip` cũng **complete rỗng** mà không báo lỗi gì, rất dễ bị bỏ sót. Nếu một nguồn lỗi, `zip` lỗi theo và hủy các nguồn còn lại.

**Hỏi: Lỗi trong reactive xử lý thế nào? Có dùng try/catch được không?**
Không dùng try/catch được. Lỗi trong reactive là một **tín hiệu** (`onError`) chảy xuôi theo pipeline, chứ không phải exception ném lên stack của bạn. Lúc lỗi xảy ra, đoạn code khai báo pipeline đã chạy xong từ lâu, nên try/catch bọc quanh nó vô dụng. Thay vào đó dùng các operator: `onErrorResume` (chuyển sang một publisher dự phòng), `onErrorReturn` (trả giá trị mặc định), `onErrorMap` (đổi sang loại lỗi khác), `retryWhen(Retry.backoff(...))`, `timeout`. Sau tín hiệu `onError`, luồng kết thúc và không còn phần tử nào nữa.

**Hỏi: Hot và cold khác nhau?**
Với nguồn **cold**, mỗi subscriber nhận toàn bộ dữ liệu từ đầu, vì nguồn chạy lại riêng cho từng subscriber. Lời gọi HTTP hay query DB là cold. Với nguồn **hot**, dữ liệu được phát ra bất kể có ai subscribe hay không, nên subscriber đến muộn chỉ nhận được phần phát sau đó. Tick giá, sự kiện giao diện, `Sinks.many().multicast()` là hot. `share()` hoặc `publish().autoConnect()` biến cold thành hot; còn `cache()` chạy nguồn một lần rồi phát lại kết quả cho mọi subscriber.

**Hỏi: Khi nào được gọi `subscribe()` thủ công?**
Ở những điểm cuối không có framework subscribe hộ: method `main`, trong test (thường dùng `StepVerifier` thay vì gọi tay), hoặc một consumer Kafka reactive khởi động một lần khi app start. Trong handler WebFlux thì không: hãy trả `Mono` về cho framework. Nếu muốn chạy một việc nền tách khỏi request, bạn phải tự lo xử lý lỗi và vòng đời của nó (qua `Disposable`).

### 9.6. Trả lời mẫu

**Bản 30 giây.** "`Mono` phát 0 hoặc 1 phần tử, `Flux` phát từ 0 tới N. Cả hai là Publisher lazy: viết chuỗi operator chỉ là lắp ráp, dữ liệu chỉ chảy khi có người subscribe, và trong WebFlux thì framework subscribe vào giá trị controller trả về. Hàm trả giá trị thường thì dùng `map`, hàm trả `Mono` hay `Flux` thì dùng `flatMap`. Dùng nhầm `map` sẽ ra `Mono<Mono<T>>`, và lời gọi bên trong không bao giờ chạy."

**Bản 2 phút.** "Mono và Flux là Publisher theo đặc tả Reactive Streams, và đều lazy. Lúc lắp ráp, mỗi operator chỉ bọc operator trước nó. Khi có subscribe, tín hiệu đi ngược lên nguồn, rồi dữ liệu mới chảy xuống.

Vì vậy `Mono.just(callRemote())` là một cái bẫy: Java tính đối số ngay, nên lời gọi chạy lúc khai báo, có thể ngay trên event loop, và `retry` sau đó chỉ phát lại giá trị cũ. Phải dùng `fromCallable` hoặc `defer`.

`flatMap` subscribe vào publisher bên trong và làm phẳng kết quả. Nếu dùng `map` cho hàm trả `Mono`, `Mono` bên trong không ai subscribe, WebClient không gửi request, và cũng không có lỗi nào báo cho mình biết.

Trên Flux, `flatMap` mặc định chạy song song tới 256 inner và không giữ thứ tự; `concatMap` chạy tuần tự và giữ thứ tự; `flatMapSequential` chạy song song nhưng vẫn phát theo thứ tự nguồn. Tôi luôn giới hạn concurrency của `flatMap`.

Publisher như WebClient là cold, mỗi subscriber gọi lại từ đầu, nên dùng một `Mono` ở hai nhánh là gọi API hai lần; khi đó tôi dùng `cache()`. Khác biệt lớn nhất so với .NET là `Task` thì eager, còn `Mono` thì lazy."

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=MonoFluxBasicsTest` — `just` chạy ngay còn `fromCallable` lazy, cold vs `cache()`, `map` vs `flatMap`, `flatMap` vs `concatMap` bằng virtual time, retry/timeout.

📖 Bản full: [Phần 3: Project Reactor: Mono và Flux](../06-spring-web/02-webflux-reactive.md#phần-3-project-reactor-mono-và-flux), [Phần 4: Operator hay dùng](../06-spring-web/02-webflux-reactive.md#phần-4-operator-hay-dùng)

---

## 10. publishOn, subscribeOn và cách bọc code blocking

**Interviewer muốn kiểm tra gì.** "`publishOn` và `subscribeOn` khác nhau thế nào?" là câu phân loại rất rõ: người chỉ đọc tài liệu sẽ nói lẫn lộn; người hiểu cơ chế giải thích được bằng **hướng** của tín hiệu (subscribe đi lên, dữ liệu đi xuống) và chọn đúng Scheduler để bọc JDBC.

### 10.1. Bài toán cụ thể

Service WebFlux phải gọi một DAO JDBC cũ `dao.loadReport(id)` (blocking, 200ms) vì chưa kịp chuyển sang R2DBC. Ba dev đề xuất ba cách:
- A: `Mono.just(dao.loadReport(id))`
- B: `Mono.fromCallable(() -> dao.loadReport(id)).publishOn(Schedulers.boundedElastic())`
- C: `Mono.fromCallable(() -> dao.loadReport(id)).subscribeOn(Schedulers.boundedElastic())`

Chỉ một cách đúng. Để biết vì sao, phải biết mỗi operator đổi thread ở **đâu**.

### 10.2. Bên trong hoạt động thế nào — đi từng bước

**Mặc định code reactive chạy trên thread nào?** Reactor không tự tạo thread. Mặc định, code chạy trên **thread đã gọi `subscribe()`**, hoặc trên **thread phát ra tín hiệu** (ví dụ thread Netty vừa nhận response, hay thread hẹn giờ của `Flux.interval`). Muốn chuyển việc sang thread khác, bạn dùng một **Scheduler** (về bản chất là một pool thread) cùng với một trong hai operator dưới đây.

**Cần nhớ:** `subscribeOn` (quyết định nguồn chạy ở đâu), `publishOn` (đổi thread cho phần phía sau), hai Scheduler `boundedElastic()` / `parallel()`, và công thức bọc code blocking: `fromCallable` + `subscribeOn(boundedElastic())`.

Nhớ lại ở mục 9: trong một pipeline có hai chiều tín hiệu. Tín hiệu subscribe đi **lên** từ subscriber tới nguồn, còn dữ liệu đi **xuống** từ nguồn tới subscriber. Hai operator này, mỗi cái tác động lên một chiều.

**`subscribeOn(s)` tác động lên chiều đi lên.** Nó đổi thread của chính việc **subscribe**, và vì nguồn bắt đầu chạy khi được subscribe, nó quyết định **nguồn** chạy trên thread nào. Cụ thể: khi tín hiệu subscribe đi tới `subscribeOn`, nó không đi tiếp lên nguồn ngay trên thread hiện tại. Thay vào đó, việc "subscribe vào nguồn" được giao cho một thread của scheduler. Từ thread đó, tín hiệu đi tiếp lên tới nguồn, và nguồn bắt đầu chạy trên thread đó.

Vì `subscribeOn` tác động lên tín hiệu đang **đi lên** nguồn, đặt nó ở đâu trong chuỗi cũng cho cùng một kết quả: nguồn luôn chạy trên scheduler đó. Nếu có nhiều `subscribeOn`, cái **gần nguồn nhất** thắng, vì nó là cái đổi thread cuối cùng trước khi tín hiệu chạm tới nguồn.

**`publishOn(s)` tác động lên chiều đi xuống.** Nó đổi thread cho các operator đứng **phía sau nó** trong chuỗi. Mỗi phần tử từ phía trên (upstream) đi tới `publishOn` không được chuyển xuống ngay, mà được bỏ vào một hàng đợi. Nếu hàng đợi đầy thì báo lỗi tràn (chi tiết này sẽ quay lại ở mục 11). Sau đó một thread của scheduler lấy phần tử ra khỏi hàng đợi và chạy tiếp phần phía dưới (downstream).

Nói cách khác, `publishOn` là một **trạm trung chuyển**: phía trên vẫn chạy trên thread cũ và chỉ bỏ hàng vào kho; thread của scheduler lấy hàng ra và chạy toàn bộ phần phía dưới. Vì vậy, khác với `subscribeOn`, **vị trí đặt `publishOn` rất quan trọng**, và bạn có thể đặt nhiều cái ở nhiều chỗ để đổi thread nhiều lần.

**Nếu muốn nhìn hai cơ chế này trong mã nguồn** (reactor-core 3.7.19; để đối chiếu, không cần nhớ). `subscribeOn` đẩy việc subscribe sang worker của scheduler:

```java
// MonoSubscribeOn#subscribeOrReturn (nguyên văn phần chính)
public CoreSubscriber<? super T> subscribeOrReturn(CoreSubscriber<? super T> actual) {
    Scheduler.Worker worker = scheduler.createWorker();
    SubscribeOnSubscriber<T> parent = new SubscribeOnSubscriber<>(source, actual, worker);
    actual.onSubscribe(parent);
    try {
        worker.schedule(parent);          // việc "source.subscribe(...)" được đẩy sang thread của scheduler
    }
    ...
    return null;
}
```

`publishOn` bỏ phần tử vào hàng đợi rồi nhờ worker lấy ra:

```java
// FluxPublishOn.PublishOnSubscriber#onNext (rút gọn)
public void onNext(T t) {
    ...
    if (!queue.offer(t)) {                                   // phần tử từ upstream được xếp vào hàng đợi
        error = Operators.onOperatorError(s,
                Exceptions.failWithOverflow(Exceptions.BACKPRESSURE_ERROR_QUEUE_FULL), t, actual.currentContext());
        done = true;                                         // hàng đợi đầy -> lỗi tràn
    }
    trySchedule(this, null, t);                              // worker của scheduler lấy ra và gọi onNext phía dưới
}
```

Output thật của `SchedulersAndBlockingTest` cho thấy cả hai hành vi:

```
[KẾT QUẢ] trước publishOn: main
[KẾT QUẢ] sau publishOn:  parallel-1
[KẾT QUẢ] nguồn: boundedElastic-1
[KẾT QUẢ] map:   boundedElastic-1
```

- **Hai dòng đầu** đến từ một `Flux` có `publishOn(parallel())` ở giữa, được subscribe từ thread `main` của test. Bước đứng trước `publishOn` chạy trên `main`, bước đứng sau chạy trên `parallel-1`. Đúng như hình ảnh trạm trung chuyển.
- **Hai dòng sau** đến từ `Mono.fromCallable(...).map(...).subscribeOn(boundedElastic())`. `subscribeOn` được đặt ở **cuối** chuỗi, vậy mà nguồn vẫn chạy trên `boundedElastic-1`. `map` phía sau cũng chạy ở đó, vì không có `publishOn` nào đổi thread giữa chừng.

Giờ áp vào ba đề xuất ở 10.1, giả sử pipeline được framework subscribe trên event loop `reactor-http-nio-3`:

| Cách | `dao.loadReport` chạy trên | Đánh giá |
|---|---|---|
| A: `Mono.just(dao.loadReport(id))` | `reactor-http-nio-3`, **ngay lúc assembly** | Sai: block event loop 200ms, và chạy kể cả khi không ai subscribe. |
| B: `fromCallable(...).publishOn(boundedElastic())` | `reactor-http-nio-3` (thread subscribe) | Sai: `publishOn` chỉ đổi thread cho phần **sau** nó; callable là nguồn, nằm **trước**. |
| C: `fromCallable(...).subscribeOn(boundedElastic())` | `boundedElastic-N` | **Đúng**: lazy nhờ `fromCallable`, và chính việc subscribe (chạy callable) bị đẩy sang pool dành cho blocking. |

**Nên chọn Scheduler nào?** Reactor có sẵn vài scheduler, mỗi cái được thiết kế cho một loại việc. Chọn sai cũng nguy hiểm như không đổi thread (giá trị mặc định của reactor-core 3.7.19):

| Scheduler | Kích thước | Dùng cho |
|---|---|---|
| `parallel()` | số CPU | Việc CPU-bound **không bao giờ block**; thread được đánh dấu non-blocking. |
| `boundedElastic()` | tối đa `10 × số CPU` thread, mỗi thread hàng đợi tối đa `100000` task, thread rảnh bị thu hồi sau 60s | **Bọc code blocking** (JDBC, file I/O, SDK cũ). "Bounded" nghĩa là dù blocking bùng nổ, số thread vẫn bị chặn. |
| `single()` | 1 thread | Việc nhẹ cần tuần tự. |
| `immediate()` | thread hiện tại | Mặc định trong nhiều operator, test. |
| `Schedulers.elastic()` | đã **xóa** ở Reactor 3.5 | Tạo thread không giới hạn, dễ làm sập app. |

Reactor 3.6+ trên Java 21 có thể cho `boundedElastic` dùng virtual thread bằng system property `reactor.schedulers.defaultBoundedElasticOnVirtualThreads=true`.

> 📎 **Để tra mã nguồn (không cần thuộc):** các giá trị mặc định nằm trong `reactor.core.scheduler.Schedulers` (kích thước `parallel` là hằng `DEFAULT_POOL_SIZE`); `subscribeOn` là `MonoSubscribeOn`/`FluxSubscribeOn`, `publishOn` là `FluxPublishOn`.

### 10.3. Vì sao thiết kế như vậy — trade-off

**Vì sao Reactor tách thành hai operator?** Vì pipeline có hai chiều tín hiệu, và mỗi chiều cần một công cụ riêng. `subscribeOn` lo chiều đi lên: nó quyết định nguồn chạy ở đâu, nên hợp với nguồn blocking. `publishOn` lo chiều đi xuống: sau khi đã có dữ liệu, nó đẩy phần xử lý tiếp theo (ví dụ việc nặng CPU) sang pool khác. Nhờ tách như vậy, người viết thư viện tạo nguồn không cần quyết định thread; người lắp pipeline mới là người quyết định.

**`boundedElastic` là lối thoát hiểm, không phải kiến trúc.** Mỗi lời gọi blocking vẫn chiếm một thread trong suốt thời gian chờ, y hệt như MVC, chỉ khác là thread đó thuộc một pool khác. Trên máy 8 core, pool này có tối đa `10 × 8 = 80` thread, nên quá 80 lời gọi JDBC đồng thời là task phải xếp hàng (tới 100.000 task mỗi thread). Nếu phần lớn code của bạn là blocking, WebFlux + `boundedElastic` vừa phức tạp hơn vừa không tốt hơn MVC. Khi đó hãy chọn MVC + virtual threads.

### 10.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: dùng `publishOn` để "bọc" JDBC** (cách B ở 10.1). Triệu chứng giống mục 8: event loop bị block. Cách phát hiện: bật BlockHound trong test, hoặc in tên thread bên trong callable bằng `Thread.currentThread().getName()`; nếu thấy `reactor-http-nio-*` là đã sai. Cách sửa: đổi sang `subscribeOn`.

**Sự cố 2: dùng `parallel()` cho việc blocking.** Triệu chứng: `Flux.interval`, timeout, `delayElement` bị trễ hàng loạt (vì chúng mặc định chạy trên `parallel`), và mọi việc tính toán khác cũng dừng. Nguyên nhân: `parallel` chỉ có số thread bằng số core, vài lời gọi blocking là chiếm hết. Cách sửa: việc blocking luôn đưa sang `boundedElastic`.

**Sự cố 3: `boundedElastic` bị đầy.** Triệu chứng: latency tăng dần, cuối cùng xuất hiện `RejectedExecutionException` khi hàng đợi vượt giới hạn. Nguyên nhân: hệ thống blocking phía sau chậm, task tích tụ không kịp xử lý. Cách sửa: đặt timeout cho lời gọi blocking, giới hạn concurrency bằng `flatMap(fn, n)`, hoặc chuyển hẳn sang driver non-blocking.

### 10.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Có hai `subscribeOn` trong một chain thì cái nào có hiệu lực?**
Cái gần nguồn nhất. Tín hiệu subscribe đi từ dưới lên: gặp `subscribeOn` phía dưới thì đổi sang thread X, đi tiếp lên gặp `subscribeOn` phía trên thì đổi sang thread Y, rồi mới chạm tới nguồn. Vì vậy nguồn chạy trên Y. Thí nghiệm số 8 trong README của examples minh họa điều này với `subscribeOn(Schedulers.single())`.

**Hỏi: Sau khi `WebClient` nhận response, các operator chạy trên thread nào?**
Trên thread Netty đã nhận response (event loop phía client), vì tín hiệu `onNext` được phát ra từ đó. Nếu phía sau có xử lý nặng CPU, hãy đặt `publishOn(Schedulers.parallel())` ngay trước đoạn đó để không chiếm event loop.

**Hỏi: Xử lý CPU-bound song song thật sự trên nhiều core?**
Dùng `flux.parallel(4).runOn(Schedulers.parallel()).map(heavy).sequential()`. Câu này chia Flux thành 4 "làn" (rail), mỗi làn chạy trên một thread riêng, rồi cuối cùng gộp lại thành một luồng. Cách khác là `flatMap` với `subscribeOn` cho từng inner.

**Hỏi: `subscribeOn` có làm `Flux.range(1, 1000).map(...)` chạy song song không?**
Không. Nó chỉ chuyển việc subscribe sang **một** thread khác. Một subscription vẫn phát phần tử tuần tự, vì đặc tả Reactive Streams cấm gọi `onNext` đồng thời từ nhiều thread. Muốn song song thì cần `parallel().runOn()` hoặc `flatMap` với nhiều inner.

### 10.6. Trả lời mẫu

**Bản 30 giây.** "`subscribeOn` đổi thread của việc subscribe, tức là quyết định nguồn chạy ở đâu. Đặt nó ở đâu trong chuỗi cũng như nhau, và nếu có nhiều cái thì cái gần nguồn nhất thắng. `publishOn` đổi thread cho các operator đứng sau nó, nên vị trí đặt rất quan trọng. Để bọc JDBC trong WebFlux, tôi dùng `Mono.fromCallable(...)` cộng `subscribeOn(Schedulers.boundedElastic())`, không dùng `publishOn` và không dùng `parallel`."

**Bản 2 phút.** "Mặc định Reactor chạy trên thread đã gọi subscribe, hoặc trên thread phát ra tín hiệu, ví dụ thread Netty. Pipeline có hai chiều tín hiệu: subscribe đi lên nguồn, dữ liệu đi xuống.

`subscribeOn` lên lịch chính việc subscribe vào nguồn trên một worker của scheduler, nên nó quyết định nguồn chạy ở đâu, và vị trí của nó trong chuỗi không quan trọng.

`publishOn` thì đặt một hàng đợi ở giữa: phía trên bỏ phần tử vào, worker của scheduler lấy ra và chạy phần phía dưới, nên nó chỉ ảnh hưởng tới những gì đứng sau nó.

Vì vậy với một DAO JDBC, `fromCallable` cộng `publishOn` vẫn chạy callable trên event loop; phải dùng `subscribeOn(boundedElastic)`.

`boundedElastic` mặc định có tối đa 10 lần số CPU thread, mỗi thread hàng đợi 100.000 task, và dành cho việc blocking. `parallel` có số thread bằng số CPU, chỉ dành cho việc tính toán không block. Dù vậy, `boundedElastic` chỉ là lối thoát hiểm; nếu phần lớn code là blocking, tôi chọn MVC với virtual threads."

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=SchedulersAndBlockingTest` — in tên thread trước/sau `publishOn`, `subscribeOn` đặt cuối chuỗi vẫn tác động lên nguồn, `block()` trên thread non-blocking bị chặn, cách bọc code blocking đúng.

📖 Bản full: [Phần 7: Schedulers, publishOn, subscribeOn](../06-spring-web/02-webflux-reactive.md#phần-7-schedulers-publishon-subscribeon), [Phần 9: Không được block](../06-spring-web/02-webflux-reactive.md#phần-9-không-được-block-blockhound-và-cách-bọc-code-blocking)

---

## 11. Backpressure

**Interviewer muốn kiểm tra gì.** "Backpressure là gì?" Câu trả lời định nghĩa là đủ cho mức cơ bản. Mức sâu hơn: nói được cơ chế `request(n)` trong Reactive Streams, thấy được con số `request` thật đi lên nguồn, phân biệt nguồn **chậm lại được** và nguồn **không chậm lại được**, và chọn chiến lược buffer/drop/latest theo nghĩa nghiệp vụ.

### 11.1. Bài toán cụ thể

Service nhận luồng khớp lệnh từ sàn: lúc ATO/ATC có thể 50.000 sự kiện/giây, nhưng ghi vào DB chỉ được 5.000 sự kiện/giây. Không có gì kiểm soát, sự kiện chất đống trong buffer, heap phình, GC chạy liên tục, cuối cùng `OutOfMemoryError` và mất sạch những gì đang giữ trong bộ nhớ. Cùng lúc đó, luồng **giá** đẩy cho app thì người dùng chỉ cần giá mới nhất.

### 11.2. Bên trong hoạt động thế nào — đi từng bước

Bài toán 11.1 là chuyện kinh điển: bên sản xuất nhanh hơn bên tiêu thụ. Để hiểu Reactor giải quyết nó thế nào, cần xem giao thức nền tảng mà Mono và Flux tuân theo.

**Reactive Streams là một giao thức rất nhỏ.** Nó chỉ gồm 4 interface (JDK 9+ cũng có bản sao dưới tên `java.util.concurrent.Flow`):

- `Publisher`: nguồn phát, chỉ có một method `subscribe(Subscriber)`.
- `Subscriber`: bên nhận, nhận bốn loại tín hiệu: `onSubscribe` (đã kết nối), `onNext` (một phần tử), `onError` (lỗi, kết thúc), `onComplete` (hết, kết thúc).
- `Subscription`: kênh điều khiển giữa hai bên, với hai method `request(long n)` ("gửi thêm cho tôi n phần tử") và `cancel()` ("thôi, đừng gửi nữa").
- `Processor`: vừa là Subscriber vừa là Publisher, đứng ở giữa.

**Cần nhớ:** backpressure, `Subscription.request(n)`, `limitRate`, ba chiến lược cho nguồn hot `onBackpressureBuffer(n)` / `onBackpressureDrop` / `onBackpressureLatest`, và phân biệt nguồn chậm lại được / không chậm lại được.

Điểm then chốt nằm ở `request(n)`: publisher chỉ được gửi tối đa số phần tử mà subscriber đã xin. Trình tự trao đổi như sau:

```
Subscriber                         Publisher
    │ ────────── subscribe() ─────────▶ │
    │ ◀──────── onSubscribe(sub) ────── │   chưa có dữ liệu nào chảy
    │ ────────── request(3) ──────────▶ │   "tôi nhận được 3"
    │ ◀──────── onNext(1), (2), (3) ─── │   KHÔNG BAO GIỜ gửi quá số đã xin
    │ ────────── request(…) / cancel() ▶│
    │ ◀──────── onComplete / onError ── │   sau signal kết thúc không còn gì
```

**Backpressure** (áp lực ngược) chính là cơ chế này: consumer chỉ `request` số phần tử nó xử lý kịp, và producer tôn trọng con số đó. Áp lực "đi ngược" từ bên nhận lên bên phát, làm bên phát chậm lại.

Bốn thí nghiệm trong `BackpressureTest` cho thấy con số `request` thật đi lên nguồn, và điều gì xảy ra khi nguồn không chịu chậm lại (output thật):

| Thí nghiệm | Code | Output thật | Giải thích |
|---|---|---|---|
| Xin đúng 3 | `StepVerifier.create(Flux.range(1, 1_000), 0).thenRequest(3).expectNext(1, 2, 3).thenCancel()` | `các lần request lên nguồn: [3]` | Nguồn chỉ sinh 3 phần tử; 997 phần tử còn lại **không bao giờ được tạo**. |
| `limitRate(10)` | `Flux.range(1, 50).doOnRequest(...).limitRate(10).blockLast()` | `limitRate(10) -> request lên nguồn: [10, 8, 8, 8, 8, 8, 8]` | `blockLast` xin vô hạn, nhưng `limitRate` chỉ xin 10, và khi đã tiêu thụ 8 (75% của 10, làm tròn) thì xin thêm 8. Lượng dữ liệu "đang bay" luôn ≤ 10. |
| `onBackpressureDrop` | `Flux.range(1, 100).onBackpressureDrop(dropped::add)`, consumer xin 5 | `onBackpressureDrop: nhận 5, bỏ 95` | Phần tử đến khi downstream chưa xin thì bị bỏ (và báo qua callback); luồng vẫn complete bình thường. |
| `onBackpressureBuffer(10)` | Consumer xin 5 rồi chậm | `onBackpressureBuffer(10): nhận 15 phần tử rồi lỗi: reactor.core.Exceptions$OverflowException: The receiver is overrun by more signals than expected (bounded queue...)` | 5 giao ngay, 10 vào buffer, phần tử thứ 16 tràn: nguồn bị hủy, lỗi overflow được giao sau khi buffer xả hết. |

Vì sao `limitRate(10)` xin 10 rồi sau đó lại xin 8? Vì `limitRate` thực chất dùng lại chính cái hàng đợi của `publishOn` ở mục 10, chỉ là không đổi thread. Hàng đợi xin trước cho đầy (10 phần tử), rồi mỗi khi đã tiêu thụ khoảng 75% thì xin bổ sung đúng chừng đó. Con số được tính là 10 trừ một phần tư của 10 làm tròn xuống, tức `10 - 2 = 8`. Xin theo lô như vậy đỡ tốn hơn xin từng phần tử một, mà lượng dữ liệu đang chờ vẫn không bao giờ vượt quá 10.

> 📎 **Để tra mã nguồn (không cần thuộc):** trong reactor-core 3.7.19, `limitRate(prefetchRate)` là `publishOn(Schedulers.immediate(), prefetchRate)`; ngưỡng xin bổ sung là `prefetch - (prefetch >> 2)`.

**Nguồn nào chậm lại được, nguồn nào không?** Đây là phân biệt quan trọng nhất của mục này.

- **Nguồn chậm lại được** chỉ sinh dữ liệu khi được xin: `Flux.range`, query R2DBC, đọc file, consumer Kafka (vốn chủ động kéo dữ liệu về). Với chúng, `request(n)` tự giải quyết mọi thứ: consumer xin ít thì nguồn sinh ít.
- **Nguồn không chậm lại được** là nguồn **hot**, phát theo nhịp của thế giới bên ngoài: sự kiện khớp lệnh từ sàn qua WebSocket, tick giá, cú click của người dùng. Sàn không thể "khớp lệnh chậm lại" vì service của bạn ghi DB chậm.

Với nguồn hot, khi phần tử đến mà downstream chưa xin, bạn phải quyết định làm gì với nó. Reactor cung cấp các chiến lược sau, và chọn cái nào phụ thuộc vào ý nghĩa nghiệp vụ của dữ liệu:

| Chiến lược | Hành vi | Khi nào dùng |
|---|---|---|
| `onBackpressureBuffer(n)` | Giữ tối đa n phần tử, tràn thì lỗi (hoặc bỏ cũ nhất/mới nhất với `BufferOverflowStrategy`) | Dữ liệu không được mất và đỉnh tải ngắn: khớp lệnh trong vài giây ATO. **Luôn có giới hạn**, buffer vô hạn chỉ dời OOM. |
| `onBackpressureDrop(cb)` | Bỏ phần tử khi downstream chưa xin | Mất vài mẫu không sao: metric, log mẫu. |
| `onBackpressureLatest()` | Chỉ giữ phần tử mới nhất | Chỉ giá trị mới nhất có nghĩa: giá cổ phiếu, vị trí GPS. |
| `limitRate(n)` | Xin theo lô | Kiểm soát lượng "đang bay" với nguồn pull. |

Áp vào bài toán 11.1, hai luồng dữ liệu cần hai cách xử lý khác nhau:

- **Luồng khớp lệnh** không được mất dữ liệu. Thay vì nhận đẩy trực tiếp, ta đọc qua Kafka bằng consumer reactive, vốn chỉ `poll` khi downstream còn xin, nên biến nguồn hot thành nguồn chậm lại được. Phía ghi DB thì ghi theo lô để tăng tốc: `buffer(500)` gom 500 sự kiện thành một lô, rồi `concatMap(batch -> repo.saveAll(batch))` ghi từng lô một, để không có quá nhiều lô ghi song song đè lên DB.
- **Luồng giá** đẩy cho app thì người dùng chỉ cần giá mới nhất, nên dùng `onBackpressureLatest()`: client chậm sẽ bỏ qua các giá cũ và nhận luôn giá mới nhất.

### 11.3. Vì sao thiết kế như vậy — trade-off

**Vì sao `request(n)` mà không phải đẩy hoặc kéo thuần túy?** Có hai cách cổ điển. Đẩy thuần túy (producer cứ gửi) thì nhanh, nhưng consumer chậm sẽ bị ngập. Kéo thuần túy (consumer hỏi từng phần tử một) thì an toàn, nhưng mỗi phần tử tốn một vòng hỏi đáp. `request(n)` là cách lai, cho consumer xin theo lô. Khi consumer nhanh, nó xin `Long.MAX_VALUE` và hệ thống chạy như đẩy thuần túy, không tốn thêm gì. Khi consumer chậm, nó xin ít, và producer tự chậm lại theo. Cái giá là mọi operator ở giữa đều phải tôn trọng giao thức này. Đó là lý do viết một operator reactive tự chế rất khó, và vì sao `Flux.create` bắt bạn chọn một `OverflowStrategy`.

**Backpressure qua mạng thì sao?** Nó phụ thuộc vào giao thức. Với HTTP trên TCP, Reactor Netty chỉ đọc thêm dữ liệu từ socket khi downstream xin. Dữ liệu chưa đọc nằm lại trong bộ đệm nhận của TCP, bộ đệm đầy thì cơ chế flow control của TCP (cửa sổ nhận) tự làm bên gửi chậm lại. RSocket còn đi xa hơn, truyền thẳng `request(n)` qua mạng ở tầng ứng dụng. MVC, kể cả với virtual threads, không có cơ chế này sẵn; bạn phải tự giới hạn bằng semaphore hoặc hàng đợi có giới hạn. Đây là một lý do chính đáng để chọn WebFlux cho bài toán streaming.

### 11.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: `OverflowException` lúc cao điểm.** Triệu chứng: log có `The receiver is overrun by more signals than expected`, và stream bị hủy giữa phiên ATO. Nguyên nhân: một nguồn hot (`Sinks`, `Flux.create` với chiến lược `IGNORE`, `Flux.interval`) phát nhanh hơn consumer mà không có chiến lược backpressure nào. Cách sửa: chọn buffer có giới hạn hợp lý theo đỉnh tải, hoặc drop/latest tùy ý nghĩa nghiệp vụ, đồng thời tăng tốc consumer (ví dụ ghi theo lô).

**Sự cố 2: OOM từ từ vì `onBackpressureBuffer()` không có tham số.** Không truyền giới hạn nghĩa là buffer không giới hạn, và nó nuốt dần bộ nhớ. Heap dump cho thấy đầy object sự kiện nằm trong một hàng đợi của Reactor. Cách sửa: luôn truyền giới hạn, và có metric đếm số phần tử bị drop hay đang nằm trong buffer.

**Sự cố 3: `collectList()` trên một Flux rất lớn.** Gom toàn bộ vào một `List` nghĩa là từ bỏ backpressure: để gom được, Reactor xin vô hạn từ nguồn. Cách sửa: xử lý theo luồng, hoặc theo lô bằng `buffer(n)` hay `window(n)`.

### 11.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `subscribe(System.out::println)` xin bao nhiêu phần tử?**
`Long.MAX_VALUE`, tức không giới hạn. Subscriber tạo từ lambda mặc định không có backpressure. Muốn kiểm soát, hãy dùng `BaseSubscriber` với `hookOnSubscribe(s -> request(n))` như trong test, hoặc chèn `limitRate`.

**Hỏi: Đặc tả cấm gì?**
Bốn quy tắc chính: publisher không được gửi nhiều hơn số đã `request`; các tín hiệu phải đến tuần tự (không được gọi `onNext` đồng thời từ nhiều thread); sau `onError` hoặc `onComplete` thì không còn tín hiệu nào nữa; gọi `request(n)` với `n <= 0` là lỗi. Trong thực tế, nếu bạn dùng `Flux.create` và gọi `sink.next` từ nhiều thread, Reactor tự xếp hàng các lời gọi cho tuần tự. Còn `Flux.generate` thì chỉ cho phát một phần tử trong mỗi lần gọi.

**Hỏi: `publishOn` liên quan gì tới backpressure?**
Nhớ lại hàng đợi bên trong `publishOn` ở mục 10. Hàng đợi đó có `prefetch` mặc định là 256: `publishOn` xin trước 256 phần tử từ phía trên, rồi xin bổ sung khi đã tiêu thụ 75%. Nếu phía trên không tôn trọng con số đó và gửi quá, hàng đợi tràn và ném lỗi overflow, đúng nhánh "hàng đợi đầy" trong mã nguồn đã xem ở mục 10.

**Hỏi: Kafka consumer reactive làm backpressure thế nào?**
Reactor Kafka chỉ `poll` khi downstream còn xin, và tạm dừng (pause) các partition khi downstream chưa xin. Nhờ vậy tốc độ đọc từ Kafka tự khớp với tốc độ xử lý. Kết hợp với việc chỉ commit offset sau khi xử lý xong một lô, để không mất dữ liệu nếu app crash giữa chừng.

### 11.6. Trả lời mẫu

**Bản 30 giây.** "Backpressure là cơ chế để consumer báo cho producer biết nó xử lý được bao nhiêu, thông qua `Subscription.request(n)` trong Reactive Streams. Producer không bao giờ gửi quá số đã xin, nên consumer chậm không bị ngập và không bị OOM. Với những nguồn không chậm lại được như tick giá, tôi chọn `onBackpressureBuffer` có giới hạn, `Drop`, hoặc `Latest`, tùy dữ liệu có được phép mất hay không, và dùng `limitRate` để xin theo lô."

**Bản 2 phút.** "Reactive Streams gồm Publisher, Subscriber, Subscription và Processor. Sau `onSubscribe`, chưa có dữ liệu nào chảy cho tới khi subscriber gọi `request(n)`, và publisher không bao giờ gửi quá n.

Trong test, xin 3 phần tử từ `Flux.range(1, 1000)` thì nguồn chỉ nhận đúng một lần `request(3)`, và 997 phần tử còn lại không bao giờ được tạo ra. `limitRate(10)` biến nhu cầu vô hạn thành các lô 10, rồi 8, 8..., vì nó xin bổ sung khi đã tiêu thụ 75%.

Nguồn kiểu kéo như R2DBC hay Kafka consumer tự chậm lại theo nhu cầu. Còn nguồn hot như sự kiện từ sàn hay tick giá thì phải chọn chiến lược: buffer có giới hạn cho dữ liệu không được mất và đỉnh tải ngắn, drop cho metric, latest cho giá. Buffer không giới hạn chỉ dời OOM ra sau chứ không tránh được.

Qua mạng, Reactor Netty chỉ đọc socket khi có nhu cầu, và TCP flow control làm bên gửi chậm lại. MVC, kể cả với virtual threads, không có cơ chế này, và đó là lý do tôi chọn WebFlux cho bài toán streaming."

▶ Chạy thử: `mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=BackpressureTest` — `request(n)`, `limitRate` xin theo lô 10, 8, 8..., `onBackpressureDrop` bỏ phần tử, buffer có giới hạn tràn thì lỗi overflow.

📖 Bản full: [Phần 2: Reactive Streams và backpressure](../06-spring-web/02-webflux-reactive.md#phần-2-reactive-streams-publisher-subscriber-subscription-backpressure)

---

## Các câu hỏi nhanh

**1. `@Controller` và `@RestController` khác nhau thế nào?**
`@RestController` chính là `@Controller` cộng `@ResponseBody` trên mọi method. Với `@Controller` thuần, method trả `String` được hiểu là tên của một view, và `ViewResolver` sẽ tìm template (ví dụ Thymeleaf) để render ra HTML. Với `@RestController`, giá trị trả về đi qua một `HttpMessageConverter` được chọn theo `Accept`, rồi được ghi thẳng vào body. Nhìn lại các bước ở mục 1, khác biệt nằm ở chỗ với REST thì không có view nào, nên bước render bị bỏ qua.

**2. 401 và 403 khác nhau thế nào?**
401 nghĩa là "chưa xác thực": không có token, token hết hạn, hoặc token sai chữ ký. Response 401 nên kèm header `WWW-Authenticate` để client biết cần xác thực theo cách nào. 403 nghĩa là "tôi biết bạn là ai, nhưng bạn không có quyền làm việc này". Tên "Unauthorized" của 401 dễ gây nhầm, nhưng đó chỉ là cách đặt tên từ lịch sử. Trong Spring Security, 401 do `AuthenticationEntryPoint` trả, còn 403 do `AccessDeniedHandler` trả.

**3. Vì sao không trả entity JPA trực tiếp từ controller?**
Vì nó kéo theo nhiều rủi ro cùng lúc. Entity lộ các field nội bộ. Khi Jackson serialize và chạm vào một quan hệ lazy, hoặc nó ném `LazyInitializationException` (khi `open-in-view` tắt), hoặc nó âm thầm chạy hàng loạt query N+1 (khi bật). Quan hệ hai chiều làm Jackson lặp vô hạn. Nếu bind ngược từ request vào entity, client có thể gửi thêm field như `role` để tự nâng quyền (mass assignment). Và chỉ cần đổi một cột DB là vỡ API. Hãy dùng DTO (thường là record) và map một cách tường minh.

**4. `spring.jpa.open-in-view` liên quan gì tới web?**
Boot bật cờ này mặc định (và in cảnh báo lúc khởi động). Khi bật, một interceptor web của Spring giữ `EntityManager`, và thường kèm theo một connection DB, mở suốt cả request cho tới khi render xong, để lazy loading trong controller hay view không bị lỗi. Cái giá là connection bị giữ lâu hơn cần thiết, và các query lazy chạy bất ngờ lúc serialize. Điều này đặc biệt nguy hiểm khi controller còn gọi HTTP chậm, vì connection DB bị chiếm suốt thời gian chờ. Với REST, nên tắt cờ này và nạp đủ dữ liệu ngay trong service.

**5. `RestTemplate`, `RestClient`, `WebClient` chọn cái nào?**
`RestTemplate` đang ở chế độ bảo trì, không phát triển thêm. App MVC mới nên dùng `RestClient` (có từ Spring 6.1, API dạng fluent, blocking), có thể kết hợp với HTTP Interface (`@HttpExchange`) để khai báo client chỉ bằng một interface. App WebFlux dùng `WebClient` (non-blocking). Dù chọn cái nào, hãy tạo client từ builder do Boot inject để có sẵn metric `http.client.requests` và lan truyền trace, và luôn đặt timeout.

Để dễ so sánh, **có bốn cách gọi HTTP sang service khác trong Spring 6.2**, dưới đây cùng gọi `GET /limits/{acc}` của ngân hàng ở mục 6:

```java
// 1. RestTemplate (Spring 3, bảo trì): blocking, API kiểu "một method cho mỗi kiểu gọi"
Limit l1 = restTemplate.getForObject("/limits/{acc}", Limit.class, "001");

// 2. RestClient (Spring 6.1+): blocking, API fluent; lựa chọn mặc định cho app MVC mới
Limit l2 = restClient.get().uri("/limits/{acc}", "001").retrieve().body(Limit.class);

// 3. WebClient (Spring 5+): non-blocking, trả Mono/Flux; lựa chọn cho WebFlux
Mono<Limit> l3 = webClient.get().uri("/limits/{acc}", "001").retrieve().bodyToMono(Limit.class);

// 4. HTTP Interface (Spring 6+): chỉ khai báo interface, Spring sinh cài đặt chạy trên RestClient hoặc WebClient
@HttpExchange("/limits")
public interface BankClient {
    @GetExchange("/{acc}") Limit getLimit(@PathVariable String acc);
}
BankClient bank = HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient)).build()
        .createClient(BankClient.class);
Limit l4 = bank.getLimit("001");
```

Ba dòng đầu làm cùng một việc, khác nhau ở kiểu API và ở chỗ có block thread hay không: dòng 1 và 2 giữ thread tới khi có response, dòng 3 trả ngay một `Mono` và request chỉ được gửi khi có người subscribe (mục 9). Cách 4 giống Refit hay typed `HttpClient` bên .NET, hoặc OpenFeign bên Spring Cloud: bạn mô tả API bằng annotation, và lời gọi `bank.getLimit("001")` đi qua `RestClient` bên dưới, nên vẫn hưởng timeout và metric đã cấu hình cho `RestClient`. Trong app MVC, gọi `WebClient` rồi `.block()` là hợp lệ, nhưng `RestClient` gọn hơn cho việc đó.

**6. CORS preflight là gì, vì sao "đã cấu hình CORS mà vẫn lỗi"?**
Trước những request "không đơn giản" (có header `Authorization`, có `Content-Type: application/json`, hay dùng method PUT/DELETE), trình duyệt tự gửi trước một request `OPTIONS`, gọi là **preflight**, để hỏi server có cho phép origin này gọi không. Ba lỗi hay gặp:

- Spring Security chặn request `OPTIONS` vì nó không mang token. Cách sửa là bật `http.cors()` để CORS được xử lý trước bước xác thực.
- Dùng `allowedOrigins("*")` cùng với `allowCredentials(true)`: trình duyệt từ chối tổ hợp này. Hãy dùng `allowedOriginPatterns`.
- Cấu hình CORS ở cả gateway lẫn app, sinh ra header bị trùng, và trình duyệt cũng từ chối.

**7. `@RequestBody` trên `GET` có nên dùng?**
Không. Chuẩn HTTP không định nghĩa ý nghĩa của body trong GET, nên nhiều proxy, cache và client bỏ qua hoặc từ chối nó. Tiêu chí lọc đơn giản thì dùng query param. Tiêu chí phức tạp thì dùng `POST /orders/search`, và chấp nhận mất khả năng cache của GET.

**8. Upload file 2GB qua API thiết kế thế nào?**
Tốt nhất là không cho file đi qua service. Service cấp một presigned URL (đường dẫn có chữ ký, cho phép upload trong thời gian ngắn) để client upload thẳng lên object storage, dùng multipart upload để resume được khi đứt mạng. Khi upload xong, service nhận sự kiện rồi xử lý bất đồng bộ. Nếu buộc phải cho file đi qua service: stream dữ liệu thay vì gom hết vào RAM, tăng `spring.servlet.multipart.max-file-size`, kiểm tra loại file bằng magic bytes (vài byte đầu file) thay vì tin đuôi file, và tự sinh tên file thay vì tin `getOriginalFilename()`, vì tên đó có thể chứa `../` để ghi đè file khác.

**9. Server-Sent Events trong MVC làm được không?**
Được. Controller trả về một `SseEmitter`, worker Tomcat được trả về pool, và một thread khác gọi `emitter.send(...)` mỗi khi có dữ liệu mới. Cần làm thêm ba việc: đặt timeout (qua `spring.mvc.async.request-timeout` hoặc tham số constructor), đăng ký `onCompletion`/`onTimeout`/`onError` để dọn dẹp, và cấu hình executor riêng thay cho `SimpleAsyncTaskExecutor` mặc định. Với hàng chục nghìn kết nối SSE và nhu cầu backpressure, WebFlux phù hợp hơn.

**10. `DeferredResult` và `Callable` trả từ controller khác nhau thế nào?**
Với `Callable`, Spring tự chạy nó trên `AsyncTaskExecutor` của MVC, còn worker Tomcat được trả về pool trong lúc chờ. Với `DeferredResult`, Spring không chạy gì cả: bạn giữ object đó và gọi `setResult` từ bất kỳ thread nào (một listener Kafka, một callback), nên nó hợp với long polling. Cả hai đều kết thúc bằng một ASYNC dispatch, và `ThreadLocal` không tự đi theo sang thread khác.

**11. `ETag` và `If-None-Match` dùng thế nào?**
Server trả header `ETag`, một "dấu vân tay" cho phiên bản hiện tại của resource. Lần sau client gửi lại giá trị đó trong `If-None-Match`; nếu resource chưa đổi, server trả `304 Not Modified` không kèm body. `ShallowEtagHeaderFilter` của Spring tự băm body để tính ETag. Cách này tiết kiệm băng thông nhưng **không** tiết kiệm công xử lý, vì server vẫn phải tạo ra toàn bộ response rồi mới băm được. Muốn tiết kiệm cả công xử lý, hãy tính ETag từ cột `@Version` trước khi tải dữ liệu.

**12. Reactor `Context` khác `ThreadLocal` thế nào?**
`ThreadLocal` gắn vào thread, mà pipeline reactive thì nhảy qua nhiều thread, nên giá trị bị mất hoặc rò sang request khác. `Context` là một map bất biến gắn vào subscription, và nó lan **ngược** từ subscriber lên nguồn, cùng chiều với tín hiệu subscribe. Vì vậy bạn ghi vào bằng `contextWrite` ở **cuối** chuỗi, và đọc ra bằng `Mono.deferContextual` ở phía trên. Spring Security WebFlux và Micrometer Tracing đều dùng nó, và context propagation có thể chép giá trị từ đó vào MDC khi ghi log.

**13. `Mono.zip` và `Flux.merge`, `Flux.concat` khác nhau thế nào?**
`zip` chờ tất cả các nguồn, rồi ghép các phần tử cùng vị trí thành một tuple; một nguồn rỗng thì cả `zip` rỗng. `merge` subscribe tất cả nguồn cùng lúc và phát phần tử theo thứ tự chúng đến. `concat` subscribe lần lượt: hết nguồn A mới tới nguồn B, giữ được thứ tự nhưng không chạy song song.

**14. Test controller WebFlux và pipeline Reactor thế nào?**
Với pipeline, dùng `StepVerifier.create(mono).expectNext(...).verifyComplete()`, và `StepVerifier.withVirtualTime(...)` để test `delay`, `timeout`, `interval` mà không phải chờ thời gian thật (như test `flatMap` vs `concatMap` trong examples). Với controller, dùng `WebTestClient`, công cụ này chạy được với cả app MVC. Bật thêm BlockHound trong test để bắt những lời gọi blocking vô tình.

---

## Tự kiểm tra

Đọc từng câu, tự trả lời thành tiếng trong 1–2 phút, rồi mở mục tương ứng để đối chiếu.

1. Kể theo thứ tự các bước bên trong `DispatcherServlet` cho `POST /api/v1/orders`, và nói bước nào làm response commit. → [mục 1](#1-một-request-đi-qua-spring-mvc-từ-tomcat-tới-controller)
2. Vì sao `afterCompletion` nhận `ex = null` dù controller ném `OrderNotFoundException`? Khi nào nó khác `null`? → [mục 1](#1-một-request-đi-qua-spring-mvc-từ-tomcat-tới-controller)
3. Ba interceptor A, B, C; B trả `false` trong `preHandle`. Những method nào chạy? → [mục 1](#1-một-request-đi-qua-spring-mvc-từ-tomcat-tới-controller)
4. Tham số không có annotation được resolve thế nào? Vì sao custom argument resolver không đè được `@RequestBody`? → [mục 2](#2-argument-resolver-httpmessageconverter-và-content-negotiation)
5. Phân biệt 415 với 400 khi đọc body, và 406 khi ghi body, bằng cách Spring duyệt danh sách converter và giao hai tập định dạng. → [mục 2](#2-argument-resolver-httpmessageconverter-và-content-negotiation)
6. Vì sao thêm `jackson-dataformat-xml` làm trình duyệt nhận XML, còn mobile app thì không? → [mục 2](#2-argument-resolver-httpmessageconverter-và-content-negotiation)
7. Nêu ba chỗ validation chạy trong Spring MVC và exception tương ứng của mỗi chỗ. → [mục 3](#3-validation-valid-vs-validated-và-exception-tương-ứng)
8. Vì sao `ConstraintViolationException` từ service mặc định thành 500, và đó có phải bug của Spring không? → [mục 3](#3-validation-valid-vs-validated-và-exception-tương-ứng)
9. Liệt kê chuỗi `HandlerExceptionResolver` trong một app Boot và cách chọn `@ExceptionHandler` khi nhiều handler cùng khớp. → [mục 4](#4-xử-lý-exception-chuỗi-handlerexceptionresolver-và-problemdetail)
10. Vì sao fallback `@ExceptionHandler(Exception.class)` mà không kế thừa `ResponseEntityExceptionHandler` biến JSON hỏng thành 500? → [mục 4](#4-xử-lý-exception-chuỗi-handlerexceptionresolver-và-problemdetail)
11. Làm sao cho 401 của Spring Security có cùng định dạng ProblemDetail với mọi lỗi khác? → [mục 4](#4-xử-lý-exception-chuỗi-handlerexceptionresolver-và-problemdetail)
12. Chọn Filter, Interceptor hay AOP cho: correlation id, `@TradingHoursOnly`, audit `OrderService.place()`. Giải thích bằng vị trí. → [mục 5](#5-filter-vs-handlerinterceptor-vs-aop)
13. Dùng định luật Little tính số worker bận khi downstream chậm từ 50ms lên 2s, và mô tả timeline khi nó treo hẳn. → [mục 6](#6-thread-per-request-tomcat-thread-pool-và-cascading-failure)
14. Bật virtual threads giải quyết được gì và chuyển nút cổ chai đi đâu? → [mục 6](#6-thread-per-request-tomcat-thread-pool-và-cascading-failure)
15. Thiết kế Idempotency-Key cho đặt lệnh, kể cả khi hai request cùng key đến cùng lúc. → [mục 7](#7-thiết-kế-rest-http-method-idempotency-phân-trang-status-code-versioning)
16. Vì sao offset pagination chậm khi đi sâu, và câu SQL keyset trông thế nào? → [mục 7](#7-thiết-kế-rest-http-method-idempotency-phân-trang-status-code-versioning)
17. Một endpoint gọi JPA 100ms trong app WebFlux 8 core: tính ảnh hưởng lên các kết nối khác. → [mục 8](#8-webflux-event-loop-và-quy-tắc-không-được-block)
18. Vì sao `Mono.just(call()).retry(3)` không gọi lại, và vì sao `map` với hàm trả `Mono` làm request không bao giờ được gửi? → [mục 9](#9-mono-và-flux-lazy-subscribe-map-vs-flatmap)
19. Giữa `fromCallable + publishOn(boundedElastic)` và `fromCallable + subscribeOn(boundedElastic)`, cái nào bọc JDBC đúng, vì sao? → [mục 10](#10-publishon-subscribeon-và-cách-bọc-code-blocking)
20. Giải thích output `limitRate(10) -> [10, 8, 8, ...]` và chọn chiến lược backpressure cho luồng khớp lệnh và luồng giá. → [mục 11](#11-backpressure)
