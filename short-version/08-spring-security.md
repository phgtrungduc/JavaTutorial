# Spring Security, JWT và OAuth2 — bản phân tích sâu

> Bản này chọn ít chủ đề (những gì gần như chắc chắn bị hỏi ở vòng senior) nhưng phân tích tận gốc: đi qua request thật, log TRACE thật, mã nguồn Spring Security thật, và các câu follow-up kèm đáp án. Bản đầy đủ: [01-spring-security-jwt-oauth2.md](../08-spring-security/01-spring-security-jwt-oauth2.md). Code chạy thử: [08-spring-security/examples/](../08-spring-security/examples/README.md).
>
> Phiên bản đối chiếu: **Spring Boot 3.5.16, Spring Security 6.5.11, Spring Framework 6.2.19, Java 21+**. Mọi đoạn mã nguồn trích dưới đây lấy từ source jar của đúng các phiên bản này (đã rút gọn chỗ ghi "(rút gọn)"). Mọi log trích là log thật khi chạy `LoginAndJwtFlowTest` với `LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_SECURITY=TRACE`.

Trước khi đi vào từng chủ đề, bạn nên có trong đầu một bức tranh chung. Cả Spring Security xoay quanh bốn ý dưới đây, và mỗi chủ đề trong file này thực ra chỉ là một góc nhìn kỹ hơn vào một trong bốn ý đó:

1. Mọi request đi qua **một chuỗi Servlet Filter** trước khi tới controller.
2. Một filter xác thực trả lời câu hỏi "ai đang gọi" và cất câu trả lời vào **`SecurityContextHolder`**, một chỗ lưu gắn với thread đang xử lý request.
3. Filter cuối cùng (**`AuthorizationFilter`**) hỏi tiếp "người này có được làm việc này không".
4. Mọi thất bại được dịch thành **401** (tôi không biết bạn là ai) hoặc **403** (tôi biết bạn là ai, nhưng không cho).

Những thứ nghe có vẻ riêng biệt như JWT, OAuth2, CSRF, CORS thật ra chỉ là các biến thể của hai câu hỏi: "request này chứng minh danh tính bằng gì?" và "trình duyệt có thể bị lừa gửi request thay người dùng không?".

## Mục lục

- [1. Kiến trúc filter: một request JWT đi qua từng trạm](#1-kiến-trúc-filter-một-request-jwt-đi-qua-từng-trạm)
- [2. Luồng xác thực username/password và lưu mật khẩu](#2-luồng-xác-thực-usernamepassword-và-lưu-mật-khẩu)
- [3. SecurityContextHolder, ThreadLocal và @Async](#3-securitycontextholder-threadlocal-và-async)
- [4. 401 hay 403: ExceptionTranslationFilter và các đường tắt](#4-401-hay-403-exceptiontranslationfilter-và-các-đường-tắt)
- [5. Phân quyền: URL, method security, ROLE_ và IDOR](#5-phân-quyền-url-method-security-role_-và-idor)
- [6. JWT: cấu trúc, chữ ký, các kiểu tấn công](#6-jwt-cấu-trúc-chữ-ký-các-kiểu-tấn-công)
- [7. Session hay JWT, refresh token, rotation và thu hồi](#7-session-hay-jwt-refresh-token-rotation-và-thu-hồi)
- [8. OAuth2 và OpenID Connect: Authorization Code + PKCE, Client Credentials](#8-oauth2-và-openid-connect-authorization-code--pkce-client-credentials)
- [9. CSRF: vì sao tấn công được và khi nào tắt an toàn](#9-csrf-vì-sao-tấn-công-được-và-khi-nào-tắt-an-toàn)
- [10. CORS: preflight và vì sao phải cấu hình ở Security](#10-cors-preflight-và-vì-sao-phải-cấu-hình-ở-security)
- [Các câu hỏi nhanh](#các-câu-hỏi-nhanh)
- [Tự kiểm tra](#tự-kiểm-tra)

---

## 1. Kiến trúc filter: một request JWT đi qua từng trạm

**Interviewer muốn kiểm tra gì.** Câu mở thường là "Spring Security hoạt động thế nào?" hoặc "Một request có Bearer token đi qua những gì trước khi tới controller?". Qua câu trả lời, người hỏi muốn xếp bạn vào một trong ba mức. Mức thứ nhất chỉ biết cấu hình (`http.authorizeHttpRequests...`). Mức thứ hai biết request đi qua **một chuỗi filter theo thứ tự cố định**. Mức thứ ba đã từng **bật log TRACE để debug** một lỗi 401/403 khó hiểu. Câu "vì sao cần cả `DelegatingFilterProxy` lẫn `FilterChainProxy`" là câu phân loại kinh điển, vì chỉ người hiểu mức thứ hai trở lên mới trả lời được.

### 1.1. Bài toán cụ thể

Hãy hình dung một hệ thống đặt lệnh chứng khoán có 40 endpoint. Nếu không có framework, mỗi controller phải tự đọc header `Authorization`, tự kiểm chữ ký token, tự kiểm hạn, tự kiểm quyền. Logic bảo mật bị sao chép 40 lần. Rồi một bạn mới thêm endpoint `/api/orders/export` mà quên copy đoạn kiểm tra, thế là ai cũng tải được toàn bộ sổ lệnh.

Cách đúng là kiểm tra **ở một chỗ duy nhất, trước khi request tới controller, theo nguyên tắc "cấm mặc định"** (endpoint nào không được cấu hình rõ là cho phép thì bị chặn). Trong thế giới Servlet, chỗ đó là **Filter**: một thành phần mà Tomcat gọi trước `DispatcherServlet` (servlet trung tâm của Spring MVC, nơi phân phát request tới controller). Về bản chất, Spring Security là một chuỗi filter được sắp thứ tự cẩn thận, cộng thêm một tầng AOP để kiểm quyền ở mức method (mục 5).

Nếu không hiểu chuỗi filter này, bạn sẽ gặp những lỗi trông như "ma ám":
- Bạn tự viết một filter JWT, đánh `@Component`, và thấy nó **chạy hai lần** mỗi request.
- `@CrossOrigin` trên controller viết đúng hoàn toàn, vậy mà trình duyệt vẫn báo lỗi CORS.
- Gọi `POST` bằng Bearer token đủ quyền mà vẫn bị **403**, vì `CsrfFilter` đứng trước và chặn mất.
- Endpoint trả 400 nhưng client lại nhận **401**, vì request bị chuyển tiếp sang trang `/error` và trang này cũng bị kiểm quyền.

Cả bốn lỗi chỉ giải thích được khi bạn biết request đi qua những trạm nào, theo thứ tự nào. Mục này đi qua đúng các trạm đó.

### 1.2. Bên trong hoạt động thế nào — đi từng bước

Mục này đi theo ba tầng: request đi qua ba lớp bọc nào, chain thật của ứng dụng gồm những filter gì, rồi theo một request JWT cụ thể đi hết chain.

**Cần nhớ:** `SecurityFilterChain`, cặp `DelegatingFilterProxy` → `FilterChainProxy`, `BearerTokenAuthenticationFilter`, `ExceptionTranslationFilter`, `AuthorizationFilter`, và thứ tự: CORS → CSRF → xác thực → anonymous → bắt lỗi → phân quyền.

#### Ba lớp: DelegatingFilterProxy → FilterChainProxy → SecurityFilterChain

Điều đầu tiên cần biết là Spring Security không đăng ký thẳng hàng chục filter của nó với Tomcat. Nó đặt ba lớp lồng nhau, mỗi lớp giải quyết một vấn đề riêng. Sơ đồ dưới đây cho thấy vị trí của từng lớp:

```
HTTP request
   │
   ▼
Tomcat: Filter A ─► Filter B ─► DelegatingFilterProxy("springSecurityFilterChain") ─► ... ─► DispatcherServlet ─► Controller
                                     │  (Servlet Filter thật, đăng ký với Tomcat, order -100 trong Boot)
                                     ▼  tra bean theo tên, lazy, rồi uỷ quyền
                              FilterChainProxy  (bean Spring)
                                     │  duyệt danh sách SecurityFilterChain, lấy chain ĐẦU TIÊN khớp request
                                     ▼
                              SecurityFilterChain 'api' = RequestMatcher + List<Filter> (14 filter)
```

**Lớp ngoài cùng, `DelegatingFilterProxy`, là cầu nối giữa Tomcat và Spring.** Vấn đề nó giải quyết như sau. Tomcat tự khởi tạo các filter theo vòng đời của nó, và Tomcat không biết gì về Spring `ApplicationContext`. Trong khi đó, các filter bảo mật lại cần là **bean Spring**, vì chúng phải được inject những thứ như `JwtDecoder` hay `UserDetailsService`. Giải pháp: đăng ký với Tomcat một filter "rỗng ruột" chỉ biết **tên** của bean thật (`springSecurityFilterChain`). Đến request đầu tiên, nó mới đi tìm bean đó trong Spring (gọi là tra **lười**, lazy), nhớ lại, rồi từ đó chuyển mọi request cho bean ấy. Phần "tìm lần đầu" được khoá theo kiểu **double-checked locking**: kiểm một lần không khoá, nếu chưa có thì khoá lại và kiểm lần nữa, để hai request đầu tiên tới cùng lúc không tìm bean hai lần; các request sau thấy đã có bean nên không đụng tới khoá. Trong Spring Boot, bạn không phải tự đăng ký proxy này: Boot làm sẵn với **order -100**, nghĩa là nó chạy khá sớm so với các filter khác của Tomcat (chỉnh được bằng `spring.security.filter.order`).

> 📎 **Để tra mã nguồn (không cần thuộc):** Boot đăng ký proxy trong `SecurityFilterAutoConfiguration`; việc tìm bean nằm ở `DelegatingFilterProxy#initDelegate` (gọi `getBean("springSecurityFilterChain", Filter.class)`), chuyển request ở `invokeDelegate`.

**Nếu muốn nhìn bước "tìm bean lần đầu" trong mã nguồn:** đây là phần để đối chiếu, không cần nhớ; hai comment tiếng Việt đánh dấu hai lần kiểm:

```java
// org.springframework.web.filter.DelegatingFilterProxy#doFilter  (Spring Framework 6.2.19)
public void doFilter(ServletRequest request, ServletResponse response, FilterChain filterChain)
        throws ServletException, IOException {
    // Lazily initialize the delegate if necessary.
    Filter delegateToUse = this.delegate;
    if (delegateToUse == null) {                  // kiểm lần 1, không khoá: request thứ 2 trở đi bỏ qua cả khối này
        this.delegateLock.lock();
        try {
            delegateToUse = this.delegate;
            if (delegateToUse == null) {          // kiểm lần 2, trong khoá: phòng hai request đầu tới cùng lúc
                WebApplicationContext wac = findWebApplicationContext();
                if (wac == null) {
                    throw new IllegalStateException("No WebApplicationContext found: " +
                            "no ContextLoaderListener or DispatcherServlet registered?");
                }
                delegateToUse = initDelegate(wac);   // getBean("springSecurityFilterChain", Filter.class)
            }
            this.delegate = delegateToUse;
        }
        finally {
            this.delegateLock.unlock();
        }
    }
    // Let the delegate perform the actual doFilter operation.
    invokeDelegate(delegateToUse, request, response, filterChain);
}
```

**Lớp giữa, `FilterChainProxy`, là bean thật đứng sau cái tên `springSecurityFilterChain`.** Nó là điểm vào chung của mọi request, nên nó gánh ba việc cần làm đúng một lần cho mọi request:

1. Cho request đi qua một **firewall** kiểm URL. Bản mặc định chặn những URL có dấu hiệu lách luật như `..`, `//`, `;` hoặc ký tự mã hoá lạ.
2. **Chọn chain** phù hợp với request: duyệt các chain theo thứ tự và lấy **chain đầu tiên khớp**; các chain sau không được xét tới. Nếu không chain nào khớp, request đi tiếp mà **không được bảo vệ gì**.
3. **Xoá SecurityContext trong khối `finally`**, chạy kể cả khi request ném lỗi, để thread trả về pool sạch sẽ.

Việc 2 và việc 3 trả lời luôn hai câu follow-up hay gặp: "có nhiều chain thì chain nào chạy?" (chỉ đúng một, chain đầu tiên khớp) và "ai dọn SecurityContext sau request?" (chính điểm vào chung này, trong `finally`).

> 📎 **Để tra mã nguồn (không cần thuộc):** firewall là `HttpFirewall`, bản mặc định `StrictHttpFirewall`, từ chối bằng `RequestRejectedException`; chọn chain ở `FilterChainProxy#getFilters`; luồng chính ở `doFilterInternal`.

**Nếu muốn nhìn ba việc này trong mã nguồn:** đây là phần để đối chiếu, không cần nhớ; comment tiếng Việt đánh dấu chỗ dọn context và chỗ "chain đầu tiên thắng":

```java
// org.springframework.security.web.FilterChainProxy (6.5.11, rút gọn)
public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) ... {
    ...
    try {
        request.setAttribute(FILTER_APPLIED, Boolean.TRUE);
        doFilterInternal(request, response, chain);
    }
    catch (Exception ex) { ... RequestRejectedException -> requestRejectedHandler ... }
    finally {
        this.securityContextHolderStrategy.clearContext();   // dọn ThreadLocal, thread Tomcat sẽ được tái sử dụng
        request.removeAttribute(FILTER_APPLIED);
    }
}

private List<Filter> getFilters(HttpServletRequest request) {
    for (SecurityFilterChain chain : this.filterChains) {
        if (chain.matches(request)) {
            return chain.getFilters();      // chain ĐẦU TIÊN khớp thắng, các chain sau bị bỏ qua
        }
    }
    return null;                            // không chain nào khớp -> request không được bảo vệ
}
```

**Lớp trong cùng, `SecurityFilterChain`, là danh sách filter thực sự làm việc.** Mỗi chain gồm hai phần: một điều kiện khớp request (chain này phụ trách những request nào, khai báo bằng `securityMatcher`) và một danh sách filter. Chain được tạo ra khi bạn gọi `http.build()`. Điểm quan trọng: khi dùng DSL, **bạn không quyết định thứ tự các filter**. Spring ghi cứng thứ tự đó, và bạn có thể đọc nó như một câu chuyện có logic: **nạp context → ghi header bảo mật → CORS → CSRF → xác thực → điền anonymous → bắt lỗi → phân quyền**. Mỗi vị trí đều có lý do:

- **CORS phải đứng trước xác thực**, vì request "hỏi đường" (preflight) mà trình duyệt gửi trước không mang token. Nếu xác thực đứng trước, preflight sẽ bị chặn (mục 10).
- **CSRF đứng trước xác thực**, vì nó chỉ cần so một token CSRF, không cần biết người gọi là ai.
- **`ExceptionTranslationFilter` phải đứng ngay trước `AuthorizationFilter`.** Nó hoạt động bằng cách bọc phần còn lại của chain trong `try { chain.doFilter() } catch`, nên nó chỉ bắt được exception do những filter **phía sau** nó ném ra.

> 📎 **Để tra mã nguồn (không cần thuộc):** thứ tự được ghi trong `FilterOrderRegistration`, mỗi filter cách nhau 100 đơn vị.

**Nếu muốn nhìn thứ tự này trong mã nguồn:** dưới đây là các dòng quan trọng, đúng thứ tự trong bản 6.5.11. Đây là phần để đối chiếu; chỉ cần nhận ra các filter có comment tiếng Việt ứng với câu chuyện ở trên:

```java
// org.springframework.security.config.annotation.web.builders.FilterOrderRegistration (6.5.11, rút gọn)
put(DisableEncodeUrlFilter.class, order.next());
put(WebAsyncManagerIntegrationFilter.class, order.next());
put(SecurityContextHolderFilter.class, order.next());    // nạp SecurityContext
put(HeaderWriterFilter.class, order.next());             // ghi header bảo mật
put(CorsFilter.class, order.next());
put(CsrfFilter.class, order.next());
put(LogoutFilter.class, order.next());
...
put(UsernamePasswordAuthenticationFilter.class, order.next());   // các filter xác thực
...
this.filterToOrder.put("...BearerTokenAuthenticationFilter", order.next());
put(BasicAuthenticationFilter.class, order.next());
...
put(AnonymousAuthenticationFilter.class, order.next());  // chưa ai đăng nhập thì gắn "anonymous"
put(SessionManagementFilter.class, order.next());
put(ExceptionTranslationFilter.class, order.next());     // bắt lỗi bảo mật, dịch thành 401/403
put(AuthorizationFilter.class, order.next());            // quyết định cho qua hay không
```

#### Chain thật của module ví dụ

Thứ tự ở trên là thứ tự "đầy đủ". Chain thật của một ứng dụng chỉ chứa những filter mà cấu hình của bạn bật. Khi khởi động `08-spring-security/examples` với log TRACE, Spring in ra danh sách thật (log thật):

```
Will secure any request with filters: DisableEncodeUrlFilter, WebAsyncManagerIntegrationFilter,
SecurityContextHolderFilter, HeaderWriterFilter, CorsFilter, LogoutFilter, BearerTokenAuthenticationFilter,
AuthenticationFilter, RequestCacheAwareFilter, SecurityContextHolderAwareRequestFilter,
AnonymousAuthenticationFilter, SessionManagementFilter, ExceptionTranslationFilter, AuthorizationFilter
```

Đối chiếu với thứ tự đầy đủ, bạn sẽ thấy vài chỗ khác:

- **Không có `CsrfFilter`**, vì cấu hình gọi `csrf.disable()`.
- **Không có `UsernamePasswordAuthenticationFilter`**, vì ứng dụng không bật `formLogin()`.
- **Có một `AuthenticationFilter` ở vị trí 8.** Đây là filter cho **DPoP**, một cơ chế mới ở 6.5 gắn token với khoá riêng của client. Với request dùng Bearer thường, nó không làm gì; log ghi rõ "Did not match request to ...DPoPRequestMatcher".

Bài học: chain được **lắp theo cấu hình**, nên cách chắc chắn nhất để biết ứng dụng của bạn có những filter gì là đọc dòng log này, thay vì đoán.

#### Trace: viewer gửi `POST /api/orders` với Bearer JWT, thiếu scope ghi

Giờ hãy theo một request cụ thể đi qua chain. Người gọi là `viewer`, một user chỉ có quyền đọc. Token của viewer có payload `{"sub":"viewer","roles":["VIEWER"],"scope":"orders.read",...}`, tức có scope `orders.read` nhưng không có `orders.write`. Viewer cố đặt lệnh bằng `POST /api/orders`. Đây là log TRACE thật (đã bỏ phần tiền tố thời gian):

```
FilterChainProxy        : Securing POST /api/orders
FilterChainProxy        : Invoking SecurityContextHolderFilter (3/14)
FilterChainProxy        : Invoking CorsFilter (5/14)
FilterChainProxy        : Invoking BearerTokenAuthenticationFilter (7/14)
ProviderManager         : Authenticating request with JwtAuthenticationProvider (1/3)
JwtGrantedAuthoritiesConverter : Looking for scopes in claim scope
JwtGrantedAuthoritiesConverter : Looking for scopes in claim roles
JwtAuthenticationProvider      : Authenticated token
BearerTokenAuthenticationFilter: Set SecurityContextHolder to JwtAuthenticationToken [..., Granted Authorities=[SCOPE_orders.read, ROLE_VIEWER]]
FilterChainProxy        : Invoking AnonymousAuthenticationFilter (11/14)
AnonymousAuthenticationFilter  : Did not set SecurityContextHolder since already authenticated JwtAuthenticationToken [...]
FilterChainProxy        : Invoking ExceptionTranslationFilter (13/14)
FilterChainProxy        : Invoking AuthorizationFilter (14/14)
RequestMatcherDelegatingAuthorizationManager : Checking authorization on POST /api/orders using AuthorityAuthorizationManager[authorities=[SCOPE_orders.write]]
ExceptionTranslationFilter     : Sending JwtAuthenticationToken [...] to access denied handler since access is denied
org.springframework.security.authorization.AuthorizationDeniedException: Access Denied
```

Ba dòng đáng nhìn nhất trong log là: dòng "Set SecurityContextHolder to ... Granted Authorities=[...]" (viewer **có** những quyền gì), dòng "Checking authorization ... authorities=[SCOPE_orders.write]" (endpoint **đòi** quyền gì), và dòng "Sending ... to access denied handler" (kết quả là từ chối). Hai danh sách quyền không khớp nhau, nên request bị chặn. Bảng sau đi qua từng trạm chi tiết hơn:

| Bước | Thành phần | Chuyện gì xảy ra | Trạng thái sau bước |
|---|---|---|---|
| 1 | `DelegatingFilterProxy` → `FilterChainProxy` | Firewall kiểm URL, chọn chain `api` (chain duy nhất, khớp mọi request) | Request bắt đầu đi qua 14 filter |
| 2 | Filter nạp context | Chuẩn bị cách nạp context nhưng **chưa nạp ngay** (deferred, chỉ nạp khi có ai cần đọc). App STATELESS nên chẳng có gì để nạp | Context rỗng |
| 3 | `CorsFilter` | Request không có header `Origin` (gọi từ MockMvc) nên cho qua. Nếu là preflight thì filter này trả lời luôn và **dừng** chain | Không đổi |
| 4 | `BearerTokenAuthenticationFilter` | Cắt lấy chuỗi sau `Bearer `, bọc thành một `Authentication` **chưa xác thực**, rồi gọi `AuthenticationManager` | Đang xác thực |
| 5 | `AuthenticationManager` chọn provider | Manager có 3 provider ("1/3" trong log). Provider đầu tiên nhận xử lý loại token này là provider JWT | Gọi `JwtDecoder` |
| 6 | `JwtDecoder` kiểm token | Tách 3 phần, từ chối token không ký, kiểm **thuật toán có nằm trong danh sách cho phép**, kiểm **chữ ký HMAC**, rồi kiểm các claim: `exp`/`nbf` (cho lệch đồng hồ 60 giây), `iss` | Có đối tượng `Jwt` đáng tin |
| 7 | `JwtAuthenticationConverter` | Đổi claim thành quyền: `scope` → `SCOPE_orders.read`; `roles` (nhờ converter tự cấu hình) → `ROLE_VIEWER`. Tên người dùng lấy từ claim `sub` | `Authentication` đã xác thực |
| 8 | Quay lại `BearerTokenAuthenticationFilter` | Tạo context mới, đặt kết quả xác thực vào `SecurityContextHolder` | **Context có viewer** |
| 9 | Filter anonymous | Thấy đã có người đăng nhập thật nên không gắn anonymous | Giữ viewer |
| 10 | `ExceptionTranslationFilter` | Bọc phần còn lại trong try/catch | Chờ |
| 11 | `AuthorizationFilter` | Quy tắc khớp đầu tiên cho `POST /api/orders/**` là `hasAuthority("SCOPE_orders.write")`. Viewer không có, nên ném `AccessDeniedException` | Exception bay ngược lên |
| 12 | `ExceptionTranslationFilter` (catch) | Người gọi không phải anonymous, nên chuyển cho access denied handler | **403** + `WWW-Authenticate: Bearer error="insufficient_scope"` |
| 13 | `FilterChainProxy` (finally) | Xoá context | Thread sạch, trả về pool |

> 📎 **Để tra mã nguồn (không cần thuộc):** bước 2 = `SecurityContextHolderFilter` + `SecurityContextRepository`; bước 4 = `DefaultBearerTokenResolver`, token chưa xác thực là `BearerTokenAuthenticationToken`; bước 5 = `ProviderManager` → `JwtAuthenticationProvider`; bước 6 = `NimbusJwtDecoder.decode`; bước 7 tạo ra `JwtAuthenticationToken`; bước 9 = `AnonymousAuthenticationFilter`; bước 11 exception thật là `AuthorizationDeniedException` (lớp con của `AccessDeniedException`), quy tắc được áp bởi `RequestMatcherDelegatingAuthorizationManager`/`AuthorityAuthorizationManager`; bước 12 = `AccessDeniedHandler`; bước 13 = `clearContext()`.

Để ý rằng request này **không bao giờ tới `DispatcherServlet`**, controller hoàn toàn không biết có request này. Nếu viewer có `SCOPE_orders.write`, `AuthorizationFilter` sẽ gọi `chain.doFilter()`, request ra khỏi chain bảo mật, đi tiếp các filter còn lại của Tomcat rồi mới tới controller. Ngay cả khi đó, `OrderService.place` vẫn còn một lớp kiểm tra nữa bằng `@PreAuthorize` (mục 5).

**Bước 4 và bước 8 gói trong một filter, và filter này có ba nhánh:**

- **Không có token**: filter không từ chối mà cho request đi tiếp. Request sẽ được gắn anonymous ở bước sau, và chỉ bị chặn nếu endpoint đòi `authenticated()`. Nhờ vậy endpoint công khai như `/api/market/prices` (`permitAll`) gọi được mà không cần token. Việc "endpoint này có cần đăng nhập không" là việc của `AuthorizationFilter`, không phải của filter xác thực.
- **Token hợp lệ**: kết quả xác thực được đặt vào một context **mới tạo**, rồi request đi tiếp.
- **Token sai hoặc hết hạn**: filter gọi failure handler và **trả 401 ngay tại đây**. Lỗi này không đi qua `ExceptionTranslationFilter` (đây là một "đường tắt", sẽ phân tích ở mục 4).

**Nếu muốn nhìn ba nhánh này trong mã nguồn:** đây là phần để đối chiếu, không cần nhớ; comment tiếng Việt đánh dấu nhánh "không có token" và nhánh "401 ngay":

```java
// org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter
// #doFilterInternal (6.5.11, rút gọn: bỏ log và kiểm DPoP)
String token = this.bearerTokenResolver.resolve(request);
if (token == null) {
    filterChain.doFilter(request, response);     // không có token: KHÔNG từ chối, để AuthorizationFilter quyết định
    return;
}
BearerTokenAuthenticationToken authenticationRequest = new BearerTokenAuthenticationToken(token);
try {
    AuthenticationManager authenticationManager = this.authenticationManagerResolver.resolve(request);
    Authentication authenticationResult = authenticationManager.authenticate(authenticationRequest);
    SecurityContext context = this.securityContextHolderStrategy.createEmptyContext();
    context.setAuthentication(authenticationResult);
    this.securityContextHolderStrategy.setContext(context);
    this.securityContextRepository.saveContext(context, request, response);  // mặc định: lưu vào request attribute
    filterChain.doFilter(request, response);
}
catch (AuthenticationException failed) {
    this.securityContextHolderStrategy.clearContext();
    this.authenticationFailureHandler.onAuthenticationFailure(request, response, failed);  // 401 NGAY tại đây
}
```

**Bước 5 đến 7 nằm trong provider JWT, và provider này chỉ làm hai việc:** nhờ decoder kiểm token, rồi nhờ converter đổi token thành danh sách quyền. Chỗ đáng chú ý là cách nó **chia lỗi thành hai loại**:

- **Bản thân token có vấn đề** (hỏng, sai chữ ký, hết hạn): đổi thành lỗi xác thực bình thường, client nhận **401**.
- **Hệ thống có vấn đề**, ví dụ không tải được bộ khoá công khai từ auth server: đổi thành một loại lỗi "dịch vụ xác thực hỏng", cuối cùng thành **500**. Mục 4 sẽ giải thích vì sao phân biệt như vậy là đúng.

> 📎 **Để tra mã nguồn (không cần thuộc):** provider là `JwtAuthenticationProvider`, chia lỗi trong `getJwt`: `BadJwtException` → `InvalidBearerTokenException` (401); `JwtException` loại khác → `AuthenticationServiceException` (500).

**Nếu muốn nhìn trong mã nguồn:** phần để đối chiếu, không cần nhớ; hai khối `catch` có comment tiếng Việt chính là hai loại lỗi ở trên:

```java
// org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationProvider (6.5.11)
public Authentication authenticate(Authentication authentication) throws AuthenticationException {
    BearerTokenAuthenticationToken bearer = (BearerTokenAuthenticationToken) authentication;
    Jwt jwt = getJwt(bearer);                                             // decode + verify + validate
    AbstractAuthenticationToken token = this.jwtAuthenticationConverter.convert(jwt);  // Jwt -> authorities
    if (token.getDetails() == null) {
        token.setDetails(bearer.getDetails());
    }
    return token;
}
private Jwt getJwt(BearerTokenAuthenticationToken bearer) {
    try {
        return this.jwtDecoder.decode(bearer.getToken());
    }
    catch (BadJwtException failed) {          // token hỏng/sai chữ ký/hết hạn -> 401 invalid_token
        throw new InvalidBearerTokenException(failed.getMessage(), failed);
    }
    catch (JwtException failed) {             // lỗi hạ tầng (không tải được JWKS) -> AuthenticationServiceException
        throw new AuthenticationServiceException(failed.getMessage(), failed);
    }
}
```

**Đi sâu thêm một tầng: decoder kiểm theo thứ tự nào?** Ba bước: (1) từ chối ngay token không ký (header `{"alg":"none"}`); (2) chọn khoá theo **danh sách thuật toán do server cố định** và kiểm chữ ký; (3) chỉ khi chữ ký đúng mới chạy các validator trên claim (`exp`/`nbf`, `iss`, và `aud` nếu cấu hình). Thứ tự **kiểm chữ ký trước, kiểm claim sau** là có chủ đích: trước khi chữ ký được xác nhận, mọi claim trong token (kể cả `exp`) có thể do kẻ tấn công tự viết, nên đọc chúng là vô nghĩa.

**Nếu muốn nhìn ba bước này trong mã nguồn:** phần để đối chiếu, không cần nhớ:

```java
// org.springframework.security.oauth2.jwt.NimbusJwtDecoder#decode (6.5.11, rút gọn)
public Jwt decode(String token) throws JwtException {
    JWT jwt = parse(token);
    if (jwt instanceof PlainJWT) {                  // header {"alg":"none"} -> từ chối thẳng
        throw new BadJwtException("Unsupported algorithm of " + jwt.getHeader().getAlgorithm());
    }
    Jwt createdJwt = createJwt(token, jwt);         // jwtProcessor.process(): chọn khoá theo alg whitelist, verify chữ ký
    return validateJwt(createdJwt);                 // OAuth2TokenValidator: exp/nbf, iss, (aud nếu cấu hình)
}
```

Bạn có thể thấy cả hai tầng kiểm tra trong log thật của các test 401:

```
NimbusJwtDecoder        : Failed to process JWT
com.nimbusds.jose.proc.BadJWSException: Signed JWT rejected: Invalid signature      <- sửa 1 ký tự payload

JwtTimestampValidator   : Jwt expired at 2026-12-09T16:15:45Z                        <- token hết hạn
JwtClaimValidator       : The iss claim is not valid                                  <- sai issuer
```

Dòng đầu là token bị sửa một ký tự, chết ngay ở tầng chữ ký. Hai dòng sau là token có chữ ký đúng nhưng claim không ổn, chết ở tầng validator.

> 📎 **Để tra mã nguồn (không cần thuộc):** decoder mặc định là `NimbusJwtDecoder`; token không ký là `PlainJWT`; validator claim là `OAuth2TokenValidator` (thời gian: `JwtTimestampValidator`, issuer: `JwtClaimValidator`/`JwtIssuerValidator`).

### 1.3. Vì sao thiết kế như vậy — trade-off

**Vì sao chặn ở filter chứ không ở interceptor của Spring MVC?** Filter chạy trước `DispatcherServlet`, nên nó bảo vệ được cả những thứ không đi qua controller: file tĩnh, trang `/error`, servlet khác, actuator. Interceptor của MVC chỉ thấy những request đã được ánh xạ tới một handler. Cái giá phải trả: ở tầng filter, Spring chưa biết request sẽ tới method nào, nên phân quyền theo URL chỉ dựa được vào đường dẫn và HTTP method. Đó là lý do cần thêm **method security** ở tầng service (mục 5).

**Vì sao cần ba lớp thay vì đăng ký thẳng 14 filter với Tomcat?** Có ba lý do:

1. Tomcat khởi tạo filter ngoài vòng đời của Spring, nên cần một proxy đi tìm bean một cách lười.
2. Gom 14 filter sau một điểm vào duy nhất cho phép làm những việc **chung cho mọi request** (firewall, dọn context trong `finally`) đúng một lần. Nó cũng cho phép có **nhiều chain** với cấu hình khác nhau, ví dụ API stateless dùng JWT và trang admin dùng form login với session. Nếu đăng ký rời từng filter, filter nào cũng phải tự hỏi "request này có thuộc phạm vi của tôi không".
3. Filter nằm bên trong chain thì Tomcat **không** nhìn thấy, nên không bị Boot tự đăng ký thêm lần nữa (trừ khi bạn tự đánh `@Component`, xem sự cố 1 bên dưới).

**Vì sao thứ tự filter cố định?** Vì sai thứ tự là lỗ hổng. CORS đứng sau xác thực thì preflight chết. `ExceptionTranslationFilter` đứng trước filter xác thực thì nó bắt cả lỗi xác thực theo một cách khác hẳn. Anonymous đứng trước xác thực thì mọi request đều thành anonymous. Spring chọn không cho bạn tự xếp nhầm khi dùng DSL. Khi thêm filter tự viết, bạn phải nói rõ nó đứng trước hay sau một filter chuẩn nào, bằng `addFilterBefore/After(…, XxxFilter.class)`.

**Vì sao thiếu token không bị từ chối ngay ở filter xác thực?** Vì filter xác thực chỉ trả lời "bạn là ai", còn "endpoint này có cần đăng nhập không" là việc của `AuthorizationFilter`. Tách hai trách nhiệm này ra giúp một chain phục vụ được cả endpoint công khai lẫn endpoint cần bảo vệ.

> 💡 Liên hệ .NET: `DelegatingFilterProxy`/`FilterChainProxy` tương ứng việc ASP.NET Core gọi `app.UseAuthentication()` rồi `app.UseAuthorization()` trong middleware pipeline; `BearerTokenAuthenticationFilter` + `JwtDecoder` tương ứng `JwtBearerHandler`. Khác biệt chính: ASP.NET Core thường quyết định phân quyền ở endpoint (`[Authorize]`), còn Spring mặc định quyết định ở filter cuối, dựa theo URL.

### 1.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: filter JWT tự viết chạy hai lần, log "token invalid" xuất hiện gấp đôi.**
- *Triệu chứng:* mỗi request in hai dòng log của `JwtAuthFilter`. Đôi khi request bị 401 dù token đúng, vì lần chạy thứ hai không đọc được header nữa (đã bị một wrapper đọc mất).
- *Chẩn đoán:* bật `logging.level.org.springframework.security=TRACE`. Bạn sẽ thấy `JwtAuthFilter` **không** có trong danh sách "Will secure any request with filters", vậy mà nó vẫn chạy.
- *Nguyên nhân:* class được đánh `@Component`. Spring Boot tự đăng ký **mọi bean có kiểu `Filter`** với Tomcat, cộng thêm `addFilterBefore` đưa nó vào chain bảo mật. Kết quả là nó chạy một lần ở cấp Tomcat và một lần trong chain.
- *Sửa:* bỏ `@Component` và tạo filter bằng `new` trong cấu hình; hoặc giữ là bean nhưng khai báo một `FilterRegistrationBean` với `setEnabled(false)` để Boot không đăng ký nó với Tomcat.
- *Phòng:* nếu chỉ cần JWT chuẩn, dùng `oauth2ResourceServer().jwt()` thay vì tự viết.

**Sự cố 2: lỗi validation 400 biến thành 401.**
- *Triệu chứng:* client gửi body sai, đáng lẽ nhận 400 kèm thông báo lỗi, nhưng lại nhận 401 với body rỗng.
- *Chẩn đoán:* log TRACE cho thấy **hai** lượt "Securing". Lượt đầu `POST /auth/login` qua được, lượt hai `Securing POST /error` bị từ chối.
- *Nguyên nhân:* khi có lỗi, Spring Boot xử lý bằng cách **chuyển tiếp (forward)** request sang `/error`. Từ Spring Security 6, `AuthorizationFilter` kiểm quyền cho **mọi kiểu dispatch**, kể cả lượt forward sang trang lỗi (`DispatcherType.ERROR`). Trong khi `/error` lại chưa được `permitAll`, nên lượt thứ hai bị chặn và 400 thành 401.
- *Sửa:* thêm `.requestMatchers("/error").permitAll()`. Module ví dụ đã làm vậy, và comment trong `SecurityConfig` mô tả đúng thí nghiệm này.

**Sự cố 3: thêm chain mới thì chain cũ "biến mất".**
- *Triệu chứng:* sau khi thêm một chain cho `/admin/**` dùng form login, toàn bộ API JWT bắt đầu bị redirect sang trang login.
- *Chẩn đoán:* log có dòng "Trying to match request against DefaultSecurityFilterChain defined as 'adminChain' ... matching [any request]".
- *Nguyên nhân:* chain mới **không có `securityMatcher`**, nên nó khớp mọi request, và lại được xếp `@Order` nhỏ hơn (chạy trước). Vì `FilterChainProxy` chỉ dùng chain đầu tiên khớp, chain API không bao giờ được dùng tới.
- *Sửa:* chain cụ thể phải có `securityMatcher("/api/**")` và `@Order` nhỏ hơn; chain chung không có matcher đặt cuối cùng.

### 1.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Vì sao cần `DelegatingFilterProxy`, sao không đăng ký `FilterChainProxy` thẳng với Tomcat?**
Đáp: Vì Tomcat khởi tạo filter theo vòng đời của nó, không đi qua Spring. Một filter do Tomcat tạo thì không được inject bean, và có thể được tạo ra trước cả khi ApplicationContext sẵn sàng. `DelegatingFilterProxy` là một filter chuẩn, chỉ giữ cái tên `springSecurityFilterChain`. Ở request đầu tiên nó mới đi tìm bean theo tên đó (có khoá theo kiểu double-checked locking), và từ đó về sau chuyển thẳng mọi request cho bean. Nói gọn, nó là cầu nối giữa vòng đời Servlet và vòng đời Spring. Trong Boot, nó được đăng ký tự động với order -100.

**Hỏi: Có nhiều `SecurityFilterChain` thì một request chạy qua mấy chain?**
Đáp: Đúng một. `FilterChainProxy` duyệt các chain theo `@Order` và trả chain **đầu tiên** khớp request. Vì vậy chain cụ thể phải có `securityMatcher` và order nhỏ hơn, còn chain không có matcher (khớp mọi thứ) phải đặt cuối. Nếu không chain nào khớp, request đi tiếp mà không có lớp bảo mật nào.

**Hỏi: Kể thứ tự các filter chính và giải thích vì sao thứ tự đó hợp lý.**
Đáp: Đầu tiên là filter nạp context, rồi filter ghi header bảo mật, `CorsFilter`, `CsrfFilter`, logout, sau đó các filter xác thực như `UsernamePasswordAuthenticationFilter` (form login), `BearerTokenAuthenticationFilter` (JWT), Basic, tiếp theo filter anonymous, và cuối cùng là `ExceptionTranslationFilter` rồi `AuthorizationFilter`. CORS phải trước xác thực vì preflight không có token. Xác thực phải trước anonymous để anonymous chỉ được gắn khi chưa ai đăng nhập. Còn `ExceptionTranslationFilter` đứng ngay trước `AuthorizationFilter` vì nó dùng try/catch quanh phần chain phía sau, nên phải đứng trước thứ nó cần bắt lỗi.

**Hỏi: Request không có header `Authorization` đi tới endpoint cần đăng nhập. Filter nào trả 401?**
Đáp: Không phải `BearerTokenAuthenticationFilter`, vì thấy token null là nó cho qua. Tiếp đó filter anonymous gắn một `Authentication` kiểu anonymous. `AuthorizationFilter` thấy quy tắc `authenticated()` không thoả (anonymous không được tính là đã xác thực) nên ném `AccessDeniedException`. `ExceptionTranslationFilter` bắt lỗi này, thấy người gọi là anonymous, nên gọi **entry point** (thành phần yêu cầu người dùng xác thực) chứ không gọi access denied handler. Kết quả là 401 kèm `WWW-Authenticate: Bearer`. Test `khongCoToken_bi401_kemWwwAuthenticate` chứng minh đúng header này.

**Hỏi: `JwtDecoder` kiểm tra những gì, theo thứ tự nào?**
Đáp: Đầu tiên nó tách token thành ba phần và từ chối ngay token không ký (`alg: none`). Sau đó nó chọn khoá theo danh sách thuật toán được phép **do server cố định** và kiểm chữ ký. Danh sách này là HS256 khi decoder được tạo bằng `withSecretKey`, và mặc định RS256 khi dùng JWK Set. Chỉ khi chữ ký đúng, nó mới chạy các validator trên claim: mặc định kiểm `exp`, `nbf` với lệch đồng hồ 60 giây; có thêm kiểm `iss` khi cấu hình `issuer-uri`. Điểm hay bị quên: **`aud` không được kiểm mặc định**, phải tự thêm `JwtAudienceValidator` hoặc property `spring.security.oauth2.resourceserver.jwt.audiences`. (Nói thêm được tên validator thời gian `JwtTimestampValidator` thì là điểm cộng.)

**Hỏi: Bạn debug một lỗi 403 không rõ nguyên nhân thế nào?**
Đáp: Tôi bật `logging.level.org.springframework.security=TRACE`, gọi lại request, rồi đọc log theo thứ tự. Đầu tiên xem chain nào được chọn. Tiếp theo xem filter xác thực đặt Authentication với **danh sách authority nào**, ở dòng "Set SecurityContextHolder to ... Granted Authorities=[...]". Rồi xem `AuthorizationFilter` kiểm bằng **quy tắc nào**, ở dòng "Checking authorization ... authorities=[...]". Chín phần mười trường hợp là quyền thực tế không khớp quyền yêu cầu, ví dụ thiếu tiền tố `ROLE_` hoặc scope đặt tên khác. Nếu log không có dòng "Sending ... to access denied handler" thì 403 đến từ chỗ khác: `CsrfFilter` (log "Invalid CSRF token found") hoặc `CorsFilter` ("Invalid CORS request").

**Hỏi: Filter tự viết nên kế thừa gì và đặt ở đâu?**
Đáp: Nên kế thừa `OncePerRequestFilter`, lớp này đảm bảo filter chỉ chạy một lần cho mỗi request kể cả khi request bị forward hoặc include. Thêm nó vào chain bằng `http.addFilterBefore(myFilter, BearerTokenAuthenticationFilter.class)` hoặc `addFilterAfter`, và **không** đánh `@Component` để Boot không đăng ký nó lần nữa với Tomcat. Nếu filter cần đặt Authentication, hãy dùng `SecurityContextHolderStrategy` và tạo context mới bằng `createEmptyContext()`, đừng sửa trực tiếp context đang dùng chung.

### 1.6. Trả lời mẫu

**Bản 30 giây.** "Spring Security về bản chất là một chuỗi Servlet Filter chạy trước `DispatcherServlet`. Tomcat gọi `DelegatingFilterProxy`, filter này đi tìm bean `FilterChainProxy` một cách lười vì Tomcat không biết gì về Spring context. `FilterChainProxy` cho request qua firewall, chọn `SecurityFilterChain` đầu tiên khớp, rồi chạy các filter theo một thứ tự cố định: nạp context, CORS, CSRF, xác thực, anonymous, `ExceptionTranslationFilter`, `AuthorizationFilter`. Cuối cùng nó dọn SecurityContext trong `finally`."

**Bản 2 phút.** "Tôi lấy ví dụ một `POST /api/orders` có Bearer JWT. Đầu tiên Tomcat gọi `DelegatingFilterProxy`. Filter này tồn tại vì Tomcat khởi tạo filter ngoài vòng đời Spring, nên nó chỉ giữ tên bean và đi tìm bean ở request đầu tiên. Bean thật là `FilterChainProxy`: nó kiểm URL bằng firewall, chọn chain đầu tiên khớp, và luôn xoá SecurityContext trong `finally` vì thread Tomcat được dùng lại cho request khác.

Bên trong chain, `BearerTokenAuthenticationFilter` lấy token từ header và gọi `AuthenticationManager`. Manager chuyển cho provider JWT, provider này nhờ `JwtDecoder` kiểm token. Decoder từ chối token `alg: none`, kiểm chữ ký với thuật toán do server cố định, rồi mới kiểm `exp` với 60 giây lệch đồng hồ và kiểm `iss`. Sau đó `JwtAuthenticationConverter` đổi claim `scope` thành authority dạng `SCOPE_xxx`, và kết quả được đặt vào `SecurityContextHolder`. Filter anonymous thấy đã có người đăng nhập nên bỏ qua.

Cuối cùng `AuthorizationFilter` lấy quy tắc đầu tiên khớp, ví dụ `hasAuthority('SCOPE_orders.write')`. Thiếu quyền thì nó ném `AccessDeniedException`, `ExceptionTranslationFilter` bắt và trả 403; còn nếu người gọi là anonymous thì trả 401. Thứ tự filter cố định là có lý do: CORS phải trước xác thực vì preflight không có token, và `ExceptionTranslationFilter` dùng try/catch nên phải đứng trước `AuthorizationFilter`. Khi debug, tôi luôn bật TRACE để xem danh sách filter thật và authority thật."

▶ Chạy thử: `mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=LoginAndJwtFlowTest`. Muốn xem log như trên (Git Bash): `LOGGING_LEVEL_ORG_SPRINGFRAMEWORK_SECURITY=TRACE mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=LoginAndJwtFlowTest`. Cấu hình chain ở [`SecurityConfig.java`](../08-spring-security/examples/src/main/java/com/tutorial/security/config/SecurityConfig.java).

📖 Bản full: [Phần 1](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-1-kiến-trúc-spring-security--chuỗi-filter), [Phần 4](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-4-cấu-hình-kiểu-mới--spring-security-6)

---

## 2. Luồng xác thực username/password và lưu mật khẩu

**Interviewer muốn kiểm tra gì.** Hai câu hỏi hay gặp là "mô tả luồng đăng nhập trong Spring Security" và "lưu mật khẩu thế nào?". Ở mức dùng được, bạn biết viết `UserDetailsService`. Ở mức hiểu cơ chế, bạn kể được `ProviderManager` chọn provider ra sao, `DaoAuthenticationProvider` làm gì, và vì sao sai username với sai mật khẩu lại trả cùng một lỗi. Ở mức production, bạn biết chọn cost BCrypt dựa trên độ trễ đo được, và biết cách nâng cấp thuật toán băm mà không bắt người dùng đổi mật khẩu.

### 2.1. Bài toán cụ thể

Endpoint `POST /auth/login` của hệ thống đặt lệnh nhận `{"username":"trader","password":"trader123"}`. Một bản tự viết ngây thơ thường mắc ba lỗi cùng lúc:

```java
// ĐỪNG viết thế này
User u = repo.findByUsername(req.username())
        .orElseThrow(() -> new ApiException(404, "Không tồn tại user"));      // (1) lộ username có tồn tại
if (!sha256(req.password()).equals(u.getPasswordHash()))                      // (2) SHA-256, không salt, so sánh String
    throw new ApiException(401, "Sai mật khẩu");                              // (3) thông báo khác nhau
```

Lỗi (1) và (3) cho phép **dò username** (user enumeration). Kẻ tấn công thử 10.000 email, nhìn thông báo lỗi là biết email nào có tài khoản, rồi tập trung đoán mật khẩu cho đúng những email đó. Thậm chí khi thông báo đã giống nhau, **thời gian phản hồi** vẫn có thể làm lộ: username không tồn tại thì server trả lời ngay, còn username tồn tại thì server phải tốn thời gian băm mật khẩu.

Lỗi (2) nằm ở cách băm. SHA-256 không có salt (một chuỗi ngẫu nhiên trộn vào trước khi băm) nên hai người cùng mật khẩu sẽ có cùng hash, và chỉ cần tra trong **rainbow table** (bảng hash tính sẵn cho hàng tỷ mật khẩu phổ biến) là ra mật khẩu gốc. Tệ hơn, SHA-256 được thiết kế để chạy nhanh, nhanh đến mức một GPU thử được hàng tỷ mật khẩu mỗi giây khi DB bị lộ.

Spring Security giải cả ba lỗi bằng một luồng chuẩn. Bạn chỉ cần cắm vào đó hai thứ: `UserDetailsService` (cách tải user) và `PasswordEncoder` (cách băm và so mật khẩu).

### 2.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** các cơ chế xác thực (form login, HTTP Basic, Bearer token, OAuth2 login, remember-me, endpoint login tự viết), `Authentication`, `AuthenticationManager` (bản chuẩn là `ProviderManager`), `AuthenticationProvider` (bản cho username/password là `DaoAuthenticationProvider`), `UserDetailsService`, `PasswordEncoder`/BCrypt.

#### Trước hết: Spring Security có những cách xác thực nào

**Câu "Spring Security hỗ trợ những cách xác thực nào?" là câu mở rất hay gặp, và câu trả lời gọn là: có sáu cách hay dùng, khác nhau ở chỗ credential nằm ở đâu trong request.** Mỗi cách bật bằng một dòng trong DSL của `HttpSecurity`, và mỗi cách thêm vào chain một filter xác thực riêng (chính là nhóm "các filter xác thực" trong thứ tự filter ở mục 1.2). Điểm chung quan trọng nhất: dù credential đến từ đâu, filter đều đóng gói nó thành một `Authentication` chưa xác thực rồi gọi **cùng một cổng** `AuthenticationManager`, và kết quả cuối cùng luôn được đặt vào `SecurityContextHolder`. Vì vậy hiểu kỹ một luồng (username/password, phần dưới) là hiểu khung của mọi luồng còn lại.

1. **Form login.** Người dùng gõ username/password vào một trang HTML, trình duyệt `POST /login` dạng form; đăng nhập thành công thì Spring lưu context vào **session**, các request sau chỉ cần cookie `JSESSIONID`. Hợp với web render phía server.

   ```java
   http.formLogin(Customizer.withDefaults());   // POST /login với field username, password
   ```

2. **HTTP Basic.** Client gửi username/password ở **mọi request**, trong header `Authorization: Basic <base64(user:pass)>`. Ví dụ `trader:trader123` thành `Authorization: Basic dHJhZGVyOnRyYWRlcjEyMw==`. Base64 chỉ là đổi cách viết, không mã hoá, nên Basic bắt buộc đi qua HTTPS. Hợp với công cụ nội bộ, actuator, script.

   ```java
   http.httpBasic(Customizer.withDefaults());
   ```

3. **Bearer token (resource server).** Client gửi một access token, thường là JWT, trong header `Authorization: Bearer <token>`. Server không thấy mật khẩu nào, chỉ kiểm token. Đây là cách module ví dụ dùng cho mọi API, và là nội dung của mục 1.2 và mục 6. Token có thể là JWT (kiểm cục bộ bằng chữ ký) hoặc token opaque (hỏi lại auth server, mục 7).

   ```java
   http.oauth2ResourceServer(rs -> rs.jwt(Customizer.withDefaults()));      // JWT
   // http.oauth2ResourceServer(rs -> rs.opaqueToken(Customizer.withDefaults()));  // token opaque, gọi introspection
   ```

4. **OAuth2 / OIDC login ("Đăng nhập bằng Google/Keycloak").** Ứng dụng không tự nhận mật khẩu mà chuyển người dùng sang authorization server, nhận về code rồi đổi lấy token (Authorization Code flow, mục 8). Sau đó ứng dụng giữ phiên bằng session như form login.

   ```java
   http.oauth2Login(Customizer.withDefaults());   // cần khai báo client registration trong application.yml
   ```

5. **Remember-me.** Một cookie sống dài (ví dụ 2 tuần) giúp người dùng được tự đăng nhập lại khi session đã hết. Nó luôn đi **kèm** form login chứ không đứng một mình, và được coi là đăng nhập "yếu" (xem câu hỏi nhanh số 6).

   ```java
   http.rememberMe(r -> r.key("mot-khoa-bi-mat-on-dinh").tokenValiditySeconds(14 * 24 * 3600));
   ```

6. **Endpoint login tự viết (JSON) rồi phát token.** Đây là cách module ví dụ làm: một controller `POST /auth/login` nhận JSON, tự gọi `AuthenticationManager`, và nếu thành công thì phát JWT. Từ đó trở đi client dùng cách 3. Cách này không có dòng DSL riêng; nó chỉ cần bean `AuthenticationManager`.

   ```java
   Authentication auth = authenticationManager.authenticate(
           UsernamePasswordAuthenticationToken.unauthenticated(req.username(), req.password()));
   String jwt = tokenService.issue(auth);           // phát access token (mã phát token ở mục 6.2)
   ```

**Ngoài sáu cách trên, còn vài cách ít gặp hơn mà nên biết tên:** xác thực bằng chứng chỉ client X.509 (mTLS), SAML2 cho SSO doanh nghiệp đời cũ, LDAP (thực chất là một provider khác thay cho DB, vẫn dùng form login hoặc Basic ở phía trước), và từ Spring Security 6.4 có thêm đăng nhập bằng mã dùng một lần (one-time token, gửi qua email) và passkey (WebAuthn).

Một ứng dụng có thể bật **nhiều cách cùng lúc** trong cùng một chain (ví dụ vừa form login vừa Basic), hoặc tách ra nhiều chain (API dùng Bearer, trang admin dùng form login, như sự cố 3 ở mục 1.4). Thứ tự các filter xác thực trong chain là cố định, nên request mang loại credential nào thì filter tương ứng xử lý, các filter còn lại thấy không có credential của mình thì cho qua.

> 📎 **Để tra mã nguồn (không cần thuộc):** filter tương ứng: form login = `UsernamePasswordAuthenticationFilter`, Basic = `BasicAuthenticationFilter`, Bearer = `BearerTokenAuthenticationFilter`, OAuth2 login = `OAuth2LoginAuthenticationFilter` (cùng `OAuth2AuthorizationRequestRedirectFilter`), remember-me = `RememberMeAuthenticationFilter`; DSL ít gặp: `x509()`, `saml2Login()`, `oneTimeTokenLogin()`, `webAuthn()`.

> 💡 Liên hệ .NET: sáu cách này tương ứng các authentication scheme trong ASP.NET Core: `AddCookie` (form login + session), `AddJwtBearer` (Bearer), `AddOpenIdConnect` (OAuth2/OIDC login). Khác biệt: ASP.NET Core chọn scheme theo tên (`DefaultScheme`, `[Authorize(AuthenticationSchemes = ...)]`), còn Spring xếp các filter xác thực theo thứ tự cố định và để mỗi filter tự nhận loại credential của mình.

#### Luồng username/password: bốn thành phần

Luồng đăng nhập của Spring được chia cho bốn thành phần, mỗi cái giữ đúng một trách nhiệm. Bạn cần biết vai của từng cái trước khi theo dõi một lần đăng nhập.

- **`Authentication`** là đối tượng đi xuyên suốt luồng, và nó đóng hai vai. Lúc **vào**, nó chứa thông tin người dùng gửi lên: principal là username, credentials là mật khẩu thô, cờ `authenticated = false`. Lúc **ra**, nó chứa kết quả: principal là đối tượng `UserDetails` đầy đủ, kèm danh sách quyền (authorities), cờ `authenticated = true`, và mật khẩu thô đã bị xoá.
- **`AuthenticationManager`** là "cổng" duy nhất mà filter hay controller gọi vào. Nó là interface có đúng một method `authenticate(Authentication)`.
- **`ProviderManager`** là implementation chuẩn của cổng đó. Nó **không tự xác thực**. Nó giữ một danh sách `AuthenticationProvider` và hỏi từng provider "bạn có xử lý loại token này không?" qua method `supports()`, rồi giao việc cho provider trả lời có.
- **`DaoAuthenticationProvider`** là provider dành cho username/password. Nó dùng **`UserDetailsService`** để tải user theo username, và **`PasswordEncoder`** để so mật khẩu người dùng gõ với hash đã lưu.

**Trong thực tế, bạn chỉ phải viết đúng hai bean: một `UserDetailsService` và một `PasswordEncoder`; `ProviderManager` và `DaoAuthenticationProvider` được Spring Boot tự lắp từ hai bean đó.** `UserDetailsService` là interface có đúng một method `loadUserByUsername(String)`, trả về một `UserDetails` gồm ba thứ provider cần: hash mật khẩu, danh sách quyền, và các cờ trạng thái tài khoản (khoá, vô hiệu, hết hạn). Module ví dụ dùng bản in-memory cho gọn:

```java
@Bean
PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();                       // cost mặc định 10
}

@Bean
UserDetailsService users(PasswordEncoder encoder) {
    return new InMemoryUserDetailsManager(
        User.withUsername("trader").password(encoder.encode("trader123")).roles("TRADER").build(),
        User.withUsername("admin").password(encoder.encode("admin123")).roles("ADMIN", "TRADER").build());
}
```

Ứng dụng thật thì đọc từ DB. Đoạn dưới là dạng thường gặp nhất khi phỏng vấn yêu cầu "viết `UserDetailsService` dùng JPA":

```java
@Service
class DbUserDetailsService implements UserDetailsService {
    private final UserRepository repo;
    DbUserDetailsService(UserRepository repo) { this.repo = repo; }

    @Override
    public UserDetails loadUserByUsername(String username) {
        AppUser u = repo.findWithRolesByUsername(username)          // một query JOIN FETCH role (tránh N+1, xem sự cố 3)
                .orElseThrow(() -> new UsernameNotFoundException(username));   // Spring sẽ đổi thành "Bad credentials"
        return User.withUsername(u.getUsername())
                .password(u.getPasswordHash())                      // hash BCrypt đã lưu, KHÔNG phải mật khẩu thô
                .authorities(u.getRoles().stream().map(r -> "ROLE_" + r).toArray(String[]::new))
                .accountLocked(u.isLocked())
                .disabled(!u.isActive())
                .build();
    }
}
```

Đọc đoạn code theo ba điểm. Thứ nhất, khi không tìm thấy user, cứ ném `UsernameNotFoundException` một cách tự nhiên: bạn không cần lo việc giấu nó, vì provider sẽ đổi nó thành lỗi chung (phân tích ngay bên dưới). Thứ hai, method trả về **hash**, không bao giờ so mật khẩu ở đây; việc so là của `PasswordEncoder` bên trong provider. Thứ ba, các cờ `accountLocked`, `disabled` chính là thứ provider kiểm ở bước 5 của bảng bên dưới. Nếu bạn quen ASP.NET Core Identity, `UserDetailsService` đóng vai `IUserStore.FindByNameAsync`, còn `PasswordEncoder` đóng vai `IPasswordHasher`.

> 📎 **Để tra mã nguồn (không cần thuộc):** Boot lắp provider từ hai bean này trong `InitializeUserDetailsBeanManagerConfigurer`; `User.withUsername(...)` trả về `User.UserBuilder`; bản in-memory là `InMemoryUserDetailsManager`, bản JDBC có sẵn là `JdbcUserDetailsManager`.

Giờ hãy theo một lần đăng nhập **sai mật khẩu** của `trader`. Trong module ví dụ, `AuthController` khởi động luồng bằng cách gọi `authenticationManager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(u, p))`:

| Bước | Ở đâu | Chuyện gì xảy ra |
|---|---|---|
| 1 | `AuthController` | Tạo `UsernamePasswordAuthenticationToken(principal="trader", credentials="sai", authenticated=false)` |
| 2 | `ProviderManager` | Duyệt các provider, hỏi từng cái có `supports()` loại token này không. `DaoAuthenticationProvider` trả lời có nên được chọn. Log thật: "Authenticating request with DaoAuthenticationProvider (1/1)" |
| 3 | Provider, trước khi tải user | Ở lần đầu tiên, băm sẵn một chuỗi cố định thành một hash BCrypt **giả** (lát nữa sẽ thấy để làm gì) |
| 4 | `UserDetailsService.loadUserByUsername("trader")` | Trả về `UserDetails` có password `$2a$10$...` và authorities `[ROLE_TRADER]` |
| 5 | Provider, kiểm trạng thái tài khoản | Kiểm tài khoản có bị khoá (`isAccountNonLocked`), bị vô hiệu (`isEnabled`), hết hạn (`isAccountNonExpired`) không. Nếu có thì ném lỗi trạng thái tài khoản (`LockedException`, `DisabledException`...) |
| 6 | Provider, so mật khẩu | `passwordEncoder.matches("sai", "$2a$10$...")` trả false, nên ném `BadCredentialsException("Bad credentials")` |
| 7 | `ProviderManager` | Ghi nhận lỗi. Không còn provider nào khác để thử, nên ném `BadCredentialsException` ra ngoài |
| 8 | `AuthController`/handler | Trả 401 |

Nếu mật khẩu đúng thì bước 6 qua được, và luồng đi tiếp như sau: provider kiểm mật khẩu còn hạn không (`isCredentialsNonExpired`), tạo một đối tượng `Authentication` **mới** đã được xác thực; `ProviderManager` xoá mật khẩu thô khỏi kết quả, rồi phát sự kiện "đăng nhập thành công".

> 📎 **Để tra mã nguồn (không cần thuộc):** bước 3 = `retrieveUser` → `prepareTimingAttackProtection()` (băm chuỗi `"userNotFoundPassword"`); bước 5 = `preAuthenticationChecks`; bước 6 = `additionalAuthenticationChecks`; sau bước 6 khi đúng mật khẩu: `postAuthenticationChecks`, `eraseCredentials()`, `AuthenticationSuccessEvent`.

**Phần quan trọng nhất: username không tồn tại thì sao?** Đây là chỗ bản tự viết hay sai, và Spring xử lý nó bằng hai cơ chế.

**Cơ chế thứ nhất: vẫn tốn đúng một lần BCrypt.** Khi không tìm thấy user, provider **không** ném lỗi ngay. Nó lấy mật khẩu người dùng gõ, so với hash giả đã chuẩn bị ở bước 3, rồi bỏ kết quả đi. Mục đích duy nhất là **tốn thời gian** đúng bằng một lần BCrypt. Nhờ vậy, username không tồn tại cũng mất khoảng thời gian y như username tồn tại mà sai mật khẩu.

**Cơ chế thứ hai: đổi lỗi "không tìm thấy user" thành lỗi chung.** Lớp cha của provider có một cờ, mặc định bật, khiến lỗi `UsernameNotFoundException` không bao giờ lọt ra ngoài mà bị thay bằng `BadCredentialsException("Bad credentials")`, đúng loại lỗi của trường hợp sai mật khẩu.

Kết hợp hai cơ chế, username sai và mật khẩu sai trả về **cùng exception, cùng thông điệp, cùng thời gian**. Kẻ tấn công không còn cách nào phân biệt hai trường hợp, và đây chính là hai thứ mà bản tự viết hầu như luôn thiếu.

> 📎 **Để tra mã nguồn (không cần thuộc):** cơ chế 1 = `DaoAuthenticationProvider#mitigateAgainstTimingAttack`; cơ chế 2 = cờ `hideUserNotFoundExceptions` trong `AbstractUserDetailsAuthenticationProvider`.

**Nếu muốn nhìn cơ chế thứ nhất trong mã nguồn:** phần để đối chiếu, không cần nhớ; khối `catch` có comment tiếng Việt là chỗ "vẫn tốn một lần BCrypt":

```java
// org.springframework.security.authentication.dao.DaoAuthenticationProvider (6.5.11)
private static final String USER_NOT_FOUND_PASSWORD = "userNotFoundPassword";

protected final UserDetails retrieveUser(String username, UsernamePasswordAuthenticationToken authentication) {
    prepareTimingAttackProtection();
    try {
        UserDetails loadedUser = this.getUserDetailsService().loadUserByUsername(username);
        ...
        return loadedUser;
    }
    catch (UsernameNotFoundException ex) {
        mitigateAgainstTimingAttack(authentication);   // vẫn chạy BCrypt một lần cho tốn đúng chừng ấy thời gian
        throw ex;
    }
    ...
}

private void mitigateAgainstTimingAttack(UsernamePasswordAuthenticationToken authentication) {
    if (authentication.getCredentials() != null) {
        String presentedPassword = authentication.getCredentials().toString();
        this.passwordEncoder.get().matches(presentedPassword, this.userNotFoundEncodedPassword);
    }
}
```

Và cơ chế thứ hai, ở lớp cha (phần để đối chiếu):

```java
// AbstractUserDetailsAuthenticationProvider#authenticate (6.5.11, rút gọn)
catch (UsernameNotFoundException ex) {
    if (!this.hideUserNotFoundExceptions) {       // mặc định true
        throw ex;
    }
    throw new BadCredentialsException(this.messages
        .getMessage("AbstractUserDetailsAuthenticationProvider.badCredentials", "Bad credentials"));
}
```

**`ProviderManager` xử lý lỗi từ provider thế nào?** Có một chi tiết đáng biết: không phải lỗi nào nó cũng đối xử như nhau. Nó duyệt từng provider nhận loại token này, và:

- **Provider trả kết quả**: dừng ngay, provider đó thắng.
- **Lỗi trạng thái tài khoản** (bị khoá, vô hiệu, hết hạn): ném ra luôn, không thử provider khác. Lý do là tài khoản đã được xác định chắc chắn là không được phép đăng nhập; cho provider khác thử nữa chỉ tạo cơ hội lách.
- **Lỗi xác thực khác** (như sai mật khẩu): nhớ lại rồi thử provider tiếp theo, vì có thể provider khác (ví dụ LDAP) xác thực được người này.
- **Hết danh sách mà chưa có kết quả**: nhờ tới manager cha nếu có cấu hình.
- **Có kết quả**: xoá mật khẩu thô rồi trả về.

> 📎 **Để tra mã nguồn (không cần thuộc):** lỗi trạng thái tài khoản là `AccountStatusException`; lỗi được nhớ vào biến `lastException`; manager cha là field `parent`; cờ xoá mật khẩu là `eraseCredentialsAfterAuthentication`.

**Nếu muốn nhìn vòng lặp này trong mã nguồn:** phần để đối chiếu, không cần nhớ; hai khối `catch` ứng với hai loại lỗi ở trên:

```java
// ProviderManager#authenticate (6.5.11, rút gọn)
for (AuthenticationProvider provider : getProviders()) {
    if (!provider.supports(toTest)) continue;
    try {
        result = provider.authenticate(authentication);
        if (result != null) { copyDetails(authentication, result); break; }
    }
    catch (AccountStatusException ex) {      // khoá/vô hiệu/hết hạn: ném luôn
        prepareException(ex, authentication);
        throw ex;
    }
    catch (AuthenticationException ex) {     // sai mật khẩu: nhớ lại, thử provider tiếp theo
        lastException = ex;
    }
}
if (result == null && this.parent != null) { ... parent.authenticate(...) ... }
if (result != null) {
    if (this.eraseCredentialsAfterAuthentication && (result instanceof CredentialsContainer)) {
        ((CredentialsContainer) result).eraseCredentials();   // xoá mật khẩu thô khỏi kết quả
    }
    ...
    return result;
}
```

#### BCrypt: hash trông thế nào và cost nghĩa là gì

Phần còn lại của luồng phụ thuộc vào `PasswordEncoder`, và lựa chọn phổ biến nhất là BCrypt. Để hiểu BCrypt, hãy nhìn một hash thật. Chạy `new BCryptPasswordEncoder().encode("trader123")` hai lần, ta được (kết quả thật):

```
$2a$10$7C3JajowMe37AQpkkKB4Ku2QeQYeqCCslk2ftCF7cf.Pb/Qc9Vf9W
$2a$10$GxEDOlOss3UdT737eMSDoO52Yaphv3wNFIzoneYV/LVdtIQBuvuH2
```

Cùng một mật khẩu mà ra hai hash khác nhau, vì mỗi lần encode BCrypt sinh một **salt** ngẫu nhiên mới. Hãy tách chuỗi đầu tiên ra từng phần:

- `$2a$` là phiên bản thuật toán.
- `10` là **cost**, nghĩa là số mũ của 2: BCrypt lặp bước trộn khoá 2^10 = 1.024 vòng. Cost càng cao thì băm càng chậm.
- 22 ký tự tiếp theo (`7C3JajowMe37AQpkkKB4Ku`) là salt 128 bit.
- 31 ký tự cuối là hash thật.

Vì salt và cost **nằm ngay trong chuỗi**, method `matches(raw, hash)` đọc chúng ra từ chính hash đã lưu, băm lại mật khẩu người dùng gõ với đúng salt và cost đó, rồi so kết quả. Bạn không cần một cột `salt` riêng trong DB.

**Cost nên đặt bao nhiêu?** Cost mặc định của `BCryptPasswordEncoder` là **10**. Mỗi lần tăng cost thêm 1, số vòng lặp gấp đôi, nên thời gian băm cũng **gấp đôi**. Đo trên máy chạy tài liệu này (lấy lần nhanh nhất trong 3 lần gọi `matches`, spring-security-crypto 6.5.11):

| Cost | Thời gian một lần `matches` | Ý nghĩa |
|---|---|---|
| 10 | ~91 ms | Mặc định Spring |
| 11 | ~167 ms | |
| 12 | ~290 ms | Mức nhiều hệ thống chọn năm 2024–2026 |
| 13 | ~720 ms | Bắt đầu quá chậm cho endpoint login có tải |

Con số tuyệt đối phụ thuộc CPU, nên đừng học thuộc nó. Điều cần nhớ là **tăng 1 cost thì gấp đôi thời gian**, và cost được chọn bằng cách đo trên phần cứng production sao cho một lần băm mất khoảng vài trăm mili-giây.

> 📎 **Để tra mã nguồn (không cần thuộc):** mặc định 10 nằm trong constructor `BCryptPasswordEncoder`: `this.strength = (strength == -1) ? 10 : strength`.

Vì sao chậm lại tốt? Hãy nhìn từ phía kẻ tấn công đã lấy được DB. Với SHA-256, GPU thử được cỡ hàng tỷ mật khẩu mỗi giây. Với BCrypt cost 10, cùng phần cứng đó chỉ còn cỡ vài chục nghìn mỗi giây. Khoảng cách hàng chục nghìn lần đó chính là thời gian bạn mua được để phát hiện sự cố và bắt người dùng đổi mật khẩu.

> ⚠️ BCrypt chỉ dùng **72 byte đầu** của mật khẩu, phần sau bị bỏ qua. Spring Security 6.5 chủ động từ chối trường hợp này: encode mật khẩu dài hơn sẽ ném `IllegalArgumentException("password cannot be more than 72 bytes")`. Nếu ứng dụng cho phép passphrase dài, hãy giới hạn độ dài ở tầng validate hoặc chuyển sang Argon2.

#### Các PasswordEncoder có sẵn và cách đổi thuật toán

**BCrypt không phải lựa chọn duy nhất: Spring có sẵn bốn encoder nên dùng, một encoder chỉ dùng cho demo, và một encoder "bọc" để đổi thuật toán dần dần.** Interviewer hay hỏi "Spring có những PasswordEncoder nào, chọn cái nào?", nên hãy nhớ danh sách này. Cả bốn encoder nên dùng đều có chung hai tính chất đã phân tích ở trên với BCrypt: salt ngẫu nhiên nằm trong chính chuỗi hash, và chậm có chủ đích với độ chậm chỉnh được.

1. **`BCryptPasswordEncoder`**: lựa chọn mặc định phổ biến nhất, chỉnh độ chậm bằng cost (phần trên).

   ```java
   new BCryptPasswordEncoder(12);                         // cost 12
   ```

2. **`Argon2PasswordEncoder`**: OWASP xếp hạng đầu, vì tốn cả CPU lẫn **bộ nhớ** nên GPU khó chạy song song. Cần thêm thư viện Bouncy Castle.

   ```java
   Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();  // Argon2id với tham số khuyến nghị
   ```

3. **`SCryptPasswordEncoder`**: cũng tốn bộ nhớ như Argon2, ra đời trước, ít được chọn hơn.

   ```java
   SCryptPasswordEncoder.defaultsForSpringSecurity_v5_8();
   ```

4. **`Pbkdf2PasswordEncoder`**: chỉ tốn CPU (lặp HMAC rất nhiều lần), chọn khi tổ chức buộc phải theo chuẩn FIPS.

   ```java
   Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
   ```

5. **`NoOpPasswordEncoder`**: lưu mật khẩu **thô**, không băm gì cả. Nó đã bị đánh dấu deprecated chính là để cảnh báo, chỉ dùng trong test hoặc demo, tuyệt đối không dùng ở production.

6. **`DelegatingPasswordEncoder`**: không tự băm, mà đọc tiền tố trong ngoặc nhọn ở đầu hash để chọn một trong các encoder trên. Đây là encoder mà Spring Boot dùng khi bạn không khai báo bean `PasswordEncoder` nào.

   ```java
   PasswordEncoder encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
   encoder.encode("trader123");      // "{bcrypt}$2a$10$..."  (mã hoá mới luôn dùng bcrypt)
   encoder.matches("trader123", "{argon2}$argon2id$v=19$...");   // đọc tiền tố {argon2} rồi giao cho Argon2
   encoder.matches("trader123", "$2a$10$...");                  // không có tiền tố -> IllegalArgumentException (sự cố 2 ở 2.4)
   ```

**Vì sao cần encoder "bọc" thứ sáu?** Vì DB thật thường chứa hash của nhiều thế hệ: user đăng ký năm 2018 có hash kiểu cũ, user mới có hash BCrypt. Nhờ tiền tố `{id}`, một encoder duy nhất so được cả hai loại, còn mọi mật khẩu **mới** đều được băm bằng thuật toán mặc định (`bcrypt`). Kết hợp với cơ chế nâng cấp hash khi đăng nhập thành công (phần trade-off ngay dưới), bạn chuyển dần toàn bộ DB sang thuật toán mới mà không bắt ai đổi mật khẩu.

> 📎 **Để tra mã nguồn (không cần thuộc):** danh sách id có sẵn nằm trong `PasswordEncoderFactories#createDelegatingPasswordEncoder` (`bcrypt`, `argon2`, `scrypt`, `pbkdf2`, `noop`, cùng vài id cũ như `MD5`, `SHA-256`, `sha256`, `ldap` chỉ để đọc dữ liệu cũ); id mặc định khi encode là `bcrypt`.

### 2.3. Vì sao thiết kế như vậy — trade-off

**Vì sao `AuthenticationManager` chỉ có một method, còn `ProviderManager` duyệt danh sách provider?** Để một ứng dụng hỗ trợ được nhiều cách đăng nhập (username/password từ DB, LDAP, JWT, API key) mà filter chỉ cần gọi một cổng chung. Mỗi provider tự khai báo loại token mình xử lý qua `supports()`. Cái giá: khi có nhiều provider cùng nhận một loại token, thứ tự đăng ký quyết định kết quả. Và lỗi "No AuthenticationProvider found for ..." (`ProviderNotFoundException`, nghĩa là không provider nào nhận loại token bạn gửi) thường làm người mới bối rối.

**Vì sao giấu "username không tồn tại"?** Ở đây bảo mật được ưu tiên hơn trải nghiệm. Thông báo "sai username hoặc mật khẩu" khiến người dùng thật khó biết mình gõ sai chỗ nào, nhưng chặn được việc dò tài khoản. Lưu ý trang đăng ký vẫn có thể làm lộ ("email đã tồn tại"), nên hệ thống nghiêm túc còn rate-limit cả trang đăng ký, hoặc luôn trả "đã gửi email xác nhận" thay vì báo lỗi.

**Vì sao băm chậm có chủ đích?** Vì băm mật khẩu khác băm dữ liệu. Người dùng thật chỉ đăng nhập vài lần mỗi ngày, chậm 100 ms không ai nhận ra. Kẻ tấn công cần thử hàng tỷ lần, chậm 100 ms mỗi lần là không khả thi. Nhưng cái giá rơi vào **CPU của chính server login**: 100 lượt đăng nhập mỗi giây với cost 12 (khoảng 0,3 giây CPU mỗi lượt) sẽ ngốn cỡ 30 core. Vì vậy endpoint login cần rate limit, và không nên tăng cost tuỳ tiện.

**BCrypt, Argon2id hay PBKDF2?** OWASP hiện xếp **Argon2id** đầu tiên, vì nó chậm cả về CPU lẫn bộ nhớ, nên GPU hay phần cứng chuyên dụng (ASIC) khó tăng tốc. BCrypt là lựa chọn tốt khi chưa dùng được Argon2. **PBKDF2** dùng khi cần tuân thủ chuẩn FIPS. Spring có sẵn `Argon2PasswordEncoder` (cần thư viện Bouncy Castle), `Pbkdf2PasswordEncoder`, `SCryptPasswordEncoder`.

**Nâng cấp thuật toán mà không bắt người dùng đổi mật khẩu.** `PasswordEncoderFactories.createDelegatingPasswordEncoder()` tạo ra một `DelegatingPasswordEncoder`, encoder này lưu hash kèm tiền tố cho biết thuật toán, ví dụ `{bcrypt}$2a$10$...` hay `{sha256}...`. Khi so mật khẩu, nó đọc tiền tố để chọn đúng encoder. Khi người dùng đăng nhập thành công với hash kiểu cũ, `DaoAuthenticationProvider` gọi `UserDetailsPasswordService.updatePassword(...)` (nếu bạn cung cấp bean này) để băm lại mật khẩu bằng thuật toán mới. Lúc này là lúc duy nhất server có mật khẩu thô trong tay, và người dùng không hề nhận ra.

### 2.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: endpoint login làm nghẽn cả service.**
- *Triệu chứng:* đúng 9h00 lúc thị trường mở cửa, latency của mọi API tăng vọt, CPU 100%. Thread dump cho thấy hàng chục thread `http-nio-*` đang đứng ở `BCrypt.encipher`.
- *Nguyên nhân:* cost 12–13 gặp một làn sóng đăng nhập, hoặc gặp **credential stuffing** (botnet thử hàng loạt cặp username/mật khẩu bị lộ từ trang khác).
- *Sửa:* rate limit theo IP và theo username ở gateway; tách login sang service hoặc thread pool riêng để không kéo chết API khác; chọn cost dựa trên đo đạc. Khi bị stuffing, thêm CAPTCHA hoặc khoá tạm theo username sau N lần sai.

**Sự cố 2: `There is no PasswordEncoder mapped for the id "null"`.**
- *Triệu chứng:* đăng nhập luôn lỗi 500 sau khi nâng cấp từ Spring Security 4 lên 5+, hoặc khi ai đó chèn user thủ công vào DB.
- *Nguyên nhân:* ứng dụng đang dùng `DelegatingPasswordEncoder` (Boot dùng mặc định khi bạn không khai báo bean encoder), mà hash trong DB không có tiền tố `{bcrypt}`, nên encoder không biết dùng thuật toán nào.
- *Lưu ý về câu chữ của lỗi:* dòng tiêu đề ở trên là thông điệp của Spring Security 5. Ở bản 6.5.11, cùng tình huống đó (hash không có tiền tố) ném `IllegalArgumentException` với thông điệp "Given that there is no default password encoder configured, each password must have a password encoding prefix. Please either prefix this password with '{noop}' or ...". Còn nếu hash có tiền tố nhưng là id lạ (ví dụ `{foo}`), thông điệp là "There is no password encoder mapped for the id 'foo'". Nguyên nhân và cách sửa vẫn như dưới đây.
- *Sửa:* thêm tiền tố cho dữ liệu cũ (`UPDATE users SET password = CONCAT('{bcrypt}', password)`), hoặc khai báo rõ `@Bean PasswordEncoder` là `BCryptPasswordEncoder` nếu toàn bộ dữ liệu đều là BCrypt.

**Sự cố 3: `UserDetailsService` gọi DB chậm làm login chậm gấp đôi.**
- *Triệu chứng:* login mất 800 ms dù BCrypt chỉ tốn 100 ms.
- *Chẩn đoán:* log SQL cho thấy `loadUserByUsername` tải user rồi lazy-load danh sách role, permission qua 3–4 câu query riêng (lỗi N+1).
- *Sửa:* viết một query `JOIN FETCH` role và permission, chỉ lấy những cột cần cho xác thực.

### 2.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `AuthenticationManager`, `ProviderManager`, `AuthenticationProvider` khác nhau thế nào?**
Đáp: `AuthenticationManager` chỉ là interface một method, đóng vai cổng vào. `ProviderManager` là implementation mặc định: nó giữ một danh sách `AuthenticationProvider` (và có thể một manager cha), duyệt từng provider nhận loại token đang có qua `supports()`, và provider đầu tiên trả kết quả khác null là thắng. Còn `AuthenticationProvider` mới là nơi thực sự xác thực, ví dụ `DaoAuthenticationProvider` cho username/password, `JwtAuthenticationProvider` cho Bearer JWT.

**Hỏi: Vì sao đăng nhập sai username và sai mật khẩu nên trả cùng thông báo? Spring làm điều đó thế nào?**
Đáp: Để kẻ tấn công không dò được tài khoản nào tồn tại. Spring làm ở hai tầng. Về thông báo, provider mặc định giấu lỗi "không tìm thấy user": `UsernameNotFoundException` bị đổi thành `BadCredentialsException("Bad credentials")`. Về thời gian, khi không thấy user, `DaoAuthenticationProvider` vẫn gọi `passwordEncoder.matches` trên một hash giả, nên cả hai trường hợp đều tốn đúng một lần BCrypt. (Nói thêm được tên cờ `hideUserNotFoundExceptions` thì là điểm cộng.)

**Hỏi: Salt của BCrypt lưu ở đâu? Có cần cột salt riêng không?**
Đáp: Salt nằm ngay trong chuỗi hash: `$2a$10$`, rồi 22 ký tự salt, rồi 31 ký tự hash. Khi so, `matches` đọc cost và salt từ chuỗi đã lưu để băm lại mật khẩu người dùng gõ, nên không cần cột riêng. Salt cũng không cần giữ bí mật. Nó chỉ cần ngẫu nhiên và khác nhau cho mỗi người, để rainbow table vô dụng và kẻ tấn công không thể "băm một lần rồi so với mọi user".

**Hỏi: Chọn cost BCrypt thế nào?**
Đáp: Tôi đo trên phần cứng production và chọn cost lớn nhất mà một lần băm vẫn nằm trong khoảng chấp nhận được, thường 100–500 ms, có tính tới tải đăng nhập lúc cao điểm. Mỗi lần tăng 1 thì thời gian gấp đôi. Khi tăng cost, hash cũ vẫn verify được vì cost nằm trong chính hash. Muốn băm lại bằng cost mới, tôi dùng `UserDetailsPasswordService` để nâng cấp hash khi người dùng đăng nhập thành công; encoder tự báo "cần nâng cấp" khi cost trong hash thấp hơn cost đang cấu hình (method `upgradeEncoding`, nói thêm được thì là điểm cộng).

**Hỏi: Vì sao không dùng SHA-256 kèm salt là đủ?**
Đáp: Salt chống được rainbow table và chống được việc "băm một lần dùng cho mọi user", nhưng không làm chậm việc đoán mật khẩu của từng user. SHA-256 vẫn nhanh đến mức GPU thử hàng tỷ ứng viên mỗi giây cho một hash. Hàm băm mật khẩu cần **chậm và điều chỉnh được độ chậm** (BCrypt, PBKDF2), tốt hơn nữa là **tốn cả bộ nhớ** (Argon2id, scrypt) để GPU khó chạy song song.

**Hỏi: Sau khi xác thực, mật khẩu thô còn nằm trong bộ nhớ không?**
Đáp: Không, vì `ProviderManager` mặc định xoá mật khẩu thô khỏi kết quả xác thực, đặt `credentials` về null. Có một bẫy: nếu bạn cache đối tượng `UserDetails` (ví dụ một `UserDetailsService` tự viết trả về cùng một instance mỗi lần), việc xoá có thể xoá luôn password hash trong cache, và lần đăng nhập sau sẽ lỗi. Đó là lý do lớp `User` có `eraseCredentials` và các implementation chuẩn luôn trả về bản sao.

**Hỏi: Login API JSON tự viết cho ứng dụng dùng session cần lưu ý gì ở Spring Security 6?**
Đáp: Spring Security 6 không tự lưu context vào session nữa; filter nạp context chỉ nạp chứ không lưu. Vì vậy sau khi `authenticate` thành công, bạn phải tạo context mới, đặt vào holder, **và** gọi `securityContextRepository.saveContext(context, request, response)` với `HttpSessionSecurityContextRepository`. Thiếu bước lưu này thì request tiếp theo lại thành anonymous. Với API JWT như module ví dụ thì không cần, vì mỗi request tự mang token theo.

### 2.6. Trả lời mẫu

**Bản 30 giây.** "Filter hoặc controller login tạo một `UsernamePasswordAuthenticationToken` chưa xác thực rồi gọi `AuthenticationManager`. `ProviderManager` chọn provider hỗ trợ loại token đó, ở đây là `DaoAuthenticationProvider`. Provider này tải user qua `UserDetailsService`, kiểm tài khoản có bị khoá không, so mật khẩu bằng `PasswordEncoder`, rồi trả về `Authentication` đã xác thực kèm danh sách quyền. Mật khẩu được lưu bằng BCrypt hoặc Argon2id, vì chúng chậm có chủ đích và có salt."

**Bản 2 phút.** "Luồng chuẩn của Spring tách trách nhiệm rất rõ: `AuthenticationManager` là cổng duy nhất, `ProviderManager` duyệt các provider theo `supports()`, và `DaoAuthenticationProvider` xử lý username/password bằng `UserDetailsService` cùng `PasswordEncoder`.

Có hai chi tiết bảo mật mà bản tự viết hay thiếu. Một là username không tồn tại được đổi thành đúng `BadCredentialsException` như sai mật khẩu. Hai là provider vẫn chạy BCrypt trên một hash giả, để thời gian phản hồi của hai trường hợp như nhau. Cả hai cùng chống việc dò tài khoản.

Về lưu mật khẩu, BCrypt có cost mặc định 10, mỗi lần tăng 1 thì thời gian gấp đôi; trên máy tôi đo, cost 10 khoảng 90 ms, cost 12 khoảng 300 ms. Tôi chọn cost bằng đo đạc, và luôn kèm rate limit ở endpoint login, vì băm chậm cũng là chi phí CPU của chính mình. Salt nằm luôn trong chuỗi hash nên không cần cột riêng. Khi cần đổi thuật toán, tôi dùng `DelegatingPasswordEncoder` với tiền tố `{bcrypt}`, `{argon2}` và nâng cấp hash dần mỗi khi người dùng đăng nhập thành công."

▶ Chạy thử: `mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=LoginAndJwtFlowTest` (test `saiMatKhau_bi401`); xem `AuthController` và bean `users`/`passwordEncoder` trong [`SecurityConfig.java`](../08-spring-security/examples/src/main/java/com/tutorial/security/config/SecurityConfig.java).

📖 Bản full: [Phần 2](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-2-authentication-flow)

---

## 3. SecurityContextHolder, ThreadLocal và @Async

**Interviewer muốn kiểm tra gì.** "Ở tầng service làm sao biết user hiện tại?" là câu dễ. Câu thật sự là "**vì sao trong method `@Async` lại thấy `null`?**" và "dùng `MODE_INHERITABLETHREADLOCAL` có ổn không?". Người hỏi muốn biết bạn có hiểu rằng `SecurityContextHolder` thực chất chỉ là một `ThreadLocal`, có hiểu hệ quả của việc thread Tomcat được dùng lại cho nhiều request, và đã từng gặp lỗi mất danh tính (hoặc tệ hơn, **nhầm danh tính**) khi chạy bất đồng bộ hay chưa.

### 3.1. Bài toán cụ thể

`OrderService.place` cần ghi lại ai là chủ (`owner`) của lệnh. Truyền username từ controller xuống qua mọi tầng thì quá phiền, nên module ví dụ đọc thẳng user hiện tại như sau:

```java
private static String currentUser() {
    return SecurityContextHolder.getContext().getAuthentication().getName();
}
```

Cách này chạy tốt trong request bình thường. Rồi một ngày bạn thêm tính năng "đặt lệnh xong thì gửi email xác nhận", và cho việc gửi email chạy nền bằng `@Async`:

```java
@Async
public void sendConfirmation(long orderId) {
    String user = SecurityContextHolder.getContext().getAuthentication().getName();  // NullPointerException
    ...
}
```

`getAuthentication()` trả về `null`, và dòng này ném NPE. Một đồng nghiệp "sửa" bằng `SecurityContextHolder.setStrategyName(MODE_INHERITABLETHREADLOCAL)`, và NPE biến mất. Hai tuần sau, khách hàng bob khiếu nại rằng email xác nhận lệnh của anh ta lại **mang tên alice**. Đây là lỗi bảo mật thật, dữ liệu bị rò giữa hai người dùng, và chỉ giải thích được khi bạn hiểu ThreadLocal tương tác với thread pool ra sao.

### 3.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** `SecurityContextHolder` (thực chất là ThreadLocal), `@Async` làm mất context, ba mode lưu (`MODE_THREADLOCAL` mặc định; `MODE_INHERITABLETHREADLOCAL` đừng dùng với pool; `MODE_GLOBAL` chỉ cho desktop), `DelegatingSecurityContextAsyncTaskExecutor`, `ReactiveSecurityContextHolder` cho WebFlux.

**`SecurityContextHolder` thực chất là một ThreadLocal.** Bản thân nó chỉ là một lớp tĩnh, chuyển mọi lời gọi cho một "strategy" (chiến lược lưu trữ). Strategy mặc định bên trong chỉ có đúng một ThreadLocal chứa context. **ThreadLocal** là một biến mà mỗi thread có một bản riêng: thread A đặt giá trị vào thì chỉ thread A đọc ra được.

> 📎 **Để tra mã nguồn (không cần thuộc):** interface strategy là `SecurityContextHolderStrategy`, bản mặc định `ThreadLocalSecurityContextHolderStrategy` giữ một `ThreadLocal<Supplier<SecurityContext>>` (bọc `Supplier` để nạp trì hoãn).

**`SecurityContextHolder` có ba chế độ lưu (strategy), và câu hỏi "có mấy mode, khác nhau thế nào?" là câu hỏi kinh điển.** Chế độ được chọn một lần cho cả JVM, bằng system property `spring.security.strategy` hoặc bằng lời gọi `SecurityContextHolder.setStrategyName(...)` lúc khởi động:

1. **`MODE_THREADLOCAL`** (mặc định): mỗi thread một context riêng, như đã mô tả ở trên. Đúng cho mô hình "một request một thread" của Servlet.
2. **`MODE_INHERITABLETHREADLOCAL`**: như trên, nhưng thread con **được tạo ra** từ một thread có context thì sao chép context đó. Nghe như lời giải cho `@Async`, nhưng sai với thread pool, phần dưới sẽ chứng minh bằng một chương trình chạy thật.
3. **`MODE_GLOBAL`**: **cả JVM dùng chung một context duy nhất**. Chỉ hợp với ứng dụng desktop một người dùng (ví dụ app Swing). Dùng trong server thì mọi request thấy cùng một user, tức là lỗi bảo mật nghiêm trọng; Javadoc của Spring ghi rõ mode này "chắc chắn không phù hợp cho server".

```java
// cách đặt mode (chỉ để biết; trong server hãy giữ mặc định)
SecurityContextHolder.setStrategyName(SecurityContextHolder.MODE_INHERITABLETHREADLOCAL);
// hoặc: java -Dspring.security.strategy=MODE_INHERITABLETHREADLOCAL -jar app.jar
```

**Trong code ứng dụng, có bốn cách lấy user hiện tại, và cả bốn đều đọc cùng một context ở trên.** Khác nhau chỉ ở chỗ cách nào dễ test và dễ đọc hơn:

```java
// 1. Gọi thẳng holder: dùng được ở MỌI tầng (service, repository, AOP), nhưng phụ thuộc biến tĩnh, khó test
String name = SecurityContextHolder.getContext().getAuthentication().getName();

// 2. Tham số Authentication trong controller: Spring MVC tự truyền vào
@GetMapping("/api/me") Map<String, Object> me(Authentication auth) { ... auth.getName(), auth.getAuthorities() ... }

// 3. Tham số Principal (chuẩn Java): chỉ có getName()
@GetMapping("/api/hello") String hello(Principal principal) { return "Xin chào " + principal.getName(); }

// 4. @AuthenticationPrincipal: lấy thẳng "principal" bên trong Authentication, đúng kiểu
@GetMapping("/api/me2") String me2(@AuthenticationPrincipal Jwt jwt) { return jwt.getClaimAsString("sub"); }   // resource server
// với form login thì principal là UserDetails:  me3(@AuthenticationPrincipal UserDetails user)
```

Quy tắc chọn đơn giản: trong controller dùng cách 2 hoặc 4 (tham số tường minh, test chỉ cần truyền giá trị giả), còn ở tầng service mà không muốn truyền tham số xuống thì dùng cách 1. Bên ASP.NET Core, cách 2 và 4 tương ứng `HttpContext.User` / `ClaimsPrincipal` được truyền vào controller, còn cách 1 tương ứng `IHttpContextAccessor`.

Điều này giải thích một điều thoạt nghe vô lý: `SecurityContextHolder` là biến tĩnh, "toàn cục", vậy mà mỗi request lại thấy một user khác nhau. Lý do là mô hình Servlet truyền thống cho **mỗi request chiếm một thread từ đầu tới cuối**, và mỗi thread có bản context riêng.

Để thấy rõ, hãy theo dõi vòng đời context trên một thread Tomcat tên `http-nio-8081-exec-3` qua hai request liên tiếp:

| Thời điểm | Ai làm | ThreadLocal của exec-3 chứa |
|---|---|---|
| Request 1 tới (alice) | Filter nạp context chuẩn bị nạp (trì hoãn) | rỗng |
| | `BearerTokenAuthenticationFilter` đặt Authentication | alice |
| | Controller, service đọc `getContext()` | alice |
| Request 1 kết thúc | `FilterChainProxy` gọi `finally { clearContext(); }` | rỗng |
| Request 2 tới (bob), cùng exec-3 | ... | bob |

Dòng "Request 1 kết thúc" là dòng quan trọng nhất. Thread Tomcat không bị huỷ sau request mà quay về pool để phục vụ request khác. Nếu bước `clearContext` không tồn tại, request tiếp theo trên cùng thread (ví dụ một người **không gửi token** gọi endpoint `permitAll`) có thể đọc ra alice. Đó là lý do việc dọn context nằm trong `finally` của điểm vào chung (mục 1.2), không phụ thuộc vào filter nào.

**Vì sao `@Async` thấy `null`?** `@Async` đẩy method sang chạy trên một thread của `TaskExecutor`, không phải thread request. ThreadLocal của thread executor đó chưa từng được ai đặt gì vào, nên `getAuthentication()` trả về `null`.

**Vì sao inheritable mode còn nguy hiểm hơn?** Mode này dùng `InheritableThreadLocal`, một loại ThreadLocal tự sao chép giá trị từ thread cha sang thread con. Điểm mấu chốt là nó sao chép **tại thời điểm thread con được tạo ra**, không phải lúc bạn giao task cho thread đó. Mà thread pool chỉ tạo worker một lần rồi dùng lại mãi. Chương trình Java thuần dưới đây (đã chạy thật bằng `java InheritLeak.java`) mô phỏng đúng tình huống này, dùng thread `main` đóng vai thread request và một pool một thread đóng vai `@Async`:

```java
import java.util.concurrent.*;

public class InheritLeak {
    static final ThreadLocal<String> PLAIN = new ThreadLocal<>();
    static final InheritableThreadLocal<String> INHERIT = new InheritableThreadLocal<>();

    public static void main(String[] args) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(1);   // giống @Async với pool nhỏ

        // "request" của alice chạy trên thread main
        PLAIN.set("alice"); INHERIT.set("alice");
        pool.submit(() -> System.out.println("task 1: plain=" + PLAIN.get() + ", inheritable=" + INHERIT.get())).get();
                                                                  // worker được tạo NGAY LÚC NÀY, chép "alice"

        // request sau của bob, cùng pool (thread worker đã được tạo lúc alice)
        PLAIN.set("bob"); INHERIT.set("bob");
        pool.submit(() -> System.out.println("task 2: plain=" + PLAIN.get() + ", inheritable=" + INHERIT.get())).get();
                                                                  // dùng lại worker cũ, không chép gì thêm
        pool.shutdown();
    }
}
```

Kết quả:

```
task 1: plain=null, inheritable=alice
task 2: plain=null, inheritable=alice
```

Hai cột kể hai câu chuyện khác nhau:

- **Cột `plain`** là lỗi NPE ban đầu: ThreadLocal thường không sang được thread khác, nên cả hai task đều thấy `null`.
- **Cột `inheritable` ở dòng 2** là lỗi bảo mật: task của bob chạy dưới danh tính alice. Worker được sinh ra trong "request" của alice, chép giá trị "alice" lúc đó, và giữ bản sao ấy mãi mãi. Khi bob submit task, không có lần chép nào xảy ra nữa.

**Cách đúng: chụp context lúc giao task, dọn sạch sau khi chạy.** Spring Security có sẵn các lớp bọc (wrapper) làm đúng việc này. Ví dụ `DelegatingSecurityContextRunnable`: khi được tạo ra trên thread request, nó chụp lại context của thread đó. Khi chạy trên worker, nó đi ba bước:

1. **Trước khi chạy**, nó ghi nhớ context hiện có của worker, thường là rỗng.
2. **Trong lúc chạy**, nó đặt context đã chụp lúc submit vào worker, nên task thấy đúng người đã giao nó.
3. **Sau khi chạy** (trong `finally`), nó trả worker về trạng thái ban đầu: xoá sạch nếu trước đó rỗng, hoặc đặt lại context cũ nếu worker vốn đã có context.

Khác biệt cốt lõi so với inheritable mode là thời điểm chụp: mỗi task mang theo context **của người giao task đó**, không phải của người tình cờ có mặt lúc worker được tạo.

**Nếu muốn nhìn ba bước này trong mã nguồn:** phần để đối chiếu, không cần nhớ:

```java
// org.springframework.security.concurrent.DelegatingSecurityContextRunnable#run (6.5.11)
public void run() {
    this.originalSecurityContext = this.securityContextHolderStrategy.getContext();
    try {
        this.securityContextHolderStrategy.setContext(this.delegateSecurityContext);  // context chụp lúc submit
        this.delegate.run();
    }
    finally {
        SecurityContext emptyContext = this.securityContextHolderStrategy.createEmptyContext();
        if (emptyContext.equals(this.originalSecurityContext)) {
            this.securityContextHolderStrategy.clearContext();        // trả worker về trạng thái sạch
        }
        else {
            this.securityContextHolderStrategy.setContext(this.originalSecurityContext);
        }
        this.originalSecurityContext = null;
    }
}
```

Để áp dụng cho `@Async`, bạn bọc executor bằng phiên bản tương ứng:

```java
@Configuration
@EnableAsync
class AsyncConfig {
    @Bean(name = "taskExecutor")   // tên mà @Async tìm mặc định
    Executor taskExecutor() {
        ThreadPoolTaskExecutor pool = new ThreadPoolTaskExecutor();
        pool.setCorePoolSize(4);
        pool.initialize();
        return new DelegatingSecurityContextAsyncTaskExecutor(pool);   // mỗi task mang context của người submit
    }
}
```

Với `CompletableFuture.supplyAsync(..., executor)`, bạn truyền vào một executor đã bọc bằng `DelegatingSecurityContextExecutor`.

Cũng có một lựa chọn khác, thường **rõ ràng hơn**: truyền thông tin user tường minh làm tham số, ví dụ `sendConfirmation(orderId, username)`. Task bất đồng bộ có thể chạy sau khi request đã kết thúc từ lâu, khi token đã hết hạn. Thứ nó cần là dữ liệu (tên người nhận email), không phải một "phiên đăng nhập".

### 3.3. Vì sao thiết kế như vậy — trade-off

**Vì sao dùng ThreadLocal?** Để code nghiệp vụ không phải mang đối tượng `Authentication` qua chữ ký của mọi method, và để các tầng AOP như `@PreAuthorize` hay auditing của Spring Data (`AuditorAware`, tự điền `created_by`) đọc được user mà không cần tham số. Cái giá là một **phụ thuộc ngầm** vào điều kiện "đang chạy trên thread của request". Mọi chỗ đổi thread đều làm mất context: `@Async`, executor, `parallelStream`, `@Scheduled`, Kafka listener.

**Vì sao mặc định không dùng inheritable?** Vì trong ứng dụng server, thread gần như luôn đến từ pool. Sao chép lúc tạo thread cho ra kết quả sai một cách im lặng, tệ hơn nhiều so với một giá trị `null` gây lỗi ồn ào mà ai cũng thấy.

**Vì sao từ Spring Security 6, filter nạp context không tự lưu context nữa?** Ở bản 5, filter tiền nhiệm tự động lưu context vào session ở cuối mỗi request, dẫn tới những lần ghi session ngoài ý muốn và khó dự đoán. Bản 6 bắt chính cơ chế xác thực **tự quyết định** có lưu hay không, bằng cách gọi `securityContextRepository.saveContext`. Ví dụ `BearerTokenAuthenticationFilter` chỉ lưu trong phạm vi một request, đúng tinh thần stateless. Ngoài ra context còn được nạp **trì hoãn** (chỉ nạp khi có người đọc), nên request tới endpoint công khai không phải tốn công đọc session.

> 📎 **Để tra mã nguồn (không cần thuộc):** filter bản 6 là `SecurityContextHolderFilter`, bản 5 là `SecurityContextPersistenceFilter`; repository theo request là `RequestAttributeSecurityContextRepository`, theo session là `HttpSessionSecurityContextRepository`.

**WebFlux và virtual thread thì sao?** WebFlux không theo mô hình "một request một thread": một request có thể nhảy qua nhiều thread. Vì vậy nó dùng `ReactiveSecurityContextHolder`, lưu context trong Reactor `Context`, một kho dữ liệu đi theo chuỗi `Mono`/`Flux` thay vì gắn với thread. Với virtual thread (Java 21, `spring.threads.virtual.enabled=true`), mỗi request vẫn chạy trọn trên một virtual thread riêng, nên ThreadLocal vẫn đúng. Nhưng `@Async` vẫn chạy trên thread khác, nên vấn đề y hệt như trên.

> 💡 Liên hệ .NET: `HttpContext.User` và `IHttpContextAccessor` dựa trên `AsyncLocal<T>`, nên giá trị tự "chảy" theo `await` sang phần code chạy tiếp. Bên Java, ThreadLocal không tự chảy như vậy, nên bạn phải sao chép tường minh.

### 3.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: `AuthenticationCredentialsNotFoundException` trong job.**
- *Triệu chứng:* job `@Scheduled` đối soát cuối ngày gọi `OrderService.listMine()` và chết với "An Authentication object was not found in the SecurityContext". Test `MethodSecurityTest.khongCoUserTrongContext_biChanNgay` tái hiện đúng lỗi này.
- *Nguyên nhân:* job không xuất phát từ request nào, không có ai đăng nhập, trong khi method lại có `@PreAuthorize`.
- *Sửa:* cho job gọi một method nội bộ không cần quyền người dùng; hoặc đặt có chủ đích một context "system" trong job (tạo `SecurityContext` mới chứa một `Authentication` kỹ thuật) và nhớ dọn nó trong `finally`.

**Sự cố 2: nhầm danh tính giữa các user.**
- *Triệu chứng:* log audit ghi `created_by = alice` cho thao tác của bob. Lỗi xuất hiện ngẫu nhiên và khó tái hiện ở máy dev, vì ở đó pool lớn và ít tải.
- *Chẩn đoán:* tìm `MODE_INHERITABLETHREADLOCAL` hoặc system property `spring.security.strategy` trong cấu hình; hoặc tìm code tự gọi `setContext` trong task mà không `clearContext` trong `finally`.
- *Sửa:* về lại mode mặc định, dùng `DelegatingSecurityContext*` hoặc truyền tham số tường minh.
- *Phòng:* viết test tích hợp chạy hai user liên tiếp trên pool kích thước 1, đúng như chương trình `InheritLeak` ở trên.

**Sự cố 3: `parallelStream()` trong service mất user ngẫu nhiên.**
- *Triệu chứng:* một phần phần tử xử lý được, một phần ném NPE.
- *Nguyên nhân:* `parallelStream` chia việc: một phần chạy trên chính thread gọi (có context), phần còn lại chạy trên `ForkJoinPool.commonPool` (không có context).
- *Sửa:* lấy user ra một biến cục bộ trước khi vào stream, rồi dùng biến đó bên trong.

### 3.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Lấy user hiện tại trong controller có cách nào gọn hơn `SecurityContextHolder`?**
Đáp: Có. Khai báo tham số `@AuthenticationPrincipal Jwt jwt` (với resource server) hoặc `@AuthenticationPrincipal UserDetails user` (với form login), hoặc đơn giản là tham số `Authentication auth` hay `Principal`. Spring MVC lấy giá trị từ cùng SecurityContext đó, nhưng code dễ test hơn vì không đụng tới biến tĩnh.

**Hỏi: Ai xoá SecurityContext sau request? Nếu không xoá thì sao?**
Đáp: `FilterChainProxy`, điểm vào chung của mọi request, xoá context trong khối `finally`. Nếu không xoá, thread Tomcat quay về pool vẫn mang Authentication cũ, và request kế tiếp chạy trên thread đó (kể cả request không có token) có thể bị coi là user trước.

**Hỏi: Vì sao `@Async` thấy null và sửa thế nào?**
Đáp: Vì context nằm trong ThreadLocal của thread request, còn `@Async` chạy trên thread của executor, nơi ThreadLocal trống. Tôi sửa bằng cách bọc executor bằng `DelegatingSecurityContextAsyncTaskExecutor`: nó chụp context lúc submit, đặt vào worker khi chạy và dọn khi xong. Hoặc tôi truyền thông tin user làm tham số. Với tác vụ chạy lâu, tôi ưu tiên tham số tường minh vì nó không phụ thuộc vào phiên đăng nhập.

**Hỏi: `MODE_INHERITABLETHREADLOCAL` có dùng được không?**
Đáp: Chỉ an toàn khi mỗi tác vụ tạo một thread mới, điều hiếm thấy trong server. Với thread pool, worker sao chép context **lúc được tạo** và giữ mãi, nên tác vụ của người đến sau chạy dưới danh tính của người đầu tiên. Đây là lỗi rò dữ liệu giữa các user, nguy hiểm hơn nhiều so với NPE.

**Hỏi: WebFlux lưu SecurityContext ở đâu?**
Đáp: Trong Reactor `Context` gắn với chuỗi `Mono`/`Flux`, đọc qua `ReactiveSecurityContextHolder.getContext()`. Một request WebFlux có thể nhảy qua nhiều thread event loop, nên ThreadLocal không dùng được.

**Hỏi: Test một method có `@PreAuthorize` mà không dựng cả HTTP thì đặt user thế nào?**
Đáp: Dùng `@WithMockUser(username = "alice", authorities = {...})` của `spring-security-test`. Annotation này tạo SecurityContext trước test và dọn sau test. Module ví dụ (`MethodSecurityTest`) gọi thẳng `OrderService` theo cách này. Nếu test JWT qua MockMvc thì dùng post-processor `jwt()`.

### 3.6. Trả lời mẫu

**Bản 30 giây.** "`SecurityContextHolder` mặc định lưu context trong một ThreadLocal, khớp với mô hình mỗi request một thread; `FilterChainProxy` xoá nó trong `finally` vì thread Tomcat được dùng lại. `@Async` hay executor chạy trên thread khác nên thấy null. Tôi bọc executor bằng `DelegatingSecurityContextAsyncTaskExecutor` hoặc truyền user làm tham số, và không bao giờ dùng inheritable mode với thread pool."

**Bản 2 phút.** "Spring Security cho code ở mọi tầng đọc user hiện tại qua `SecurityContextHolder`, mà thực chất là một ThreadLocal. Cách này đúng vì trong Servlet, một request chạy trọn trên một thread: filter xác thực đặt Authentication, controller và `@PreAuthorize` đọc nó, và `FilterChainProxy` dọn nó trong `finally` để thread quay về pool sạch sẽ.

Hệ quả là mọi chỗ đổi thread đều làm mất context: `@Async`, `CompletableFuture`, `parallelStream`, job định kỳ. Cách sửa ngây thơ là bật `MODE_INHERITABLETHREADLOCAL`, nhưng nó sai: inheritable chỉ sao chép lúc tạo thread, mà pool tạo worker một lần, nên task của bob có thể chạy với danh tính alice. Tôi minh hoạ được điều này với một pool một thread.

Cách đúng là chụp context lúc submit bằng `DelegatingSecurityContextRunnable` hoặc `DelegatingSecurityContextAsyncTaskExecutor`. Với tác vụ dài, tốt hơn nữa là truyền dữ liệu user tường minh. Còn WebFlux thì không dựa vào thread, nên dùng `ReactiveSecurityContextHolder` trên Reactor Context."

▶ Chạy thử: `mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=MethodSecurityTest` (test `khongCoUserTrongContext_biChanNgay` tái hiện job không có user).

📖 Bản full: [Phần 3](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-3-securitycontextholder--threadlocal)

---

## 4. 401 hay 403: ExceptionTranslationFilter và các đường tắt

**Interviewer muốn kiểm tra gì.** "401 và 403 khác nhau thế nào?" thì ai cũng trả lời được. Những câu dùng để phân loại ứng viên là: "**Spring Security sinh ra 401/403 ở đâu?**", "vì sao user chưa đăng nhập bị từ chối quyền lại nhận 401 chứ không phải 403?", và "vì sao endpoint của tôi trả 500 thay vì 403?". Người từng debug production biết rằng không phải mọi 401/403 đều đi qua cùng một chỗ.

### 4.1. Bài toán cụ thể

Vì sao phải trả đúng mã? Vì client hành động dựa trên mã đó. Frontend của hệ thống đặt lệnh có logic: nhận **401** thì gọi `/refresh` lấy access token mới rồi thử lại; nhận **403** thì hiện thông báo "Bạn không có quyền". Nếu backend trả sai mã, chuyện gì xảy ra?
- Trả 403 cho token hết hạn: frontend báo "không có quyền" thay vì refresh, người dùng phải đăng nhập lại vô cớ.
- Trả 401 cho trường hợp thiếu quyền: frontend refresh, thử lại, lại nhận 401, rơi vào **vòng lặp refresh vô hạn**.
- Trả 500 cho `AccessDeniedException` (do một `@ControllerAdvice` bắt nhầm): cảnh báo lỗi hệ thống bắn liên tục, người trực on-call bị đánh thức chỉ vì một lỗi phân quyền bình thường.

Định nghĩa chính xác của hai mã:
- **401 Unauthorized**, dù tên là "unauthorized", thực chất nghĩa là **"chưa xác thực"**: không có, sai, hoặc hết hạn thông tin xác thực. Response phải kèm header `WWW-Authenticate` để nói cho client biết cần xác thực bằng cách nào.
- **403 Forbidden** nghĩa là "**tôi đã biết bạn là ai, nhưng bạn không được phép**". Xác thực lại cũng không giúp gì.

### 4.2. Bên trong hoạt động thế nào — đi từng bước

#### Đường chính: ExceptionTranslationFilter

**Cần nhớ:** 401 = chưa xác thực, 403 = biết bạn là ai nhưng không cho; `ExceptionTranslationFilter` dịch lỗi thành 401 qua `AuthenticationEntryPoint` hoặc 403 qua `AccessDeniedHandler`; anonymous bị từ chối quyền thì vẫn là 401; có những đường tắt không đi qua filter này.

Phần lớn 401/403 được sinh ra ở một filter duy nhất là `ExceptionTranslationFilter`. Như tên gọi, việc của nó là "dịch" exception bảo mật thành response HTTP. Nó bọc **toàn bộ phần chain phía sau nó** trong một khối try/catch. Phần phía sau gồm chủ yếu là `AuthorizationFilter`, nhưng cũng gồm cả `DispatcherServlet`, controller và service.

Khi bắt được một exception, việc đầu tiên nó làm là **lục cả chuỗi cause** (exception gốc, exception bọc nó, exception bọc tiếp...) để tìm một exception bảo mật. Lý do: exception ném từ controller sẽ bị `DispatcherServlet` bọc trong `ServletException` trước khi bay ra ngoài, nên nếu chỉ nhìn lớp vỏ ngoài cùng thì sẽ không nhận ra. Nếu tìm không thấy exception bảo mật nào, filter ném lại nguyên trạng, vì đó là lỗi nghiệp vụ, không phải việc của nó. Nếu thấy, nó phân loại và xử lý. Toàn bộ logic có thể vẽ thành cây quyết định:

```
exception bay lên tới ExceptionTranslationFilter
├── là AuthenticationException?             ──► AuthenticationEntryPoint ──► 401 (+ WWW-Authenticate) / redirect /login
├── là AccessDeniedException?
│     ├── user là anonymous hoặc remember-me ──► AuthenticationEntryPoint ──► 401
│     └── user đã xác thực đầy đủ            ──► AccessDeniedHandler     ──► 403
└── khác (NPE, lỗi nghiệp vụ...)            ──► ném lại ──► Spring Boot /error ──► 500
```

Hai thuật ngữ trong cây: **`AuthenticationEntryPoint`** là thành phần "yêu cầu người dùng xác thực" (với API thì trả 401 kèm `WWW-Authenticate`, với web thì redirect sang trang login), còn **`AccessDeniedHandler`** là thành phần "từ chối" (trả 403).

**Nhánh "anonymous → 401" là chi tiết interviewer thích hỏi.** Nhắc lại từ mục 1: filter anonymous luôn gắn một `Authentication` kiểu anonymous cho request chưa đăng nhập. Vì vậy khi tới `AuthorizationFilter`, request trông như "có một người, nhưng người này không thoả `authenticated()`", và filter ném `AccessDeniedException`, cùng loại lỗi với thiếu quyền. Nếu cứ thế trả 403, client sẽ hiểu là "có đăng nhập cũng vô ích", trong khi lý do thật là chưa đăng nhập. `ExceptionTranslationFilter` sửa lại ngữ nghĩa này: thấy người gọi là anonymous thì chuyển sang entry point và trả 401. Người đăng nhập bằng remember-me (tự đăng nhập lại bằng cookie dài hạn) cũng bị coi là "chưa đủ", để buộc họ đăng nhập lại trước những thao tác nhạy cảm.

> 📎 **Để tra mã nguồn (không cần thuộc):** lục chuỗi cause bằng `ThrowableAnalyzer`; phân nhánh ở `handleSpringSecurityException` → `handleAccessDeniedException`; kiểm anonymous bằng `AuthenticationTrustResolver.isAnonymous`; lỗi chuyển cho entry point là `InsufficientAuthenticationException` ("Full authentication is required to access this resource"); token anonymous là `AnonymousAuthenticationToken`.

**Nếu muốn nhìn cây quyết định này trong mã nguồn:** phần để đối chiếu, không cần nhớ; comment tiếng Việt đánh dấu chỗ lục chuỗi cause và hai lối ra 401/403:

```java
// org.springframework.security.web.access.ExceptionTranslationFilter (6.5.11, rút gọn)
private void doFilter(HttpServletRequest request, HttpServletResponse response, FilterChain chain) ... {
    try {
        chain.doFilter(request, response);
    }
    catch (IOException ex) {
        throw ex;
    }
    catch (Exception ex) {
        // tìm trong CẢ CHUỖI cause, vì exception từ controller bị DispatcherServlet bọc trong ServletException
        Throwable[] causeChain = this.throwableAnalyzer.determineCauseChain(ex);
        RuntimeException securityException = (AuthenticationException) this.throwableAnalyzer
            .getFirstThrowableOfType(AuthenticationException.class, causeChain);
        if (securityException == null) {
            securityException = (AccessDeniedException) this.throwableAnalyzer
                .getFirstThrowableOfType(AccessDeniedException.class, causeChain);
        }
        if (securityException == null) {
            rethrow(ex);                                // lỗi nghiệp vụ: không phải việc của tôi
        }
        if (response.isCommitted()) {
            throw new ServletException("Unable to handle the Spring Security Exception "
                    + "because the response is already committed.", ex);
        }
        handleSpringSecurityException(request, response, chain, securityException);
    }
}

private void handleAccessDeniedException(HttpServletRequest request, HttpServletResponse response,
        FilterChain chain, AccessDeniedException exception) throws ServletException, IOException {
    Authentication authentication = this.securityContextHolderStrategy.getContext().getAuthentication();
    boolean isAnonymous = this.authenticationTrustResolver.isAnonymous(authentication);
    if (isAnonymous || this.authenticationTrustResolver.isRememberMe(authentication)) {
        AuthenticationException ex = new InsufficientAuthenticationException(
            this.messages.getMessage("ExceptionTranslationFilter.insufficientAuthentication",
                "Full authentication is required to access this resource"));
        ex.setAuthenticationRequest(authentication);
        sendStartAuthentication(request, response, chain, ex);   // -> AuthenticationEntryPoint: 401 / redirect /login
    }
    else {
        this.accessDeniedHandler.handle(request, response, exception);   // -> 403
    }
}
```

Với resource server, Spring dùng một entry point và một handler riêng cho Bearer token. Cả hai đều ghi header `WWW-Authenticate` theo chuẩn RFC 6750, kèm mã lỗi như `invalid_token` hay `insufficient_scope`. Các test của module ví dụ khẳng định giá trị thật cho từng tình huống:

| Tình huống | Đường đi | Kết quả (theo test) |
|---|---|---|
| Không có token, gọi `/api/me` | anonymous → `AuthorizationFilter` từ chối → ETF → entry point | 401, `WWW-Authenticate: Bearer` |
| Token bị sửa payload | `BearerTokenAuthenticationFilter` bắt lỗi → entry point (đường tắt, xem dưới) | 401, header chứa `invalid_token` |
| Token hết hạn | như trên | 401, header chứa `expired` |
| Token sai `iss` | như trên | 401 |
| viewer `POST /api/orders` | xác thực OK → `AuthorizationFilter` từ chối → ETF → access denied handler | 403, header chứa `insufficient_scope` |
| trader `GET /api/admin/stats` | như trên | 403 |
| anonymous `GET /api/admin/stats` | anonymous → ETF → entry point | **401**, không phải 403 |

(ETF là viết tắt của `ExceptionTranslationFilter`.)

> 📎 **Để tra mã nguồn (không cần thuộc):** entry point và handler của resource server là `BearerTokenAuthenticationEntryPoint` và `BearerTokenAccessDeniedHandler`.

#### Các đường tắt không đi qua ExceptionTranslationFilter

`ExceptionTranslationFilter` chỉ bắt được exception từ những gì đứng **sau** nó. Những filter đứng **trước** nó không thể nhờ nó dịch lỗi, nên phải tự trả response. Có bốn đường tắt như vậy:

1. **Token Bearer sai hoặc hết hạn.** Như đã thấy ở mục 1.2, `BearerTokenAuthenticationFilter` tự gọi failure handler trong khối `catch`. Handler mặc định chỉ chuyển tiếp sang entry point của Bearer, nên kết quả là 401 với `error="invalid_token"`. Có một ngoại lệ quan trọng: nếu lỗi thuộc loại **"dịch vụ xác thực hỏng"** thì handler không trả 401 mà **ném lên**, thành **500**.

   Nhớ lại mục 1.2: provider JWT chia lỗi làm hai loại. Lỗi do bản thân token (hỏng, sai chữ ký, hết hạn) ra 401. Còn lỗi hệ thống, ví dụ **không tải được bộ khoá công khai (JWKS)** từ Keycloak, được đổi thành loại "dịch vụ xác thực hỏng", nên bị ném lên và ra **500**. Thiết kế này đúng: khi auth server sập, lỗi là của phía server. Nếu trả 401, mọi client sẽ tưởng token của mình sai và ồ ạt đăng nhập lại, đè thêm tải lên auth server vốn đang yếu.

   > 📎 **Để tra mã nguồn (không cần thuộc):** handler là `AuthenticationEntryPointFailureHandler`, cờ `rethrowAuthenticationServiceException` (mặc định true); loại lỗi "dịch vụ xác thực hỏng" là `AuthenticationServiceException`.

   **Nếu muốn nhìn trong mã nguồn:** phần để đối chiếu, không cần nhớ; dòng cuối có comment "lỗi hạ tầng" là chỗ ném lên thành 500:

   ```java
   // org.springframework.security.web.authentication.AuthenticationEntryPointFailureHandler (6.5.11)
   public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
           AuthenticationException exception) throws IOException, ServletException {
       if (!this.rethrowAuthenticationServiceException) {          // mặc định true
           this.authenticationEntryPoint.commence(request, response, exception);
           return;
       }
       if (!AuthenticationServiceException.class.isAssignableFrom(exception.getClass())) {
           this.authenticationEntryPoint.commence(request, response, exception);   // lỗi token: 401
           return;
       }
       throw exception;                                             // lỗi hạ tầng: ném lên -> 500
   }
   ```

2. **CSRF token thiếu hoặc sai.** `CsrfFilter` tự gọi access denied handler và trả **403**, kể cả khi người dùng chưa đăng nhập. Đây là nguồn gốc của những lỗi "gọi `/login` mà bị 403" rất khó hiểu.

3. **Origin không được phép theo CORS.** `CorsFilter` tự trả **403** với body `Invalid CORS request`.

4. **Firewall.** URL bị firewall của `FilterChainProxy` coi là độc hại (chứa `;`, `//`, ký tự mã hoá lạ...) bị từ chối. Với cấu hình mặc định của Spring Security 6, client nhận **400**.

> 📎 **Để tra mã nguồn (không cần thuộc):** đường tắt 3 = `DefaultCorsProcessor.rejectRequest`; đường tắt 4 = `StrictHttpFirewall` ném `RequestRejectedException`.

#### Từ method security (controller/service)

Đường cuối cùng là lỗi từ `@PreAuthorize` ở tầng controller hay service. Đường này dài hơn và có một cái bẫy. Khi `@PreAuthorize` thất bại, nó ném một `AccessDeniedException` **ngay bên trong** controller hoặc service. Exception đi ngược lên như sau:

1. `DispatcherServlet` thử tìm một `@ExceptionHandler` phù hợp.
2. Nếu không handler nào xử lý, exception bị bọc trong `ServletException` và bay ra khỏi servlet.
3. Nó xuyên ngược qua các filter và tới `ExceptionTranslationFilter`. Đây là lý do ETF phải lục **cả chuỗi cause** chứ không chỉ kiểm lớp vỏ ngoài cùng.

Cái bẫy nằm ở bước 1. Vì exception phải **đi qua tầng MVC trước**, một `@ExceptionHandler(Exception.class)` toàn cục sẽ bắt nó trước ETF và biến 403 thành 500:

```java
@RestControllerAdvice
class GlobalHandler {
    @ExceptionHandler(Exception.class)                    // nuốt luôn AccessDeniedException
    ProblemDetail any(Exception e) { return ProblemDetail.forStatus(500); }
}
```

Cách sửa là thêm một handler riêng cho exception bảo mật, chỉ làm một việc là ném lại. Khi có nhiều handler cùng khớp, Spring chọn handler có kiểu exception gần nhất với exception thật, nên handler này thắng handler `Exception`:

```java
@ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
void rethrowSecurity(RuntimeException e) { throw e; }   // để ExceptionTranslationFilter xử lý
```

Module ví dụ chỉ khai báo handler cho một loại cụ thể, `@ExceptionHandler(NoSuchElementException.class)`, nên không rơi vào bẫy này. Bằng chứng là test `lenhKhongTonTai_404_khongBiNuotThanh500` và `idor_traderKhacXemLenh_bi403` cùng xanh.

#### Tuỳ chỉnh body JSON cho 401 và 403

**Mặc định, 401 và 403 của resource server có body rỗng, chỉ có header `WWW-Authenticate`; muốn trả JSON thống nhất (kiểu `ProblemDetail`), bạn viết hai thành phần đã gặp trong cây quyết định: một entry point cho 401 và một access denied handler cho 403.** Cả hai đều là interface có đúng một method, nhận request, response và exception, nên viết bằng lambda được:

```java
AuthenticationEntryPoint jsonEntryPoint = (request, response, ex) -> {
    response.setStatus(401);
    response.setHeader("WWW-Authenticate", "Bearer");                  // giữ header theo chuẩn RFC 6750
    response.setContentType("application/problem+json");
    response.getWriter().write("{\"status\":401,\"title\":\"Chưa xác thực\"}");
};
AccessDeniedHandler jsonDeniedHandler = (request, response, ex) -> {
    response.setStatus(403);
    response.setContentType("application/problem+json");
    response.getWriter().write("{\"status\":403,\"title\":\"Không đủ quyền\"}");
};

http
    .exceptionHandling(e -> e                                // đường chính: ExceptionTranslationFilter
        .authenticationEntryPoint(jsonEntryPoint)
        .accessDeniedHandler(jsonDeniedHandler))
    .oauth2ResourceServer(rs -> rs                           // đường tắt: token sai/hết hạn ở BearerTokenAuthenticationFilter
        .authenticationEntryPoint(jsonEntryPoint)
        .accessDeniedHandler(jsonDeniedHandler)
        .jwt(Customizer.withDefaults()));
```

Điểm đáng chú ý là **phải gắn ở hai chỗ**. Chỗ thứ nhất (`exceptionHandling`) phục vụ đường chính qua `ExceptionTranslationFilter`. Chỗ thứ hai (`oauth2ResourceServer`) phục vụ đường tắt số 1 ở trên: khi token sai hoặc hết hạn, filter Bearer tự gọi entry point **của resource server**, không đọc cấu hình chung. Chỉ gắn một chỗ thì token hết hạn vẫn trả body rỗng. Lưu ý thêm: hai handler này chỉ phục vụ các lỗi đi qua filter; lỗi 403 do `@PreAuthorize` ném ra mà bị `@ControllerAdvice` bắt trước (cái bẫy ở trên) thì không bao giờ tới đây.

### 4.3. Vì sao thiết kế như vậy — trade-off

**Vì sao tách `AuthenticationEntryPoint` và `AccessDeniedHandler` thành hai interface?** Vì cách "yêu cầu xác thực" phụ thuộc vào cơ chế đăng nhập: web app thì redirect sang `/login`, API dùng Basic thì trả `WWW-Authenticate: Basic realm=...`, resource server thì trả `WWW-Authenticate: Bearer`. Còn "từ chối" thì lúc nào cũng là 403, chỉ khác nội dung. Tách riêng cho phép một ứng dụng nhiều chain dùng entry point khác nhau cho từng chain.

**Vì sao xử lý ở filter thay vì `@ControllerAdvice`?** Vì phần lớn lỗi bảo mật xảy ra **trước khi request tới MVC** (`AuthorizationFilter` kiểm theo URL), nơi `@ControllerAdvice` không với tới được. Cái giá: lỗi từ method security phải đi vòng qua MVC, nên `@ControllerAdvice` có thể chặn nhầm như đã thấy. Spring chấp nhận điểm yếu này để giữ một chỗ dịch lỗi duy nhất.

**Vì sao JWKS sập thì trả 500?** Vì lỗi hạ tầng không được ngụy trang thành lỗi của client. 500 làm cảnh báo đến đúng người, tức đội vận hành. Còn 401 sẽ khiến mọi client xoá token và đổ dồn về trang đăng nhập, làm auth server càng quá tải.

### 4.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: 403 biến thành 500.**
- *Triệu chứng:* số lỗi 5xx trên dashboard tăng ngay sau khi deploy tính năng phân quyền mới; log có `AuthorizationDeniedException: Access Denied` bị `GlobalHandler` ghi ở mức ERROR.
- *Chẩn đoán:* stack trace cho thấy tầng MVC (`@ExceptionHandler`) đã bắt exception, và log TRACE không có dòng "Sending ... to access denied handler".
- *Sửa:* thêm handler ném lại cho exception bảo mật như trên, hoặc tự trả 403 bằng `ProblemDetail`.
- *Phòng:* có ít nhất một test tích hợp khẳng định 403 cho một case method security.

**Sự cố 2: vòng lặp refresh vô hạn ở frontend.**
- *Triệu chứng:* một tab trình duyệt gọi `/refresh` hàng trăm lần mỗi phút.
- *Chẩn đoán:* endpoint cần role mà user không có lại trả 401. Nguyên nhân thường là một entry point tự viết "trả 401 cho mọi lỗi", hoặc user thực chất đang là anonymous vì token không được gửi lên (sai tên header, proxy cắt mất header `Authorization`).
- *Sửa:* đảm bảo thiếu quyền thì trả 403. Ở frontend, chỉ refresh khi 401 có `error="invalid_token"`, và chỉ thử lại một lần.

**Sự cố 3: auth server bảo trì, API trả 500 hàng loạt.**
- *Triệu chứng:* log `AuthenticationServiceException: An error occurred while attempting to decode the Jwt: Couldn't retrieve remote JWK set`.
- *Nguyên nhân:* resource server vừa khởi động lại đúng lúc Keycloak sập, nên chưa có JWKS trong cache. Bình thường Spring cache JWKS sau lần tải đầu, nên phần lớn thời gian vẫn verify được dù auth server tạm thời không phản hồi. Vấn đề chỉ nổi lên lúc khởi động, hoặc khi gặp một `kid` (mã khoá) mới chưa có trong cache.
- *Phòng:* không restart đồng loạt các resource server khi auth server đang không khoẻ, và theo dõi riêng lỗi tải JWKS.

### 4.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: 401 và 403 khác nhau thế nào về ngữ nghĩa và về việc client nên làm gì?**
Đáp: 401 là chưa xác thực: không có, sai, hoặc hết hạn credential, và response phải có `WWW-Authenticate`. Client nên lấy credential mới (refresh hoặc đăng nhập lại) rồi thử lại. 403 là đã xác thực nhưng không đủ quyền. Thử lại với cùng danh tính là vô ích, client nên báo cho người dùng hoặc hướng dẫn xin cấp quyền.

**Hỏi: User chưa đăng nhập vào trang admin nhận 401 hay 403? Vì sao?**
Đáp: 401. `AuthorizationFilter` ném `AccessDeniedException` vì user anonymous không đủ quyền, nhưng `ExceptionTranslationFilter` kiểm lại người gọi, thấy là anonymous, nên chuyển sang `AuthenticationEntryPoint` thay vì `AccessDeniedHandler`. Lý do thật là "chưa đăng nhập", nên 401 mới đúng. Test `admin_khongToken_bi401_khongPhai403` chứng minh điều này.

**Hỏi: Có 401/403 nào không đi qua `ExceptionTranslationFilter`?**
Đáp: Có. Token Bearer sai thì `BearerTokenAuthenticationFilter` tự gọi entry point, ra 401. CSRF sai thì `CsrfFilter` tự gọi access denied handler, ra 403. Origin CORS không được phép thì `CorsFilter` trả 403 "Invalid CORS request". Các filter này đứng trước ETF, nên ETF không bao bọc được chúng.

**Hỏi: `AccessDeniedException` ném từ service đi đường nào để thành 403?**
Đáp: Nó bay ra khỏi controller, `DispatcherServlet` thử các `@ExceptionHandler`. Nếu không ai xử lý, nó bị bọc trong `ServletException`, ra khỏi servlet, xuyên ngược qua các filter tới `ExceptionTranslationFilter`. Filter này lục chuỗi cause, tìm thấy `AccessDeniedException` và gọi handler. Nếu có một `@ExceptionHandler(Exception.class)` thì exception bị nuốt ngay ở tầng MVC và thành 500.

**Hỏi: Muốn trả JSON lỗi thống nhất cho 401/403 thì cấu hình ở đâu?**
Đáp: Viết `AuthenticationEntryPoint` và `AccessDeniedHandler` tuỳ chỉnh. Với resource server, phải gắn chúng vào `oauth2ResourceServer(rs -> rs.authenticationEntryPoint(...).accessDeniedHandler(...))`, vì đường tắt của `BearerTokenAuthenticationFilter` dùng entry point của resource server chứ không dùng cấu hình chung. Cấu hình chung `http.exceptionHandling(...)` lo các trường hợp còn lại. Nhớ giữ header `WWW-Authenticate` cho 401.

**Hỏi: Không tải được JWKS thì client nhận gì?**
Đáp: 500. Provider JWT phân biệt lỗi do token (ra 401) với lỗi hạ tầng như không tải được JWKS; lỗi hạ tầng được đổi thành `AuthenticationServiceException`, và failure handler của Bearer mặc định ném loại lỗi này lên thay vì trả 401. Vì lỗi xảy ra ở filter đứng trước ETF, không ai dịch nó, kết quả là 500. Đây là chủ ý: lỗi hạ tầng không được giả dạng lỗi token.

### 4.6. Trả lời mẫu

**Bản 30 giây.** "401 là chưa xác thực, 403 là đã xác thực nhưng thiếu quyền. `ExceptionTranslationFilter` bọc `AuthorizationFilter` và phần phía sau trong try/catch: gặp `AuthenticationException` thì gọi entry point trả 401; gặp `AccessDeniedException` thì gọi access denied handler trả 403, trừ khi user là anonymous thì vẫn trả 401. Ngoài ra có đường tắt: token Bearer sai thì `BearerTokenAuthenticationFilter` trả 401 ngay, CSRF sai thì `CsrfFilter` trả 403 ngay."

**Bản 2 phút.** "Tôi phân biệt hai mã theo việc client nên làm gì: 401 thì lấy credential mới, 403 thì thử lại cũng vô ích.

Trong Spring Security, đường chính là `ExceptionTranslationFilter`. Nó đứng ngay trước `AuthorizationFilter`, bọc phần còn lại trong try/catch, và lục cả chuỗi cause để bắt được exception từ controller đã bị `DispatcherServlet` bọc lại. Nó có ba nhánh: lỗi xác thực thì ra entry point, thiếu quyền thì ra access denied handler, nhưng nếu người dùng là anonymous thì vẫn ra entry point, vì lý do thật là chưa đăng nhập.

Ngoài đường chính có các đường tắt. `BearerTokenAuthenticationFilter` tự trả 401 `invalid_token` khi token sai hoặc hết hạn, nhưng ném lên thành 500 khi không tải được JWKS, vì đó là lỗi hạ tầng. `CsrfFilter` và `CorsFilter` tự trả 403. Có hai bẫy tôi luôn kiểm: `@ExceptionHandler(Exception.class)` nuốt `AccessDeniedException` và biến 403 thành 500; và `/error` chưa được `permitAll` khiến 400 biến thành 401."

▶ Chạy thử: `mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=LoginAndJwtFlowTest` (401 thiếu token, sửa payload, hết hạn, sai issuer; 403 thiếu scope) và `-Dtest=AuthorizationRulesTest` (anonymous vào admin là 401, trader vào admin là 403).

📖 Bản full: [Phần 4](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-4-cấu-hình-kiểu-mới--spring-security-6) (mục "401 và 403 được sinh ra ở đâu?")

---

## 5. Phân quyền: URL, method security, ROLE_ và IDOR

**Interviewer muốn kiểm tra gì.** Câu mở thường là "`hasRole` khác `hasAuthority` thế nào?", "phân quyền theo URL hay theo method?", "làm sao để user A không xem được đơn của user B?". Ở mức hiểu cơ chế, bạn biết `@PreAuthorize` chạy bằng **AOP proxy**, nên có bẫy "tự gọi chính mình" (self-invocation) giống hệt `@Transactional`. Ở mức senior, bạn phân biệt được phân quyền theo **chức năng** (role, scope: bạn được làm loại việc gì) với phân quyền theo **dữ liệu** (ownership: bản ghi này có phải của bạn không), và biết rằng IDOR đứng đầu danh sách lỗ hổng API của OWASP (ở danh sách OWASP API Top 10, nó mang tên BOLA, Broken Object Level Authorization).

### 5.1. Bài toán cụ thể

Hệ thống có ba loại người dùng: `VIEWER` (xem lệnh của mình), `TRADER` (đặt và xem lệnh của mình), `ADMIN` (làm mọi thứ). Dưới đây là ba lỗi thật hay gặp, mỗi lỗi ứng với một phần của mục này:

1. **Lỗi tiền tố.** DB lưu quyền là `ADMIN` (không có tiền tố), còn cấu hình viết `hasRole("ADMIN")`. Admin đăng nhập vào `/api/admin/stats` và nhận **403**. Cả nhóm mất nửa ngày vì "user rõ ràng là admin mà".
2. **Lỗi thứ tự quy tắc.** Ai đó thêm `.requestMatchers("/api/**").authenticated()` **phía trên** dòng cấu hình cho `/api/admin/**`. Không test nào đỏ (vì chưa có test phân quyền), nhưng giờ trader vào được trang admin.
3. **Lỗi IDOR.** Trader alice gọi `GET /api/orders/41`, vốn là lệnh của bob; cô chỉ cần đổi con số trong URL. Kết quả: cô nhận đầy đủ thông tin lệnh của bob. Role không giúp gì ở đây, vì cả hai đều là `TRADER`. Đây là **IDOR** (Insecure Direct Object Reference): cho phép truy cập trực tiếp một đối tượng bằng ID mà không kiểm người gọi có sở hữu nó không.

### 5.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** ba lớp phân quyền (URL, method, dữ liệu), `GrantedAuthority` và tiền tố `ROLE_` (`hasRole` vs `hasAuthority`), quy tắc URL "khớp đầu tiên thắng", `@PreAuthorize`/`@EnableMethodSecurity` chạy bằng proxy nên dính self-invocation, `@PostAuthorize` và IDOR.

**Trước khi đi vào từng lỗi, hãy nắm khung: Spring cho bạn phân quyền ở ba lớp, mỗi lớp trả lời một câu hỏi khác nhau.** Ba lỗi ở 5.1 ứng đúng với ba lớp này, và câu trả lời mẫu ở cuối mục cũng đi theo đúng khung này:

1. **Lớp URL** (trong `authorizeHttpRequests`), trả lời "request tới đường dẫn này, với HTTP method này, có được đi tiếp không?". Chạy ở `AuthorizationFilter`, trước khi request tới controller.

   ```java
   .requestMatchers("/api/admin/**").hasRole("ADMIN")
   ```

2. **Lớp method** (annotation như `@PreAuthorize` trên service hoặc controller), trả lời "người này có được gọi method này với các tham số này không?". Chạy bằng AOP proxy, nên bảo vệ cả lời gọi không đến từ HTTP (Kafka listener, job).

   ```java
   @PreAuthorize("hasAuthority('SCOPE_orders.write')")
   public Order place(PlaceOrderRequest req) { ... }
   ```

3. **Lớp dữ liệu** (kiểm quyền sở hữu), trả lời "bản ghi cụ thể này có thuộc về người gọi không?". Không lớp nào ở trên trả lời được câu này, vì nó phụ thuộc vào dữ liệu trong DB.

   ```java
   @PostAuthorize("returnObject.owner == authentication.name")    // hoặc: WHERE owner = :currentUser trong query
   public Order findById(long id) { ... }
   ```

**Ở lớp URL, mỗi quy tắc kết thúc bằng một trong mười một điều kiện có sẵn.** Đây là danh sách đầy đủ trong DSL của Spring Security 6.5, nên biết hết tên để đọc cấu hình người khác viết:

| Điều kiện | Nghĩa |
|---|---|
| `permitAll()` | Ai cũng qua, kể cả anonymous |
| `denyAll()` | Không ai qua |
| `authenticated()` | Đã đăng nhập bằng bất kỳ cách nào (kể cả remember-me), không phải anonymous |
| `fullyAuthenticated()` | Đã đăng nhập đầy đủ, **không** tính remember-me |
| `rememberMe()` | Đăng nhập bằng cookie remember-me |
| `anonymous()` | **Chỉ** anonymous (ví dụ trang đăng ký: người đã đăng nhập không cần vào) |
| `hasRole("X")`, `hasAnyRole("X","Y")` | Có authority `ROLE_X` (tự thêm tiền tố, xem ngay dưới) |
| `hasAuthority("X")`, `hasAnyAuthority("X","Y")` | Có đúng chuỗi authority `X` |
| `access(authorizationManager)` | Điều kiện tự viết, ví dụ kiểm IP hay giờ giao dịch |

> 📎 **Để tra mã nguồn (không cần thuộc):** các điều kiện là method của `AuthorizeHttpRequestsConfigurer.AuthorizedUrl`; `access(...)` nhận một `AuthorizationManager<RequestAuthorizationContext>`.

#### Role chỉ là authority có tiền tố

Để hiểu lỗi số 1, trước hết cần biết Spring lưu quyền thế nào. Mọi quyền trong Spring Security đều là một **`GrantedAuthority`**, về bản chất chỉ là một chuỗi bất kỳ: `SCOPE_orders.write`, `order:delete`, `ROLE_ADMIN` đều hợp lệ. Spring **không có khái niệm "role" riêng**. Role chỉ là một **quy ước**: authority nào bắt đầu bằng `ROLE_` thì được coi là role.

Hệ quả trực tiếp: `hasRole("ADMIN")` chỉ là cách viết tắt của `hasAuthority("ROLE_ADMIN")`. Đó chính là nguyên nhân lỗi số 1: DB lưu `ADMIN`, nhưng quy tắc lại đòi `ROLE_ADMIN`. Ngoài ra, trong DSL cấu hình URL, Spring còn **kiểm đầu vào**: nếu bạn lỡ viết `hasRole("ROLE_ADMIN")`, ứng dụng sẽ **không khởi động được**, vì một lệnh assert ném `IllegalArgumentException` ngay lúc dựng chain.

**Nếu muốn nhìn trong mã nguồn:** phần để đối chiếu, không cần nhớ; dòng assert và dòng cuối (có comment tiếng Việt) chính là hai ý ở trên:

```java
// org.springframework.security.authorization.AuthorityAuthorizationManager#hasRole (6.5.11)
public static <T> AuthorityAuthorizationManager<T> hasRole(String role) {
    Assert.notNull(role, "role cannot be null");
    Assert.isTrue(!role.startsWith(ROLE_PREFIX), () -> role + " should not start with " + ROLE_PREFIX + " since "
            + ROLE_PREFIX + " is automatically prepended when using hasRole. Consider using hasAuthority instead.");
    return hasAuthority(ROLE_PREFIX + role);      // hasRole("ADMIN") thực chất là hasAuthority("ROLE_ADMIN")
}
```

**Nhưng trong `@PreAuthorize`, hành vi lại khác.** Biểu thức SpEL của `@PreAuthorize` đi qua một đường code khác: chuỗi đã có `ROLE_` thì được giữ nguyên, chưa có thì thêm vào, không báo lỗi. Nghĩa là `@PreAuthorize("hasRole('ROLE_ADMIN')")` vẫn chạy bình thường. Biết hai chỗ này hành xử khác nhau giúp bạn trả lời chính xác, thay vì khẳng định chung chung "viết `ROLE_` là lỗi".

> 📎 **Để tra mã nguồn (không cần thuộc):** DSL URL dùng `AuthorityAuthorizationManager#hasRole`; SpEL dùng `SecurityExpressionRoot#getRoleWithDefaultPrefix`.

Phần đối chiếu cho SpEL:

```java
// org.springframework.security.access.expression.SecurityExpressionRoot (6.5.11, rút gọn)
private static String getRoleWithDefaultPrefix(String defaultRolePrefix, String role) {
    ...
    if (role.startsWith(defaultRolePrefix)) {
        return role;                 // đã có ROLE_ thì giữ nguyên, không báo lỗi
    }
    return defaultRolePrefix + role;
}
```

Bảng dưới là kết quả thật từ `RoleVsAuthorityTest`. Tất cả đều gọi `/api/admin/stats` với quy tắc `hasRole("ADMIN")`, chỉ khác cách tạo user trong test:

| Cách tạo user trong test | Authority thực tế | Kết quả |
|---|---|---|
| `@WithMockUser(roles = "ADMIN")` | `ROLE_ADMIN` (tự thêm tiền tố) | 200 |
| `@WithMockUser(authorities = "ADMIN")` | `ADMIN` | **403** (lỗi kinh điển) |
| `@WithMockUser(authorities = "ROLE_ADMIN")` | `ROLE_ADMIN` | 200 |
| không có user | anonymous | 401 |

**Với JWT, quyền đến từ đâu?** Từ **converter**, thành phần đọc claim trong token và đổi thành authority. Converter mặc định `JwtGrantedAuthoritiesConverter` chỉ đọc claim `scope` (hoặc `scp`) và thêm tiền tố `SCOPE_` cho mỗi giá trị. Module ví dụ cấu hình thêm một converter thứ hai, đọc claim `roles` và thêm tiền tố `ROLE_`. Nhờ vậy token `{"roles":["TRADER"],"scope":"orders.read orders.write"}` trở thành ba authority `[SCOPE_orders.read, SCOPE_orders.write, ROLE_TRADER]`. Log thật ở mục 1.2 cho viewer cũng khớp: `[SCOPE_orders.read, ROLE_VIEWER]`. Lưu ý Keycloak đặt role ở một claim lồng nhau là `realm_access.roles`, nên với Keycloak bạn phải viết converter đọc đúng claim đó.

#### Quy tắc URL: khớp đầu tiên thắng

Lỗi số 2 đến từ cách Spring duyệt các quy tắc URL. Hãy nhìn cấu hình của module ví dụ:

```java
.authorizeHttpRequests(auth -> auth
    .requestMatchers("/auth/login", "/error").permitAll()
    .requestMatchers(HttpMethod.GET, "/api/market/**").permitAll()
    .requestMatchers("/api/admin/**").hasRole("ADMIN")
    .requestMatchers(HttpMethod.POST, "/api/orders/**").hasAuthority("SCOPE_orders.write")
    .anyRequest().authenticated())
```

`AuthorizationFilter` duyệt danh sách **từ trên xuống** và dừng ở quy tắc **đầu tiên** khớp với request; mọi quy tắc phía dưới bị bỏ qua. Để thấy hậu quả, hãy so sánh trader gọi `GET /api/admin/stats` trong hai cấu hình:

| Bước | Cấu hình đúng | Cấu hình có `/api/**` authenticated chèn trước admin |
|---|---|---|
| 1 | `/auth/login` không khớp | `/auth/login` không khớp |
| 2 | `GET /api/market/**` không khớp | `GET /api/market/**` không khớp |
| 3 | `/api/admin/**` **khớp** → cần `ROLE_ADMIN` → trader không có | `/api/**` **khớp** → cần authenticated → trader có |
| Kết quả | 403 | **200, lỗ hổng** |

Ở cấu hình sai, quy tắc rộng `/api/**` khớp trước, và vì nó chỉ đòi "đã đăng nhập", trader qua được. Quy tắc `/api/admin/**` nằm bên dưới không bao giờ được xét tới. Từ đó rút ra nguyên tắc: **quy tắc cụ thể đặt trước, quy tắc chung đặt sau, `anyRequest()` đặt cuối cùng**. Và dòng cuối nên là `anyRequest().authenticated()` (hoặc `denyAll()`), để một endpoint mới mà ai đó quên cấu hình sẽ bị **đóng** chứ không bị mở.

> 📎 **Để tra mã nguồn (không cần thuộc):** thành phần duyệt quy tắc URL là `RequestMatcherDelegatingAuthorizationManager` (tên này xuất hiện trong log TRACE "Checking authorization ...").

#### Method security: proxy → interceptor → target

**Có sáu annotation method security, chia làm ba nhóm theo cách bật.** Tất cả đều cần `@EnableMethodSecurity` trên một class cấu hình; nhóm đầu bật sẵn, hai nhóm sau phải bật thêm cờ:

```java
@Configuration
@EnableMethodSecurity(securedEnabled = true, jsr250Enabled = true)   // mặc định chỉ bật nhóm 1
class MethodSecurityConfig { }
```

1. **`@PreAuthorize`** (nhóm 1, bật sẵn): kiểm biểu thức SpEL **trước** khi method chạy. Dùng nhiều nhất.

   ```java
   @PreAuthorize("hasRole('ADMIN') or #userId == authentication.name")   // đọc được tham số #userId
   public void resetPassword(String userId) { ... }
   ```

2. **`@PostAuthorize`** (nhóm 1): kiểm **sau** khi method trả về, đọc được giá trị trả về qua `returnObject`. Dùng cho IDOR khi đọc một bản ghi (phần IDOR bên dưới).

   ```java
   @PostAuthorize("returnObject.owner == authentication.name")
   public Order findById(long id) { ... }
   ```

3. **`@PreFilter`** (nhóm 1): lọc bớt phần tử của một **tham số kiểu collection** trước khi method chạy; `filterObject` là từng phần tử.

   ```java
   @PreFilter("filterObject.owner == authentication.name")    // chỉ giữ lệnh của chính người gọi
   public void cancelOrders(List<Order> orders) { ... }
   ```

4. **`@PostFilter`** (nhóm 1): lọc bớt phần tử của **collection trả về**. Tiện nhưng lọc trong bộ nhớ, nên tốn kém với danh sách lớn (xem 5.3).

   ```java
   @PostFilter("filterObject.owner == authentication.name")
   public List<Order> listAll() { ... }
   ```

5. **`@Secured`** (nhóm 2, cần `securedEnabled = true`): annotation đời cũ của Spring, chỉ liệt kê được danh sách authority, không có SpEL.

   ```java
   @Secured("ROLE_ADMIN")
   public void cancelAll() { ... }
   ```

6. **`@RolesAllowed`** (nhóm 3, cần `jsr250Enabled = true`): annotation chuẩn Jakarta (JSR-250), tương tự `@Secured`; dùng khi muốn code không phụ thuộc annotation của Spring.

   ```java
   @RolesAllowed("ADMIN")                                     // tự thêm tiền tố ROLE_
   public void cancelAll() { ... }
   ```

Dự án mới nên dùng nhóm 1 cho nhất quán, vì chỉ nhóm này đọc được tham số, giá trị trả về và gọi được bean. Bên ASP.NET Core, `@PreAuthorize` gần nhất với `[Authorize(Policy = "...")]`, còn kiểm theo dữ liệu (lớp 3) tương ứng resource-based authorization qua `IAuthorizationService.AuthorizeAsync(user, order, "...")`. Phần còn lại của mục này phân tích cơ chế chạy chung cho cả sáu annotation.

Lớp phân quyền thứ hai nằm ở method, bằng các annotation như `@PreAuthorize`. Để hiểu cả sức mạnh lẫn điểm yếu của nó, bạn cần biết nó chạy thế nào. Khi bạn bật `@EnableMethodSecurity`, Spring đăng ký các **advisor AOP** (thành phần chèn logic vào trước hoặc sau method). Kết quả là bean `OrderService` mà bạn inject thực chất không phải object `OrderService` gốc, mà là một **proxy CGLIB**: một lớp con được sinh ra lúc chạy, đứng chắn trước object thật. Test in ra đúng tên lớp: `com.tutorial.security.order.OrderService$$SpringCGLIB$$0 (isAopProxy=true)`.

Khi code bên ngoài gọi `orderService.cancelAll()`, lời gọi tới proxy trước. Proxy chuyển cho một **interceptor kiểm quyền**, và interceptor này làm bốn việc theo thứ tự:

1. Lấy `Authentication` từ `SecurityContextHolder`. Nếu **không có ai** trong context, nó ném `AuthenticationCredentialsNotFoundException` ngay, chưa cần đánh giá biểu thức. Đây chính là lỗi của job ở mục 3.4.
2. Đánh giá biểu thức SpEL, ví dụ `hasRole('ADMIN')`.
3. Phát một sự kiện để phục vụ audit.
4. Bị từ chối thì ném `AccessDeniedException` (thành 403); được phép thì gọi tiếp tới method của object thật.

> 📎 **Để tra mã nguồn (không cần thuộc):** interceptor là `AuthorizationManagerBeforeMethodInterceptor` (method `attemptAuthorization`), biểu thức được đánh giá bởi `PreAuthorizeAuthorizationManager`; exception thật là `AuthorizationDeniedException`.

**Nếu muốn nhìn chuỗi này dưới dạng sơ đồ và mã nguồn:** phần để đối chiếu, không cần nhớ:

```
caller ─► OrderService$$SpringCGLIB$$0.cancelAll()
             └─► AuthorizationManagerBeforeMethodInterceptor.invoke(mi)
                    ├─ lấy Authentication từ SecurityContextHolder (null -> AuthenticationCredentialsNotFoundException)
                    ├─ PreAuthorizeAuthorizationManager đánh giá SpEL "hasRole('ADMIN')"
                    ├─ không đạt -> AuthorizationDeniedException (thành 403)
                    └─ đạt -> mi.proceed() ─► OrderService.cancelAll() (object thật)
```

```java
// org.springframework.security.authorization.method.AuthorizationManagerBeforeMethodInterceptor (6.5.11, rút gọn)
private Object attemptAuthorization(MethodInvocation mi) throws Throwable {
    AuthorizationResult result;
    try {
        result = this.authorizationManager.authorize(this::getAuthentication, mi);
    }
    catch (AuthorizationDeniedException denied) {
        return handle(mi, denied);
    }
    this.eventPublisher.publishAuthorizationEvent(this::getAuthentication, mi, result);
    if (result != null && !result.isGranted()) {
        return handle(mi, result);          // mặc định: ném AuthorizationDeniedException
    }
    return proceed(mi);                     // được phép: gọi tới object thật
}
private Authentication getAuthentication() {
    Authentication authentication = this.securityContextHolderStrategy.get().getContext().getAuthentication();
    if (authentication == null) {
        throw new AuthenticationCredentialsNotFoundException(
                "An Authentication object was not found in the SecurityContext");
    }
    return authentication;
}
```

**Bẫy self-invocation: gọi nội bộ thì không ai kiểm.** Mọi thứ ở trên chỉ chạy khi lời gọi **đi qua proxy**. Giả sử `OrderService` có method `emergencyCancelAll()` không gắn annotation nào, và bên trong nó gọi `cancelAll()`. Lời gọi đó thực chất là `this.cancelAll()`, mà `this` ở bên trong class là **object thật**, không phải proxy. Vì vậy interceptor không chạy, và `@PreAuthorize` trên `cancelAll` bị bỏ qua hoàn toàn. Test `selfInvocation_boQuaPreAuthorize_traderHuyDuocTatCa` chứng minh điều này, in ra (kết quả thật): `TRADER (không phải ADMIN) vừa hủy 1 lệnh qua self-invocation -> @PreAuthorize("hasRole('ADMIN')") bị bỏ qua!`. Đây cũng chính là cơ chế khiến `@Transactional` không mở transaction khi gọi nội bộ (xem [file Spring Core](04-spring-core.md)).

#### IDOR: kiểm quyền theo dữ liệu

Lỗi số 3 không giải được bằng role, vì alice và bob có cùng role. Thứ cần kiểm là **bản ghi này có thuộc về người gọi không**. Với thao tác đọc một bản ghi, cách gọn là dùng `@PostAuthorize`:

```java
@PostAuthorize("returnObject.owner == authentication.name or hasRole('ADMIN')")
public Order findById(long id) { ... }
```

Khác với `@PreAuthorize`, `@PostAuthorize` chạy **sau** khi method đã trả về, và đánh giá biểu thức trên giá trị trả về (`returnObject`). Hãy theo test `idor_traderKhacXemLenh_bi403` để thấy nó hoạt động:

1. Alice đặt lệnh. Owner của lệnh được ghi là "alice", lấy từ `authentication.name`, tức claim `sub` trong token.
2. Alice xem lệnh: biểu thức `"alice" == "alice"` đúng, trả 200.
3. Bob (cùng role TRADER) xem lệnh: method vẫn chạy và trả về lệnh, nhưng biểu thức `"alice" == "bob"` sai, và bob cũng không phải ADMIN. Interceptor ném `AccessDeniedException`, client nhận 403.
4. Admin xem lệnh: vế `hasRole('ADMIN')` đúng, trả 200.

Khi điều kiện phức tạp hơn, ví dụ "trader được sửa lệnh của mình khi lệnh còn ở trạng thái NEW, hoặc lệnh của tài khoản mình được uỷ quyền", đừng nhồi tất cả vào chuỗi SpEL. Hãy đưa logic vào một bean riêng để test được, rồi gọi bean đó từ biểu thức: `@PreAuthorize("@orderSecurity.canEdit(#id, authentication)")`.

### 5.3. Vì sao thiết kế như vậy — trade-off

**Vì sao role chỉ là authority có tiền tố?** Để một cơ chế duy nhất (`GrantedAuthority`) chứa được cả role thô (`ROLE_ADMIN`), quyền chi tiết (`order:cancel`) và scope OAuth2 (`SCOPE_orders.write`). Cái giá là một quy ước ngầm dễ quên, gây ra những lỗi 403 khó hiểu. Lời khuyên thực tế: dùng role cho câu hỏi thô "bạn là ai", dùng authority hoặc scope cho câu hỏi "bạn được làm gì". Trong code, ưu tiên kiểm authority cụ thể (`hasAuthority('SCOPE_orders.write')`), để khi tổ chức lại role bạn không phải sửa code.

**Phân quyền theo URL hay theo method?** Mỗi cách mạnh ở một chỗ:
- **Theo URL** thì rẻ, tập trung một chỗ, và chặn được sớm trước khi tốn tài nguyên. Nhưng nó chỉ biết đường dẫn và HTTP method, và chỉ bảo vệ được những gì đi qua HTTP.
- **Theo method** thì biết được tham số và giá trị trả về, và bảo vệ logic bất kể được gọi từ REST, Kafka listener hay job. Cái giá là nó dựa vào proxy (self-invocation, method `private` hay `final` không được bảo vệ), và lỗi chính tả trong SpEL chỉ lộ ra lúc chạy.

Senior dùng **cả hai**, theo nguyên tắc phòng thủ nhiều lớp (defense in depth): URL là lớp ngoài, method là lớp nghiệp vụ. Module ví dụ đặt `@PreAuthorize("hasAuthority('SCOPE_orders.write')")` trên `place` dù tầng URL đã chặn sẵn.

**`@PostAuthorize` hay lọc ngay trong query?** `@PostAuthorize` đơn giản, nhưng nó **đọc dữ liệu xong rồi mới từ chối**, và không hợp cho danh sách lớn (lọc danh sách trong bộ nhớ bằng `@PostFilter` rất tốn kém). Với danh sách, hãy đưa điều kiện sở hữu vào chính câu truy vấn (`WHERE owner = :currentUser`).

Còn một chi tiết về thứ tự giữa các lớp proxy. Interceptor của `@PostAuthorize` có order 500, còn advisor của `@Transactional` mặc định có order thấp nhất (đứng trong cùng). Số order nhỏ hơn thì bọc ở ngoài, nên kiểm tra quyền bọc **bên ngoài** transaction. Nghĩa là: method chạy, transaction commit xong, rồi `@PostAuthorize` mới kiểm và từ chối. Vì vậy **đừng đặt `@PostAuthorize` lên method có ghi dữ liệu**: việc ghi đã được commit trước khi người dùng bị từ chối.

> 📎 **Để tra mã nguồn (không cần thuộc):** order 500 là hằng `AuthorizationInterceptorsOrder.POST_AUTHORIZE`; order của `@Transactional` là `Ordered.LOWEST_PRECEDENCE`.

**Trả 403 hay 404 cho IDOR?** Trả 403 vô tình cho kẻ tấn công biết rằng ID đó có tồn tại. Nhiều hệ thống chọn **404** cho tài nguyên không thuộc về người gọi, để không lộ thông tin. Cả hai đều chấp nhận được, miễn là nhất quán; module ví dụ dùng 403 cho dễ quan sát.

### 5.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: admin bị 403 sau khi chuyển sang Keycloak.**
- *Triệu chứng:* mọi endpoint `hasRole('ADMIN')` trả 403. Gọi endpoint in authority ra (module ví dụ có `/api/me`) thì chỉ thấy `SCOPE_openid`, `SCOPE_profile`.
- *Nguyên nhân:* Keycloak đặt role ở claim `realm_access.roles`, trong khi converter mặc định chỉ đọc `scope`.
- *Sửa:* viết `JwtAuthenticationConverter` tuỳ chỉnh, đọc `realm_access.roles` và thêm tiền tố `ROLE_`.
- *Phòng:* luôn có một cách xem authority thực tế của user, ví dụ một endpoint chỉ bật ở môi trường dev, hoặc dòng log TRACE "Set SecurityContextHolder to ...".

**Sự cố 2: lỗ hổng IDOR do pentest phát hiện.**
- *Triệu chứng:* báo cáo pentest ghi "thay `orderId` trong URL là xem được lệnh người khác".
- *Chẩn đoán:* liệt kê mọi endpoint nhận ID trong path hoặc query, kiểm từng cái xem có ràng buộc sở hữu không.
- *Sửa:* kiểm ownership trong service: `@PostAuthorize` cho đọc một bản ghi, điều kiện trong query cho danh sách, kiểm tường minh trước khi sửa hoặc xoá. Có thể dùng ID khó đoán (UUID) như một lớp phụ, nhưng **không** được coi đó là thay thế cho việc kiểm quyền.

**Sự cố 3: `@PreAuthorize("#userId == authentication.name")` luôn từ chối hoặc báo lỗi.**
- *Triệu chứng:* với một cấu hình build tuỳ chỉnh, biểu thức tham chiếu tham số `#userId` không hoạt động.
- *Nguyên nhân:* để SpEL biết `#userId` là tham số nào, Spring cần đọc tên tham số của method. Từ Spring Framework 6.1, tên tham số chỉ đọc được khi code được biên dịch với cờ `-parameters`. `spring-boot-starter-parent` tự bật cờ này, nhưng build tuỳ chỉnh có thể thiếu.
- *Sửa:* bật `-parameters`, hoặc đặt tên tường minh bằng `@P("userId")` trên tham số.

### 5.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: `hasRole('ADMIN')` khác `hasAuthority('ADMIN')` thế nào?**
Đáp: `hasRole('ADMIN')` tự thêm tiền tố và kiểm authority `ROLE_ADMIN`, còn `hasAuthority('ADMIN')` kiểm đúng chuỗi `ADMIN`. Nếu DB lưu authority không có tiền tố mà cấu hình dùng `hasRole`, kết quả là 403. Thêm một chi tiết: trong DSL URL, truyền `"ROLE_ADMIN"` vào `hasRole` làm ứng dụng không khởi động được, do Spring assert đầu vào lúc dựng chain; còn trong SpEL của `@PreAuthorize` thì được chấp nhận, vì tiền tố đã có sẽ không bị thêm lần nữa.

**Hỏi: Scope OAuth2 được map thành gì? Muốn map claim `roles` thì sao?**
Đáp: `JwtGrantedAuthoritiesConverter` mặc định đọc claim `scope` hoặc `scp`, mỗi giá trị thành một authority `SCOPE_xxx`, nên khi kiểm bạn viết `hasAuthority('SCOPE_orders.write')`. Muốn có thêm role, bạn cấu hình một converter thứ hai (`setAuthoritiesClaimName("roles")`, `setAuthorityPrefix("ROLE_")`) và gộp kết quả của cả hai trong `JwtAuthenticationConverter`, như `SecurityConfig.jwtAuthenticationConverter()` của module ví dụ. Nếu chỉ cần đọc một claim, Boot 3.x có sẵn property `spring.security.oauth2.resourceserver.jwt.authorities-claim-name` và `authority-prefix`.

**Hỏi: Thứ tự `requestMatchers` có quan trọng không?**
Đáp: Có. Quy tắc khớp đầu tiên thắng, các quy tắc sau bị bỏ qua. Đặt quy tắc rộng (`/api/**`) trước quy tắc hẹp (`/api/admin/**`) sẽ âm thầm mở trang admin. Nguyên tắc là cụ thể trước, chung sau, và kết thúc bằng `anyRequest().authenticated()` hoặc `denyAll()`.

**Hỏi: `@PreAuthorize` hoạt động thế nào và có hạn chế gì?**
Đáp: `@EnableMethodSecurity` đăng ký một interceptor kiểm quyền qua AOP. Bean được bọc trong một proxy (CGLIB khi là class), nên lời gọi từ bên ngoài đi qua interceptor, interceptor đánh giá biểu thức SpEL rồi mới gọi object thật. Hạn chế đều xuất phát từ việc dựa vào proxy: lời gọi nội bộ `this.method()` không đi qua proxy nên không được kiểm; method `private` không được bảo vệ; method `final` không bị CGLIB ghi đè được; và object tạo bằng `new` (không phải bean) thì không có proxy nào cả.

**Hỏi: Sửa lỗ hổng self-invocation thế nào?**
Đáp: Cách thẳng nhất là đặt annotation lên chính method public được gọi từ ngoài, ở ví dụ này `emergencyCancelAll` cũng cần `hasRole('ADMIN')`. Cách thứ hai là tách method cần bảo vệ sang một bean khác, để lời gọi bắt buộc phải đi qua proxy. Tự inject chính mình (self-injection với `@Lazy`) cũng chạy được nhưng khó đọc, chỉ nên là phương án cuối.

**Hỏi: IDOR là gì, chống thế nào?**
Đáp: IDOR là khi người dùng đổi ID trong request để truy cập đối tượng không thuộc về mình. Role không giải được, vì hai người cùng role. Phải kiểm quyền sở hữu ở tầng service cho **mọi** endpoint nhận ID: `@PostAuthorize` với `returnObject.owner == authentication.name` cho việc đọc một bản ghi, điều kiện `owner` trong câu truy vấn cho danh sách, và kiểm tra tường minh trước khi sửa hay xoá. Cân nhắc trả 404 thay vì 403 để không lộ việc ID đó có tồn tại.

**Hỏi: `@PostAuthorize` có nhược điểm gì?**
Đáp: Method đã chạy xong mới bị kiểm, nên truy vấn đã tốn, và nếu method có tác dụng phụ thì tác dụng phụ đã xảy ra. Thêm nữa, interceptor của nó (order 500) bọc bên ngoài advisor `@Transactional` (order thấp nhất), nên transaction đã commit trước khi người dùng bị từ chối. Vì vậy chỉ dùng nó cho method đọc. Với danh sách, lọc ngay trong query thay vì dùng `@PostFilter`.

**Hỏi: Gateway đã kiểm quyền rồi, service phía sau có cần kiểm nữa không?**
Đáp: Có. Gateway chỉ kiểm được quyền thô như token hợp lệ, có scope phù hợp; quyền theo dữ liệu (bản ghi này của ai) chỉ service mới biết. Hơn nữa, nếu service tin mù quáng vào gateway, thì bất kỳ ai vào được mạng nội bộ cũng gọi thẳng được service. Mỗi service vẫn nên là một resource server tự verify token, theo tinh thần zero trust.

### 5.6. Trả lời mẫu

**Bản 30 giây.** "Role chỉ là authority có tiền tố `ROLE_`, nên `hasRole('ADMIN')` bằng `hasAuthority('ROLE_ADMIN')`, còn scope OAuth2 thành `SCOPE_xxx`. Quy tắc URL theo kiểu khớp đầu tiên thắng, nên tôi đặt cụ thể trước và `anyRequest().authenticated()` ở cuối. Tôi thêm `@PreAuthorize` ở service để bảo vệ logic dù được gọi từ đâu, và nhớ rằng nó chạy bằng proxy nên gọi nội bộ thì không được kiểm. Cuối cùng, mọi endpoint nhận ID đều phải kiểm quyền sở hữu để chống IDOR."

**Bản 2 phút.** "Tôi tách phân quyền thành ba lớp.

Lớp URL nằm trong `authorizeHttpRequests`. Spring duyệt các quy tắc từ trên xuống và dừng ở quy tắc đầu tiên khớp, nên một quy tắc rộng đặt trước sẽ âm thầm vô hiệu hoá quy tắc hẹp phía sau. Tôi luôn kết thúc bằng `anyRequest().authenticated()` để mặc định là cấm.

Lớp method dùng `@EnableMethodSecurity`. Bean được bọc proxy, và interceptor của method security đánh giá SpEL trước khi gọi object thật. Vì là proxy nên `this.cancelAll()` bỏ qua kiểm tra; module ví dụ của tôi có một test cho thấy trader huỷ được mọi lệnh qua self-invocation.

Lớp dữ liệu để chống IDOR. Hai trader có cùng role, nên chỉ kiểm quyền sở hữu mới chặn được alice xem lệnh của bob. Tôi dùng `@PostAuthorize` cho việc đọc một bản ghi và điều kiện trong query cho danh sách.

Về authority, bẫy kinh điển là lưu `ADMIN` rồi dùng `hasRole('ADMIN')` nên bị 403. Với JWT, tôi phải biết converter đang map claim nào thành quyền; khi debug, tôi in authority thực tế ra để so."

▶ Chạy thử: `mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=RoleVsAuthorityTest` (bẫy `ROLE_`), `-Dtest=AuthorizationRulesTest` (thứ tự quy tắc, IDOR), `-Dtest=MethodSecurityTest` (self-invocation). Code: [`OrderService.java`](../08-spring-security/examples/src/main/java/com/tutorial/security/order/OrderService.java).

📖 Bản full: [Phần 5](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-5-authorization--url--method-security)

---

## 6. JWT: cấu trúc, chữ ký, các kiểu tấn công

**Interviewer muốn kiểm tra gì.** Câu cơ bản: "JWT gồm những phần nào?", "payload có được mã hoá không?", "HS256 khác RS256 thế nào?". Câu sâu hơn: "verify JWT phải kiểm những gì?", "`alg: none` và algorithm confusion là gì, Spring chặn ra sao?", "vì sao không kiểm `aud` là lỗ hổng?". Người từng vận hành hệ thống thật còn biết thêm chuyện xoay khoá bằng `kid`, lệch đồng hồ giữa các server, và secret HS256 quá ngắn.

### 6.1. Bài toán cụ thể

Hệ thống có 6 microservice (orders, accounts, market-data, notification...). Giả sử token chỉ là một chuỗi ngẫu nhiên như session ID. Khi đó, mỗi request tới mỗi service đều phải hỏi lại auth server "token này của ai, có quyền gì?". Mọi request đều tốn thêm một lần gọi mạng, và auth server trở thành điểm nghẽn của cả hệ thống.

**JWT** (JSON Web Token) giải bài toán này bằng cách đưa thông tin người dùng **vào ngay trong token**, kèm một **chữ ký số**. Service nào có khoá để kiểm chữ ký thì tự xác nhận được token là thật và chưa bị sửa, không cần hỏi ai.

Đổi lại, JWT mở ra một loạt cách tấn công mới nếu verify không cẩn thận. Vì token chứa dữ liệu, kẻ tấn công có thể **tự viết một token**, rồi tìm mọi cách khiến server tin nó. Mục này đi từ cấu trúc token tới từng kiểu tấn công đó.

### 6.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** `header.payload.signature` (chỉ ký, không mã hoá), ba loại claim (registered, public, private), `JwtEncoder` để phát token, các claim `iss`/`exp`/`aud` (`aud` không được kiểm mặc định), HS256 (đối xứng) vs RS256/ES256 + JWKS + `kid`, hai tấn công `alg: none` và algorithm confusion.

#### JWT gồm ba phần, payload chứa ba loại claim

**Một JWT là ba chuỗi base64url nối bằng dấu chấm: `header.payload.signature`; mỗi phần trả lời một câu hỏi riêng.** Đây là câu mở gần như chắc chắn gặp, nên hãy nói được cả ba phần kèm ví dụ:

1. **Header** trả lời "token này được ký bằng thuật toán nào, bằng khoá nào?". Các trường hay gặp: `alg` (thuật toán ký, ví dụ `HS256`, `RS256`), `typ` (thường là `JWT`), và `kid` (mã của khoá đã ký, dùng khi có nhiều khoá, phần JWKS bên dưới).

   ```json
   {"alg":"RS256","typ":"JWT","kid":"k1"}
   ```

2. **Payload** trả lời "token này nói gì về ai?". Nó chứa các **claim**, tức các cặp tên–giá trị.

   ```json
   {"iss":"http://localhost:8081","sub":"trader","exp":1765363500,"roles":["TRADER"],"scope":"orders.read"}
   ```

3. **Signature** trả lời "header và payload có bị sửa không, có đúng do bên giữ khoá viết ra không?". Nó là kết quả ký trên chuỗi `base64url(header) + "." + base64url(payload)`, rồi lại mã hoá base64url.

   ```
   HMACSHA256(base64url(header) + "." + base64url(payload), secret)   // với HS256
   ```

**Claim trong payload chia làm ba loại**, và phân biệt được ba loại này cho thấy bạn đã đọc chuẩn (RFC 7519):

- **Registered claims**: bảy claim được chuẩn đặt tên sẵn, đều viết tắt ba chữ cái: `iss`, `sub`, `aud`, `exp`, `nbf`, `iat`, `jti`. Ý nghĩa và việc Spring kiểm cái nào nằm ở bảng "Các claim và việc verify" bên dưới.
- **Public claims**: tên đã được đăng ký công khai để nhiều hệ thống dùng chung nghĩa, ví dụ `email`, `name`, `preferred_username` của OIDC.
- **Private claims**: tên do hai bên tự thoả thuận, ví dụ `roles` và `scope` trong module ví dụ, hay `realm_access` của Keycloak. Spring không hiểu sẵn các claim này, nên bạn phải tự cấu hình converter để đổi chúng thành quyền (mục 5.2).

**Trong Spring, phát hành một JWT chỉ cần một bean `JwtEncoder`.** Module ví dụ phát token ngay sau khi đăng nhập thành công (cách 6 ở mục 2.2). Đoạn dưới rút gọn từ `TokenService`:

```java
JwtClaimsSet claims = JwtClaimsSet.builder()
        .issuer("http://localhost:8081")                // iss
        .subject(auth.getName())                        // sub = username
        .issuedAt(now)                                  // iat
        .expiresAt(now.plus(Duration.ofMinutes(15)))    // exp: access token ngắn hạn
        .id(UUID.randomUUID().toString())               // jti: để blacklist nếu cần
        .claim("roles", List.of("TRADER"))              // private claim
        .claim("scope", "orders.read orders.write")
        .build();
JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();   // PHẢI ghi rõ: mặc định của encoder là RS256
String token = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
```

Đi qua đoạn code: builder dựng payload, mỗi method ứng với một registered claim, còn `claim(...)` thêm private claim. `JwsHeader` dựng header; dòng này bắt buộc với HS256 vì encoder mặc định giả định RS256 và sẽ không tìm thấy khoá RSA. Bean `JwtEncoder` ở module ví dụ được tạo từ cùng secret với `JwtDecoder`, nên token phát ra được chính ứng dụng kiểm lại ở mọi request. Phần dưới dựng lại đúng token như vậy bằng tay để thấy từng byte.

> 📎 **Để tra mã nguồn (không cần thuộc):** encoder mặc định là `NimbusJwtEncoder` (tạo từ `ImmutableSecret` cho HS256, hoặc từ một `JWKSource` chứa khoá RSA cho RS256); cấu hình ở `JwtConfig`, phát token ở `TokenService.issue`.

#### Dựng một token HS256 bằng tay (giá trị thật)

Cách tốt nhất để hiểu JWT là tự dựng một cái. Ta dùng secret demo của module ví dụ, header `{"alg":"HS256"}`, và payload:

```json
{"iss":"http://localhost:8081","sub":"trader","exp":1765363500,"iat":1765362600,"jti":"7f3c0e2a",
 "roles":["TRADER"],"scope":"orders.read orders.write"}
```

Tính bằng Node.js (`crypto.createHmac('sha256', secret)`), từng bước cho kết quả thật như sau. **base64url** là cách mã hoá dữ liệu thành chữ và số an toàn để đặt trong URL; nó chỉ là đổi cách viết, không phải mã hoá bí mật.

| Bước | Phép tính | Kết quả |
|---|---|---|
| 1 | base64url(header) | `eyJhbGciOiJIUzI1NiJ9` |
| 2 | base64url(payload) | `eyJpc3MiOiJodHRwOi8vbG9jYWxob3N0OjgwODEiLCJzdWIiOiJ0cmFkZXIi...` |
| 3 | signing input (chuỗi đem đi ký) | `<bước 1>.<bước 2>` |
| 4 | HMAC-SHA256(signing input, secret), rồi base64url | `WDniMjPyGoqmYbkcmWikX_UFUGk6cmGxjYhrV2gqe1o` |
| 5 | token | `<bước 1>.<bước 2>.<bước 4>` |

Vài con số trong payload: `exp` = 1765363500 là số giây tính từ mốc epoch (1/1/1970), tức 2025-12-10T10:45:00Z. `iat` sớm hơn 900 giây, nghĩa là access token sống 15 phút, đúng với cấu hình `ttl: 15m` của module ví dụ.

**Kẻ tấn công sửa payload thì sao?** Giả sử hắn đổi `"roles":["TRADER"]` thành `["ADMIN"]`. Payload mới mã hoá ra một chuỗi khác, và chữ ký đúng cho payload mới phải là `ZNZ7NSJJsKIRsNxXkWPtDiPiDLyy0CEwYDK1pmIRbU8`. Hắn không có secret nên không tính được giá trị này. Nếu hắn giữ nguyên chữ ký cũ, server tính lại HMAC trên payload mới, thấy không khớp, và từ chối. Log thật từ test `tokenBiSua_bi401`: `BadJWSException: Signed JWT rejected: Invalid signature`.

> ⚠️ **JWT chỉ được ký, không được mã hoá.** Payload ở bước 2 chỉ là base64url, nên ai cầm token cũng đọc được. Test `loginDung_nhanToken_goiApiDuoc` in ra payload giải mã được mà không cần khoá nào: `{"sub":"trader","roles":["TRADER"],"scope":"orders.read orders.write","iss":"http://localhost:8081",...}`. Chữ ký chống **sửa**, không chống **đọc**. Vì vậy đừng đặt số CMND, số dư, email nội bộ vào payload. Nếu thật sự cần giấu nội dung, hãy dùng **JWE** (JSON Web Encryption). Loại JWT có chữ ký mà ta hay dùng có tên chính xác là **JWS** (JSON Web Signature).

#### Các claim và việc verify

Chữ ký chỉ chứng minh token do ai đó có khoá viết ra và chưa bị sửa. Để quyết định có tin token không, server còn phải kiểm các **claim** (các trường trong payload). Mỗi claim chuẩn trả lời một câu hỏi, và Spring kiểm sẵn một số chứ không phải tất cả:

| Claim | Nghĩa | Ai kiểm trong Spring |
|---|---|---|
| `iss` (issuer) | Ai phát hành token | Validator issuer, bật khi cấu hình `issuer-uri` |
| `sub` (subject) | Token nói về ai | Trở thành `authentication.getName()` (mặc định) |
| `aud` (audience) | Token dành cho service nào | **Không kiểm mặc định**; phải thêm `JwtAudienceValidator` hoặc property `audiences` |
| `exp`, `nbf` | Hết hạn lúc nào, có hiệu lực từ lúc nào | Validator thời gian, bật sẵn, cho phép lệch đồng hồ 60 giây |
| `iat` | Phát hành lúc nào | Không kiểm mặc định |
| `jti` | ID duy nhất của token | Không kiểm; dùng cho blacklist nếu tự làm |

Dòng `aud` là dòng cần nhớ nhất. Bộ validator mặc định chỉ gồm validator thời gian (kiểm `exp`, `nbf`) và một validator cho trường hợp token gắn với chứng chỉ của client. Bản "có issuer" thêm validator `iss`. Không có validator `aud` ở đâu cả.

> 📎 **Để tra mã nguồn (không cần thuộc):** validator issuer là `JwtIssuerValidator` (qua `JwtValidators.createDefaultWithIssuer`); validator thời gian là `JwtTimestampValidator`, hằng 60 giây là `DEFAULT_MAX_CLOCK_SKEW`; bộ mặc định là `JwtValidators.createDefault()`.

**Nếu muốn nhìn bộ validator mặc định trong mã nguồn:** phần để đối chiếu, không cần nhớ:

```java
// org.springframework.security.oauth2.jwt.JwtValidators (6.5.11)
public static OAuth2TokenValidator<Jwt> createDefaultWithIssuer(String issuer) {
    return createDefaultWithValidators(new JwtIssuerValidator(issuer));   // = mặc định + kiểm iss
}
public static OAuth2TokenValidator<Jwt> createDefault() {
    return new DelegatingOAuth2TokenValidator<>(
        Arrays.asList(new JwtTimestampValidator(), new X509CertificateThumbprintValidator(
            X509CertificateThumbprintValidator.DEFAULT_X509_CERTIFICATE_SUPPLIER)));
}
```

Với Spring Boot, bạn bật cả kiểm `iss` lẫn kiểm `aud` bằng cấu hình:

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: https://auth.example.com/realms/trading   # tự tìm jwks_uri, kiểm iss
          audiences: orders-api                                  # kiểm aud (Boot 3.x)
```

#### HS256 vs RS256/ES256 và JWKS

Chữ ký JWT có hai họ thuật toán, và lựa chọn giữa chúng ảnh hưởng trực tiếp tới an toàn của cả hệ thống.

**HS256 (HMAC-SHA256) là đối xứng**: cùng một secret dùng cho cả ký lẫn kiểm. Hệ quả: **ai kiểm được thì cũng ký được**. Nếu 6 service cùng giữ secret, chỉ cần một service bị lộ (in nhầm biến môi trường ra log, dump heap) là kẻ tấn công tự phát hành được token ADMIN cho cả hệ thống.

**RS256 (RSA) và ES256 (ECDSA trên đường cong P-256) là bất đối xứng**: có một cặp khoá. Private key dùng để ký, chỉ auth server giữ. Public key dùng để kiểm, công khai cho mọi người. Có public key cũng không ký được. Auth server công bố public key qua một **JWKS endpoint** (JSON Web Key Set, một URL trả về danh sách khoá công khai), ví dụ với Keycloak là `/realms/trading/protocol/openid-connect/certs`. Header của token chứa `kid` (key ID) để resource server biết dùng khoá nào trong danh sách.

Bảng dưới theo dõi resource server lấy khoá RS256 thế nào, từ lúc khởi động tới lúc auth server **xoay khoá** (thay khoá ký cũ bằng khoá mới):

| Thời điểm | Sự kiện | Resource server làm gì |
|---|---|---|
| Khởi động | Có `issuer-uri` | Gọi `<issuer>/.well-known/openid-configuration`, lấy ra `jwks_uri` |
| Token đầu tiên, `kid=k1` | Chưa có khoá trong cache | Tải JWKS, cache lại, kiểm bằng `k1` |
| Token sau, `kid=k1` | Có trong cache | Kiểm cục bộ, không gọi mạng |
| Auth server thêm `k2`, bắt đầu ký bằng `k2` | Gặp token có `kid=k2` lạ | Tải lại JWKS, thấy `k2`, kiểm. Không cần restart |
| Sau khi mọi token `k1` hết hạn | Auth server gỡ `k1` | Không ảnh hưởng |

Bảng này cho thấy vì sao xoay khoá với RS256 dễ: công bố khoá mới **song song** với khoá cũ trước, chuyển sang ký bằng khoá mới, rồi gỡ khoá cũ sau một khoảng bằng thời hạn token. Không service nào phải restart. Với HS256, bạn phải đổi secret ở mọi service cùng một lúc.

#### Các tấn công kinh điển và Spring chặn ở đâu

Phần này đi qua năm kiểu tấn công. Mỗi kiểu khai thác một chỗ mà một thư viện hay một cấu hình ngây thơ có thể tin nhầm.

**1. `alg: none`.** Kẻ tấn công gửi token có header `{"alg":"none"}` (base64url: `eyJhbGciOiJub25lIn0`), payload tuỳ ý, và phần chữ ký để trống. Một số thư viện đời đầu đọc `alg` từ header, thấy "none" thì bỏ qua bước kiểm chữ ký. Spring chặn ngay ở bước đầu tiên của decoder (đã trích ở mục 1.2): token không ký bị từ chối thẳng với lỗi "Unsupported algorithm of none", trước khi xét bất cứ thứ gì khác.

**2. Algorithm confusion (RS256 → HS256).** Đây là kiểu tấn công tinh vi hơn, đi theo ba bước:
1. Server dùng RS256, khoá kiểm được cấu hình là **public key RSA**, vốn công khai.
2. Kẻ tấn công lấy public key đó, viết một token với header `{"alg":"HS256"}`, và ký HMAC bằng **chính chuỗi public key làm secret**.
3. Thư viện ngây thơ đọc `alg` = HS256 từ header, lấy "khoá đã cấu hình" (chính là public key) làm secret HMAC để kiểm. Chữ ký khớp, và token giả được chấp nhận.

Gốc rễ của lỗ hổng là **để token tự khai thuật toán**. Spring chặn được vì **thuật toán do server cố định, không lấy từ header**. Decoder dựng một bộ chọn khoá đi kèm tập thuật toán được phép. Decoder tạo bằng `withPublicKey` hoặc `withJwkSetUri` mặc định chỉ chấp nhận **RS256**, còn decoder tạo bằng `withSecretKey` mặc định chỉ chấp nhận HS256. Token khai `alg` nằm ngoài tập này bị thư viện Nimbus từ chối trước cả khi tính chữ ký. Module ví dụ còn ghi rõ `.macAlgorithm(MacAlgorithm.HS256)` cho dễ đọc. Với Boot, tập thuật toán chỉnh được bằng `spring.security.oauth2.resourceserver.jwt.jws-algorithms`.

> 📎 **Để tra mã nguồn (không cần thuộc):** bộ chọn khoá là `JWSVerificationKeySelector` của Nimbus; mặc định RS256 nằm ở `NimbusJwtDecoder`: `defaultAlgorithms = (source) -> Set.of(JWSAlgorithm.RS256)`.

**3. Không kiểm `aud`.** Giả sử một token được phát cho `notification-service`, một service quyền thấp, và token này bị lộ qua log của một bên thứ ba. Kẻ tấn công mang nó sang gọi `orders-api`. Chữ ký hợp lệ (cùng auth server ký), `iss` hợp lệ, chỉ có `aud` là sai. Vì Spring không kiểm `aud` mặc định, `orders-api` chấp nhận. Đây là lỗ hổng phổ biến nhất trong thực tế. Cách sửa là cấu hình `audiences` riêng cho từng service.

**4. `jku`/`kid` do kẻ tấn công kiểm soát.** Header của token có thể chứa `jku`, một URL trỏ tới bộ khoá. Server nào tải khoá từ URL ghi trong token là đang để kẻ tấn công tự cung cấp khoá cho chính token giả của hắn, đồng thời mở đường cho SSRF (lừa server gọi vào mạng nội bộ). Tương tự, nếu `kid` được ghép thẳng vào câu SQL hay đường dẫn file, nó dẫn tới injection. Spring chỉ lấy khoá từ nguồn đã cấu hình sẵn (`jwk-set-uri`, `issuer-uri`, khoá cục bộ), và chỉ dùng `kid` để chọn khoá trong bộ đó.

**5. Secret HS256 yếu.** Secret như `"secret"` hay `"mySecretKey"` bị bẻ **offline**: kẻ tấn công chỉ cần có một token hợp lệ, rồi thử từng từ trong từ điển cho tới khi HMAC khớp, không cần gửi request nào tới server. Secret phải ngẫu nhiên và dài ít nhất 256 bit. Module ví dụ từ chối khởi động nếu secret ngắn hơn 32 byte, và thư viện Nimbus cũng báo lỗi độ dài khoá (`KeyLengthException`) khi ký bằng khoá quá ngắn.

### 6.3. Vì sao thiết kế như vậy — trade-off

**Vì sao token tự chứa (self-contained)?** Vì nó đổi một lần tra cứu qua mạng ở mỗi request lấy một lần kiểm chữ ký cục bộ (vài chục micro-giây với HMAC, chậm hơn với RSA nhưng vẫn nhỏ). Hệ thống scale ngang dễ, và auth server không thành điểm nghẽn. Cái giá: **không thu hồi được** token trước khi hết hạn (mục 7), và token **to** (vài trăm byte tới vài KB), đi kèm mọi request.

**Vì sao chỉ ký mà không mã hoá?** Vì phần lớn nhu cầu chỉ là "tin được ai phát hành và nội dung không bị sửa". Đọc được payload còn có ích: client dùng nó để hiển thị tên, biết khi nào token hết hạn. Mã hoá (JWE) thêm chi phí và thêm độ phức tạp quản lý khoá. Chỉ chọn JWE khi payload buộc phải chứa dữ liệu nhạy cảm; tốt hơn nữa là đừng đặt dữ liệu đó vào token.

**RS256 hay ES256?** Cả hai đều bất đối xứng. ES256 có khoá và chữ ký nhỏ hơn nhiều (chữ ký 64 byte, so với 256 byte của RSA 2048) và ký nhanh hơn. RS256 thì kiểm nhanh hơn và được hỗ trợ rộng hơn. Đa số auth server mặc định dùng RS256; cả hai đều chấp nhận được.

**Khi nào HS256 hợp lý?** Khi **chỉ một** ứng dụng vừa phát hành vừa kiểm token, như monolith trong module ví dụ. Không có ai khác cần kiểm, nên nhược điểm "ai kiểm được cũng ký được" không còn ý nghĩa. Hễ có service thứ hai cần kiểm token, hãy chuyển sang thuật toán bất đối xứng.

### 6.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: lác đác 401 "Jwt expired" dù token vừa được cấp.**
- *Triệu chứng:* một phần nhỏ request ngay sau khi đăng nhập bị 401, và chỉ xảy ra ở vài node.
- *Chẩn đoán:* so giờ hệ thống (`date`) giữa auth server và các node resource server; node lỗi bị lệch giờ vài phút do NTP (dịch vụ đồng bộ giờ) hỏng. Spring chỉ cho phép lệch 60 giây.
- *Sửa:* khắc phục NTP. Nếu không tránh được lệch (ví dụ thiết bị biên), tăng biên lệch bằng `new JwtTimestampValidator(Duration.ofSeconds(120))`, nhưng đừng để quá vài phút.

**Sự cố 2: sau khi auth server xoay khoá, một service báo 401 hàng loạt.**
- *Triệu chứng:* log `Signed JWT rejected: Another algorithm expected, or no matching key(s) found`.
- *Chẩn đoán:* service đó cấu hình **public key tĩnh** (`public-key-location`) thay vì `jwk-set-uri` hay `issuer-uri`, nên nó không bao giờ biết tới khoá mới.
- *Sửa:* chuyển sang dùng JWKS.
- *Phòng:* diễn tập xoay khoá ở môi trường staging.

**Sự cố 3: token chứa quá nhiều quyền làm header vượt giới hạn.**
- *Triệu chứng:* user có nhiều role nhận lỗi 400 "Request header is too large" từ Tomcat hoặc Nginx.
- *Nguyên nhân:* hàng trăm permission bị nhét vào token, khiến header `Authorization` vượt 8 KB (giới hạn mặc định `server.max-http-request-header-size` là 8KB).
- *Sửa:* token chỉ chứa role hoặc scope thô; quyền chi tiết để service tự tra (có cache).

### 6.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: JWT gồm mấy phần, phần nào bí mật?**
Đáp: Ba phần `header.payload.signature`, mỗi phần mã hoá base64url. Không phần nào bí mật: header và payload ai cũng đọc được, còn chữ ký chỉ chứng minh token nguyên vẹn và đến từ đúng nơi. Thứ bí mật duy nhất là **khoá ký**, và khoá đó không nằm trong token.

**Hỏi: Verify JWT cần kiểm những gì?**
Đáp: Kiểm chữ ký với thuật toán **do server cố định**, không theo header; kiểm `exp` và `nbf` với một biên lệch đồng hồ; kiểm `iss` là issuer mình tin; kiểm `aud` là chính service mình; và từ chối `alg: none`. Trong Spring, chữ ký, `none`, `exp`/`nbf` được kiểm sẵn; `iss` có khi dùng `issuer-uri`; còn `aud` phải tự bật.

**Hỏi: Giải thích algorithm confusion và cách Spring phòng.**
Đáp: Server dùng RS256. Kẻ tấn công đổi header thành HS256 và ký HMAC bằng public key, thứ vốn công khai. Thư viện nào tin `alg` trong header sẽ lấy public key làm secret HMAC và kiểm thành công. Spring và Nimbus chọn thuật toán từ cấu hình phía server, với một tập thuật toán cho phép (mặc định chỉ RS256 cho decoder dùng khoá RSA hoặc JWKS), nên token khai HS256 bị từ chối ngay.

**Hỏi: HS256 hay RS256 cho hệ thống 6 microservice?**
Đáp: RS256 hoặc ES256. Auth server giữ private key, các service lấy public key qua JWKS, và xoay khoá bằng `kid` mà không cần restart. HS256 buộc phải chia secret cho cả 6 service, và vì ai kiểm được cũng ký được, một service bị lộ là cả hệ thống bị lộ.

**Hỏi: Đặt role vào JWT có vấn đề gì?**
Đáp: Role trong token là ảnh chụp tại lúc phát hành. Nếu bạn thu hồi role của một user, thay đổi chỉ có hiệu lực khi token cũ hết hạn (vài phút nếu access token ngắn). Token cũng phình to nếu nhét quá nhiều quyền. Cách thường làm là đặt role hoặc scope thô vào token, còn quyền chi tiết và quyền sở hữu thì kiểm trong service.

**Hỏi: `kid` dùng để làm gì?**
Đáp: `kid` chỉ ra khoá nào trong JWKS đã ký token. Nhờ vậy auth server có thể công bố nhiều khoá cùng lúc và xoay khoá dần dần. Resource server gặp `kid` lạ thì tải lại JWKS (có giới hạn tần suất). `kid` chỉ được dùng để tra trong bộ khoá đã cấu hình sẵn, không bao giờ để tải khoá từ nơi khác hay ghép vào câu truy vấn.

### 6.6. Trả lời mẫu

**Bản 30 giây.** "JWT gồm header, payload, signature, mỗi phần là base64url. Nó chỉ được ký chứ không mã hoá, nên không đặt dữ liệu nhạy cảm vào. Khi verify phải kiểm chữ ký với thuật toán cố định phía server, rồi `exp`, `iss` và `aud`. Hệ nhiều service thì dùng RS256 hoặc ES256 với JWKS và `kid` để xoay khoá; HS256 chỉ hợp khi một ứng dụng vừa phát hành vừa kiểm token."

**Bản 2 phút.** "JWT đưa thông tin người dùng vào token kèm chữ ký, nên mỗi service tự kiểm được mà không phải gọi auth server. Chữ ký là HMAC hoặc RSA/ECDSA tính trên chuỗi `header.payload`. Đổi một ký tự trong payload, ví dụ `TRADER` thành `ADMIN`, là chữ ký không còn khớp, và Spring trả 401 `invalid_token`. Nhưng payload chỉ là base64url nên ai cũng đọc được.

Khi verify, `JwtDecoder` của Spring từ chối token không ký, và chọn thuật toán theo cấu hình chứ không theo header. Nhờ vậy nó chặn được cả `alg: none` lẫn algorithm confusion. Sau đó nó kiểm `exp` với 60 giây lệch đồng hồ và kiểm `iss`. Điểm hay bị quên là `aud`: Spring không kiểm mặc định, nên tôi luôn cấu hình `audiences` để token của service này không dùng được ở service khác.

Với nhiều service, tôi dùng RS256: private key chỉ nằm ở auth server, public key phát qua JWKS, và `kid` cho phép xoay khoá không cần restart. HS256 thì ai kiểm được cũng ký được, nên chỉ hợp với một ứng dụng duy nhất."

▶ Chạy thử: `mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=LoginAndJwtFlowTest` (in payload decode được; sửa payload, hết hạn, sai issuer đều 401). Cấu hình decoder: [`JwtConfig.java`](../08-spring-security/examples/src/main/java/com/tutorial/security/config/JwtConfig.java); lý do module dùng HS256: [README ví dụ](../08-spring-security/examples/README.md).

📖 Bản full: [Phần 7](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-7-jwt) (mục 7.2–7.4)

---

## 7. Session hay JWT, refresh token, rotation và thu hồi

**Interviewer muốn kiểm tra gì.** Câu cơ bản: "session khác JWT thế nào, khi nào dùng cái nào?", "logout với JWT làm sao?", "refresh token để làm gì, lưu ở đâu?". Ở mức senior, bạn phải thiết kế được **refresh token rotation kèm phát hiện dùng lại (reuse detection)**, giải thích được vì sao phát hiện dùng lại thì phải thu hồi **cả họ token**, và nói rõ được trade-off giữa việc thu hồi nhanh với chi phí tra cứu.

### 7.1. Bài toán cụ thể

Một trader báo mất điện thoại, và bộ phận hỗ trợ bấm "khoá tài khoản". Nếu hệ thống dùng session, chỉ cần xoá session trong Redis là xong: request tiếp theo từ điện thoại đó bị 401 ngay. Nhưng nếu hệ thống dùng JWT access token sống **30 ngày** (cấu hình "cho tiện, đỡ phải đăng nhập lại"), kẻ nhặt được điện thoại vẫn đặt lệnh được suốt 30 ngày. Lý do là mọi service chỉ kiểm chữ ký và `exp`, không hỏi ai xem token còn được phép dùng không.

Ngược lại, nếu rút access token xuống 5 phút, người dùng phải đăng nhập lại 12 lần mỗi giờ. Vậy bài toán là: **vừa thu hồi được nhanh, vừa không làm phiền người dùng, vừa giữ được lợi ích "không cần tra cứu" của JWT**.

### 7.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** session (stateful) vs JWT (stateless), bốn giá trị `SessionCreationPolicy` (mặc định `IF_REQUIRED`, API dùng `STATELESS`), access token ngắn + refresh token opaque lưu dạng hash, rotation kèm phát hiện dùng lại (thu hồi cả "họ" token), blacklist `jti` hoặc token version khi cần thu hồi tức thì, BFF cho SPA.

#### Session vs JWT

Hai cách này khác nhau ở một điểm gốc: trạng thái đăng nhập được lưu ở đâu.

- **Session (stateful)**: server lưu trạng thái đăng nhập (trong bộ nhớ, hoặc trong Redis qua Spring Session). Trình duyệt chỉ giữ một **session ID** ngẫu nhiên trong cookie (`JSESSIONID`). Mỗi request, server lấy ID đó tra trong kho session.
- **JWT (stateless)**: server không lưu gì cả. Token tự mang thông tin người dùng và chữ ký.

> 💡 Hình dung đời thường: session giống **vé gửi xe có số**. Thông tin xe nằm trong sổ của bãi, mất vé thì bãi gạch số đó là xong. JWT giống **giấy phép lái xe có dấu đỏ chống giả**. Cảnh sát nhìn dấu là tin, không cần gọi về trung tâm; nhưng nếu giấy phép đã bị thu hồi mà bạn vẫn cầm bản gốc, cảnh sát ở xa không thể biết.

**Trong Spring Security, việc "có dùng session hay không" được điều khiển bằng một cấu hình duy nhất: `SessionCreationPolicy`, với bốn giá trị.** Interviewer hay hỏi "STATELESS khác NEVER thế nào?", nên hãy nhớ cả bốn:

1. **`IF_REQUIRED`** (mặc định): Spring chỉ tạo session khi cần, ví dụ khi form login thành công và phải lưu context. Request không cần thì không tạo.
2. **`ALWAYS`**: luôn tạo session cho mọi request, kể cả khi chưa ai đăng nhập.
3. **`NEVER`**: Spring **không tự tạo** session, nhưng nếu session đã tồn tại (do phần khác của ứng dụng tạo) thì vẫn **dùng** nó để đọc context.
4. **`STATELESS`**: Spring không tạo session **và cũng không đọc** context từ session, kể cả khi có session. Đây là giá trị dành cho API JWT.

```java
http.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS));   // module ví dụ
```

Khác biệt giữa `NEVER` và `STATELESS` nằm ở chữ "đọc": với `NEVER`, nếu một servlet khác lỡ tạo session và có context trong đó, Spring vẫn coi người dùng là đã đăng nhập; với `STATELESS`, mỗi request bắt buộc tự mang credential (token). Lưu ý `STATELESS` chỉ ràng buộc **Spring Security**: code của bạn gọi `request.getSession()` thì Tomcat vẫn tạo session như thường. Bên ASP.NET Core không có công tắc tương ứng, vì cookie authentication và JWT bearer là hai scheme tách hẳn nhau.

> 📎 **Để tra mã nguồn (không cần thuộc):** enum `SessionCreationPolicy`; giá trị mặc định nằm ở `SessionManagementConfigurer` (`IF_REQUIRED` khi không cấu hình); với `STATELESS`, context được lưu theo request thay vì theo session.

Từ điểm khác biệt gốc giữa session và JWT, mọi khác biệt khác suy ra được. Bảng sau tóm tắt:

| Tiêu chí | Session | JWT stateless |
|---|---|---|
| Thu hồi, logout | Xoá session là có hiệu lực ngay | Token còn hạn vẫn dùng được, cần cơ chế bổ sung |
| Scale ngang | Cần kho session chung (Redis) hoặc sticky session | Mỗi node tự kiểm |
| Chi phí mỗi request | Một lần tra kho session | Một lần kiểm chữ ký cục bộ |
| CSRF | Có nguy cơ (cookie tự được gửi), phải bật CSRF | Không, nếu token nằm ở header |
| XSS | Cookie `HttpOnly` không đọc được bằng JS | Token trong `localStorage` bị đánh cắp được |
| Hợp với | Web render phía server, BFF | API cho mobile, service-to-service, nhiều resource server |

#### Access token + refresh token

Lời giải chuẩn cho bài toán ở 7.1 là dùng **hai loại token**, mỗi loại tối ưu cho một yêu cầu:

- **Access token** sống ngắn (5–15 phút), là JWT stateless. Nó được gửi tới mọi API và được kiểm cục bộ, không tra cứu gì.
- **Refresh token** sống dài (vài ngày tới vài tuần), và là **stateful**: server lưu nó trong DB. Nó chỉ được gửi tới **endpoint cấp token** của auth server, không bao giờ tới API nghiệp vụ. Khi access token hết hạn, client dùng refresh token để xin access token mới. Refresh token nên là một chuỗi ngẫu nhiên không mang ý nghĩa gì (opaque, ví dụ 32 byte từ `SecureRandom`), và được lưu trong DB dưới dạng **hash**, giống như mật khẩu: DB có lộ thì kẻ tấn công cũng không dùng được token.

Một bảng lưu refresh token gợi ý:

```sql
CREATE TABLE refresh_token (
    token_hash   CHAR(64)    PRIMARY KEY,   -- SHA-256 của token (token đủ ngẫu nhiên nên SHA-256 là đủ, không cần BCrypt)
    family_id    UUID        NOT NULL,      -- mọi token sinh ra từ cùng một lần đăng nhập
    user_id      VARCHAR(64) NOT NULL,
    expires_at   TIMESTAMP   NOT NULL,
    used_at      TIMESTAMP,                 -- đã đổi lấy token mới chưa
    revoked_at   TIMESTAMP                  -- bị thu hồi (logout, khoá tài khoản, phát hiện dùng lại)
);
```

Cột đáng chú ý nhất là `family_id`. Mỗi lần đăng nhập sinh ra một "họ" token: refresh token đầu tiên, rồi các token mới được cấp từ nó, đều chung một `family_id`. Lát nữa ta sẽ thấy vì sao cần nhóm chúng lại.

> Vì sao ở đây SHA-256 lại đủ, trong khi mật khẩu phải dùng BCrypt? Mật khẩu người dùng có ít độ ngẫu nhiên (đoán được bằng từ điển), nên phải băm chậm để làm khó việc đoán. Refresh token là 256 bit ngẫu nhiên, không từ điển nào đoán được, nên băm nhanh là đủ, và tra cứu theo hash được ngay bằng primary key.

#### Rotation với reuse detection: timeline

Refresh token sống lâu nên là mục tiêu hấp dẫn. **Rotation** là kỹ thuật bảo vệ nó: mỗi lần dùng refresh token để xin token mới, server cấp luôn một refresh token **mới** và đánh dấu cái cũ là đã dùng. Mỗi refresh token vì thế chỉ dùng được một lần. Nếu một token đã dùng bị gửi lại, đó là dấu hiệu có người khác đang giữ nó.

Hãy theo một kịch bản cụ thể. Alice đăng nhập lúc 09:00, nhận access token `A1` (sống 15 phút) và refresh token `R1` (thuộc family `F`). Lúc 09:05, kẻ tấn công đánh cắp được `R1`, ví dụ qua một extension trình duyệt độc hại.

| Thời điểm | Ai gửi gì | Trạng thái DB của family F | Server làm gì |
|---|---|---|---|
| 09:00 | Alice đăng nhập | R1 (mới) | Cấp A1 + R1 |
| 09:15 | Alice: `POST /refresh` với R1 | R1 used, R2 (mới) | R1 hợp lệ, chưa dùng → cấp A2 + **R2**, đánh dấu R1 đã dùng |
| 09:20 | Kẻ tấn công: `POST /refresh` với R1 | R1 **đã dùng** | **Phát hiện dùng lại** → thu hồi **mọi token của family F** (R2 cũng chết), trả 401 |
| 09:30 | Alice: `POST /refresh` với R2 | F đã thu hồi | 401, Alice phải đăng nhập lại (và hệ thống có thể cảnh báo) |
| 09:30 | Kẻ tấn công | F đã thu hồi | Không còn token dài hạn nào dùng được; A2 (nếu có) hết hạn lúc 09:30 |

Điểm mấu chốt nằm ở dòng 09:20. Server **không biết** ai trong hai người là kẻ trộm. Có thể kẻ trộm dùng trước rồi Alice dùng sau, hoặc ngược lại như trong bảng. Cách an toàn duy nhất là thu hồi cả họ, buộc người thật đăng nhập lại bằng mật khẩu. Kẻ trộm không có mật khẩu nên mất quyền truy cập. Ngược lại, nếu server chỉ từ chối token bị dùng lại mà giữ R2 sống, thì trong trường hợp kẻ trộm refresh trước và đang cầm R2, hắn sẽ dùng tiếp mãi mãi.

Trong trường hợp xấu nhất, kẻ trộm chỉ giữ được quyền trong **thời hạn còn lại của access token** mà hắn đang cầm. Đó là lý do access token phải ngắn.

#### Thu hồi JWT: các cách và trade-off

Rotation bảo vệ refresh token, nhưng còn câu hỏi: làm sao vô hiệu hoá một **access token** đang còn hạn? Có năm cách, khác nhau ở độ trễ thu hồi và chi phí phải trả:

| Cách | Cơ chế | Độ trễ thu hồi | Chi phí |
|---|---|---|---|
| 1. Access ngắn + thu hồi refresh token | Logout/khoá: đặt `revoked_at` cho family | Tối đa bằng TTL access token (5–15 phút) | Không tra cứu ở API (phổ biến nhất) |
| 2. Blacklist `jti` | Redis key `jti`, TTL = thời gian còn lại của token | Tức thì | Một lần tra Redis mỗi request ở mọi service |
| 3. Token version theo user | Claim `ver`; tăng `ver` trong DB khi đổi mật khẩu, "đăng xuất mọi thiết bị" | Tức thì (hoặc theo TTL cache) | Tra version theo user (cache được) |
| 4. Introspection (RFC 7662) | Token opaque, API hỏi auth server mỗi lần | Tức thì | Gọi mạng mỗi request (có thể cache ngắn) |
| 5. Đổi signing key | Mọi token cũ thành vô hiệu | Tức thì, cho **tất cả** user | Cả hệ thống phải đăng nhập lại; chỉ khi lộ khoá |

Quy luật chung của bảng: muốn thu hồi tức thì thì phải tra cứu một thứ gì đó ở mỗi request, tức là đánh đổi một phần tính stateless. Câu trả lời của senior là dùng cách 1 làm nền cho mọi trường hợp, rồi thêm cách 2 hoặc 3 cho **những sự kiện nhạy cảm** như khoá tài khoản vì gian lận hay đổi mật khẩu, chấp nhận mất tính stateless ở đúng những chỗ thật sự cần.

### 7.3. Vì sao thiết kế như vậy — trade-off

**Vì sao cần hai loại token thay vì một?** Vì có hai yêu cầu mâu thuẫn nhau. Token gửi tới mọi API thì dễ lộ và phải được kiểm nhanh, nên cần ngắn hạn và stateless. Còn phiên đăng nhập thì cần kéo dài và thu hồi được, nên cần dài hạn và stateful. Tách ra hai loại cho phép mỗi loại tối ưu một yêu cầu. Refresh token chỉ đi tới một endpoint duy nhất nên ít cơ hội bị lộ, và vì nó stateful nên thu hồi được.

**Vì sao refresh token nên là chuỗi opaque chứ không phải JWT?** Vì lần nào dùng nó cũng phải tra DB (để kiểm đã dùng chưa, đã bị thu hồi chưa). Khi đã phải tra DB, tính tự chứa của JWT trở nên vô ích, chỉ tốn chỗ và còn làm lộ thông tin.

**Vì sao không dùng session cho mọi thứ luôn?** Thực ra, với một web app chỉ có một backend, session thường **đơn giản và an toàn hơn** JWT: thu hồi tức thì, cookie `HttpOnly` mà JavaScript không đọc được. JWT chỉ đáng giá khi có nhiều resource server độc lập, có mobile app, hoặc có giao tiếp giữa các service. Chọn JWT chỉ vì "stateless nghe hiện đại", rồi lại tự xây blacklist để thu hồi, là đi một vòng để quay về session.

**Còn SPA thì sao?** Xu hướng hiện nay là **BFF (Backend for Frontend)**: một backend nhỏ đứng giữa trình duyệt và các API. Trình duyệt chỉ nói chuyện với BFF bằng session cookie `HttpOnly; Secure; SameSite`. BFF giữ access token và refresh token ở phía server, tự gắn token khi gọi API. Token không bao giờ nằm trong JavaScript, nên dù trang có lỗi XSS, kẻ tấn công cũng không lấy được token mang đi nơi khác.

### 7.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: người dùng bị đăng xuất ngẫu nhiên khi mở nhiều tab.**
- *Triệu chứng:* user mở 3 tab. Cả 3 cùng phát hiện access token hết hạn và cùng gọi `/refresh` với cùng `R1`. Tab đầu thành công, hai tab sau bị coi là **dùng lại**, và cả family bị thu hồi.
- *Chẩn đoán:* log của auth server có các cảnh báo reuse cách nhau vài mili-giây, cùng IP, cùng user agent.
- *Sửa:* ở frontend, gộp các lần refresh lại thành một (một promise dùng chung giữa các tab qua `BroadcastChannel` hoặc lock). Ở server, cho một **khoảng ân hạn** ngắn (vài giây): token vừa dùng mà bị gửi lại trong khoảng đó thì trả lại đúng cặp token mới vừa cấp, thay vì thu hồi.

**Sự cố 2: khoá tài khoản rồi mà kẻ gian vẫn đặt lệnh thêm 14 phút.**
- *Triệu chứng:* audit cho thấy có lệnh được đặt sau thời điểm khoá.
- *Nguyên nhân:* hệ thống chỉ thu hồi refresh token, còn access token 15 phút vẫn còn hạn.
- *Sửa:* với sự kiện khoá vì gian lận, đẩy `jti` hoặc `user_id` vào blacklist Redis mà các service đều kiểm (cách 2 hoặc 3); hoặc rút ngắn TTL access token cho các thao tác nhạy cảm.

**Sự cố 3: bảng `refresh_token` phình tới hàng chục triệu dòng.**
- *Triệu chứng:* `/refresh` chậm dần theo thời gian.
- *Nguyên nhân:* không ai dọn token đã hết hạn và token đã dùng.
- *Sửa:* chạy job xoá token có `expires_at` đã qua. Lưu ý giữ lại token đã dùng của những family còn sống đủ lâu, vì cần chúng để phát hiện dùng lại. Thêm index theo `family_id` để thu hồi cả họ được nhanh.

### 7.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Logout với JWT làm thế nào?**
Đáp: Phía client xoá token; phía server thu hồi refresh token, cả family, trong DB. Access token hiện tại vẫn sống tới khi hết hạn, nên phải giữ nó ngắn. Nếu yêu cầu logout có hiệu lực tức thì, tôi thêm blacklist theo `jti` với TTL bằng thời gian còn lại của token, và chấp nhận một lần tra Redis ở mỗi request.

**Hỏi: Refresh token lưu ở đâu phía client?**
Đáp: Với web, lưu trong cookie `HttpOnly; Secure; SameSite=Strict`, và giới hạn `Path` chỉ tới endpoint refresh. Như vậy JavaScript không đọc được nó, và trình duyệt chỉ gửi nó tới đúng một chỗ. Vì endpoint này dùng cookie, nó cần được chống CSRF. Với mobile, lưu trong Keychain (iOS) hoặc Keystore (Android). Với SPA, tốt nhất là để BFF giữ refresh token phía server.

**Hỏi: Refresh token rotation là gì? Vì sao phát hiện dùng lại thì thu hồi cả họ?**
Đáp: Mỗi lần refresh, server cấp một refresh token mới và đánh dấu cái cũ là đã dùng. Nếu một token đã dùng bị gửi lại, nghĩa là có hai bên đang giữ nó, một trong hai là kẻ trộm, và server không phân biệt được ai. Thu hồi cả family buộc người thật đăng nhập lại bằng mật khẩu, còn kẻ trộm mất mọi token dài hạn.

**Hỏi: Access token nên sống bao lâu?**
Đáp: 5–15 phút là phổ biến. Con số này cũng chính là độ trễ thu hồi tối đa nếu hệ thống chỉ dựa vào việc thu hồi refresh token. Ngắn hơn thì tải refresh tăng lên; dài hơn thì khi token bị lộ, kẻ tấn công có nhiều thời gian lạm dụng hơn.

**Hỏi: Khi nào chọn session thay vì JWT?**
Đáp: Khi là web app render phía server, hoặc SPA đi qua BFF, chỉ có một backend, và cần thu hồi tức thì. Trường hợp đó session đơn giản và an toàn hơn, scale được bằng Spring Session trên Redis. JWT hợp với API phục vụ mobile, nhiều resource server, hoặc service-to-service, nơi lợi ích kiểm cục bộ lớn hơn cái khó của việc thu hồi.

**Hỏi: Đổi mật khẩu thì token cũ xử lý thế nào?**
Đáp: Thu hồi mọi refresh token family của user đó. Nếu cần hiệu lực tức thì cho cả access token, tăng `token_version` của user trong DB; token nào mang version cũ sẽ bị từ chối ở bước validate. Việc này làm bằng một `OAuth2TokenValidator<Jwt>` tự viết, so claim `ver` trong token với version hiện tại của user (có cache).

### 7.6. Trả lời mẫu

**Bản 30 giây.** "Session lưu trạng thái ở server, nên thu hồi tức thì nhưng cần kho session chung và phải chống CSRF. JWT tự chứa, nên scale dễ nhưng khó thu hồi. Tôi dùng access token JWT ngắn 5–15 phút cộng với refresh token opaque lưu dạng hash, có rotation: mỗi lần refresh cấp token mới, token cũ bị dùng lại thì thu hồi cả họ. Logout là thu hồi refresh token; khi cần hiệu lực tức thì, tôi thêm blacklist `jti` hoặc token version."

**Bản 2 phút.** "Tôi chọn giữa session và JWT theo kiến trúc. Một backend phục vụ web thì tôi dùng session hoặc BFF, vì đơn giản và thu hồi tức thì. Nhiều resource server và có mobile thì tôi dùng JWT.

Với JWT, tôi tách hai loại token vì có hai yêu cầu mâu thuẫn. Access token đi tới mọi API nên phải ngắn và stateless. Refresh token chỉ đi tới auth endpoint nên được sống dài, là stateful, lưu dạng SHA-256 trong DB và nhóm theo family.

Tôi dùng rotation kèm phát hiện dùng lại. Ví dụ alice refresh lúc 9h15 bằng R1 và nhận R2; kẻ trộm gửi lại R1 lúc 9h20; server thấy R1 đã dùng nên thu hồi cả family. Kẻ trộm mất mọi token dài hạn, alice chỉ phải đăng nhập lại.

Độ trễ thu hồi tối đa bằng TTL của access token. Với sự kiện nhạy cảm như khoá tài khoản vì gian lận, tôi thêm blacklist `jti` hoặc token version, chấp nhận một lần tra Redis có cache. Một chi tiết thực tế: nhiều tab cùng refresh một lúc rất dễ bị nhận nhầm là dùng lại, nên server cần một khoảng ân hạn vài giây."

📖 Bản full: [Phần 6](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-6-session-based-vs-stateless), [Phần 7](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-7-jwt) (mục 7.5–7.7)

---

## 8. OAuth2 và OpenID Connect: Authorization Code + PKCE, Client Credentials

**Interviewer muốn kiểm tra gì.** Các câu hay gặp: "OAuth2 là gì, khác OIDC thế nào?", "đi qua Authorization Code flow", "PKCE để làm gì?", "service gọi service thì dùng flow nào?", "Spring Boot app của bạn đóng vai trò gì trong OAuth2?". Người hỏi muốn xem bạn có nói được **từng bước của flow và vì sao mỗi bước tồn tại** không, chứ không chỉ thuộc tên flow; và bạn có phân biệt được access token với ID token không.

### 8.1. Bài toán cụ thể

Công ty có ba ứng dụng: web giao dịch (một SPA), app mobile, và một công cụ phân tích của đối tác muốn đọc lịch sử lệnh của khách hàng (khi khách đồng ý). Nếu ứng dụng nào cũng tự nhận username và mật khẩu:
- Đối tác cầm mật khẩu của khách thì có toàn quyền như khách. Khách không thu hồi được quyền đó nếu không đổi mật khẩu, và nếu đối tác bị hack thì mật khẩu của khách cũng lộ.
- Mỗi ứng dụng tự làm phần đăng nhập riêng, nên không có đăng nhập một lần (SSO), và không bật được xác thực nhiều lớp (MFA) tập trung ở một chỗ.

**OAuth2** giải bài toán này bằng **uỷ quyền**. Người dùng đăng nhập **trực tiếp với authorization server**, đồng ý cấp cho ứng dụng một **phạm vi quyền** (scope), và ứng dụng nhận về một **access token** giới hạn đúng trong phạm vi đó. Ứng dụng không bao giờ thấy mật khẩu.

OAuth2 định nghĩa bốn vai trò. Áp vào ví dụ trên:

| Vai trò | Là ai trong ví dụ |
|---|---|
| **Resource Owner** | Khách hàng |
| **Client** | SPA giao dịch, app mobile, công cụ của đối tác |
| **Authorization Server** | Keycloak (hoặc Entra ID, Auth0, Spring Authorization Server) |
| **Resource Server** | `orders-api` viết bằng Spring Boot với `oauth2ResourceServer()` |

**OIDC (OpenID Connect) là lớp xác thực xây trên OAuth2.** OAuth2 chỉ nói "client được phép truy cập tài nguyên", nó không chuẩn hoá câu hỏi "người dùng là ai". OIDC bổ sung phần đó bằng bốn thứ:
- **ID token**: luôn là JWT, có `aud` là **client** (không phải API), dùng để cho client biết ai vừa đăng nhập.
- Scope đặc biệt `openid` để yêu cầu dùng OIDC.
- Endpoint UserInfo để lấy thêm thông tin người dùng.
- **Discovery** qua `/.well-known/openid-configuration`, nơi server công bố mọi endpoint của nó.

"Đăng nhập bằng Google" chính là OIDC.

### 8.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** bốn vai trò (resource owner, client, authorization server, resource server), các grant type (bốn nên dùng, hai đã bị loại), Authorization Code + PKCE (`code_verifier`/`code_challenge`, `state`), Client Credentials cho service-to-service, ID token (OIDC) khác access token, resource server cấu hình bằng `issuer-uri` + `audiences`.

#### Các grant type: bốn cách nên dùng, hai cách đã bị loại

**"OAuth2 có những flow (grant type) nào, dùng khi nào?" là câu gần như chắc chắn bị hỏi; câu trả lời là có bốn grant type nên dùng hôm nay và hai grant type đã bị loại.** "Grant type" là cách client chứng minh mình được phép nhận token, và nó hiện ra trong request tới endpoint `/token` qua tham số `grant_type`. Chọn grant type dựa vào hai câu hỏi: có người dùng ngồi trước màn hình không, và thiết bị có trình duyệt không.

1. **Authorization Code (kèm PKCE)**: có người dùng, có trình duyệt hoặc app mobile. Đây là flow mặc định cho mọi ứng dụng có đăng nhập, phân tích từng bước ngay dưới.

   ```
   POST /token  grant_type=authorization_code&code=abc&redirect_uri=...&client_id=trading-spa&code_verifier=dBjft...
   ```

2. **Client Credentials**: không có người dùng, service tự gọi service. Phân tích ở phần sau.

   ```
   POST /token  grant_type=client_credentials&client_id=recon&client_secret=***&scope=orders.read
   ```

3. **Refresh Token**: không phải cách đăng nhập, mà là cách **đổi refresh token lấy access token mới** khi access token hết hạn, không bắt người dùng đăng nhập lại (cơ chế rotation ở mục 7).

   ```
   POST /token  grant_type=refresh_token&refresh_token=R1&client_id=trading-spa
   ```

4. **Device Authorization (RFC 8628)**: có người dùng nhưng thiết bị **không có trình duyệt hoặc khó gõ phím**, như smart TV, CLI, thiết bị IoT. Thiết bị hiện một mã ngắn, người dùng mở điện thoại vào một URL và gõ mã đó để đăng nhập, trong lúc thiết bị hỏi định kỳ `/token` xem đã xong chưa.

   ```
   POST /device_authorization  client_id=tv-app            -> device_code, user_code=WDJB-MJHT, verification_uri
   POST /token  grant_type=urn:ietf:params:oauth:grant-type:device_code&device_code=...&client_id=tv-app   (hỏi lặp lại)
   ```

Hai grant type **đã bị loại** khỏi OAuth 2.1 và khuyến nghị bảo mật hiện hành (RFC 9700); bạn cần biết tên và lý do, vì interviewer hay hỏi "sao không dùng Password grant cho nhanh?":

5. **Implicit**: trả access token thẳng trong URL redirect, không qua bước đổi code. Bị loại vì token lộ qua URL (lý do chi tiết ở đoạn "Vì sao không trả token thẳng ở bước 4?" bên dưới).
6. **Resource Owner Password Credentials (Password grant)**: client nhận thẳng username/password của người dùng rồi gửi lên `/token`. Bị loại vì phá vỡ mục đích uỷ quyền (lý do chi tiết ở 8.3).

Ngoài sáu cái tên trên còn có các grant type mở rộng cho tình huống đặc biệt, đáng nhắc tên nếu được hỏi sâu: **Token Exchange** (RFC 8693, đổi một token lấy token khác có `aud` hẹp hơn khi service gọi tiếp service, xem câu hỏi về gateway ở 8.5) và **JWT Bearer** (RFC 7523, client dùng một JWT tự ký làm bằng chứng thay cho `client_secret`).

> 💡 Liên hệ .NET: trong ASP.NET Core, `AddOpenIdConnect` mặc định dùng Authorization Code + PKCE (giống `oauth2Login()` của Spring), còn Client Credentials thường làm bằng `IdentityModel` hoặc Duende `AccessTokenManagement` (giống `OAuth2AuthorizedClientManager` của Spring).

#### Authorization Code + PKCE

Đây là flow dành cho người dùng thật đăng nhập qua trình duyệt hoặc mobile. Nó dùng thêm **PKCE** (Proof Key for Code Exchange, RFC 7636), một cặp giá trị giúp chứng minh "người đổi code lấy token chính là người đã bắt đầu flow". Cặp giá trị gồm một chuỗi bí mật và giá trị băm của nó. Ví dụ chuẩn trong RFC 7636 (Phụ lục B), đã kiểm lại bằng Node.js:

```
code_verifier  = dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk        (ngẫu nhiên, client giữ bí mật)
code_challenge = BASE64URL(SHA256(code_verifier))
               = E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM
```

Client gửi `code_challenge` đi trước, giữ `code_verifier` lại. Vì SHA-256 không đảo ngược được, ai thấy challenge cũng không suy ra được verifier. Giờ hãy đi từng bước khi SPA giao dịch đăng nhập qua Keycloak. Bảng dưới có hai khái niệm về kênh: **front-channel** là đi qua trình duyệt (qua URL, redirect), còn **back-channel** là client gọi thẳng tới server, không qua trình duyệt.

| Bước | Ai → ai, kênh | Nội dung | Vì sao bước này tồn tại |
|---|---|---|---|
| 1 | Client tự làm | Sinh `code_verifier`, tính `code_challenge`, sinh `state` ngẫu nhiên | Chuẩn bị bằng chứng mà chỉ client thật có |
| 2 | Trình duyệt → AS (front-channel) | `GET /authorize?response_type=code&client_id=trading-spa&redirect_uri=https://app.example.com/cb&scope=openid orders.read orders.write&state=xyz&code_challenge=E9Mel...&code_challenge_method=S256` | AS ghi nhớ challenge gắn với lần uỷ quyền này |
| 3 | Người dùng ↔ AS | Trang đăng nhập (MFA nếu có), trang đồng ý | Mật khẩu chỉ nhập ở AS, client không bao giờ thấy |
| 4 | AS → trình duyệt → client | `302 https://app.example.com/cb?code=abc&state=xyz` | Code đi qua trình duyệt nên phải ngắn hạn (thường dưới 1 phút) và chỉ dùng một lần |
| 5 | Client tự làm | So `state` nhận về với `state` đã gửi | Chống CSRF ở bước redirect: kẻ tấn công không thể "nhét" code của tài khoản họ vào phiên của nạn nhân |
| 6 | Client → AS (back-channel, gọi trực tiếp) | `POST /token` với `grant_type=authorization_code`, `code=abc`, `redirect_uri`, `client_id`, **`code_verifier=dBjft...`** (client bí mật thì kèm `client_secret`) | Token được trả qua kênh trực tiếp, không qua URL |
| 7 | AS tự làm | Tính `BASE64URL(SHA256(code_verifier))`, so với challenge ở bước 2; kiểm `redirect_uri` khớp | Ai chặn được `code` ở bước 4 mà không có verifier thì không đổi được token |
| 8 | AS → client | `access_token` (cho API), `id_token` (cho client), `refresh_token` | |
| 9 | Client → resource server | `GET /api/orders` với `Authorization: Bearer <access_token>` | Resource server kiểm token như mục 1 và mục 6 |

(AS là viết tắt của Authorization Server.)

**Vì sao không trả token thẳng ở bước 4?** Vì mọi thứ đi qua URL của trình duyệt đều có thể bị lộ: qua lịch sử trình duyệt, qua header `Referer` gửi sang trang khác, qua log của proxy, qua extension. **Implicit flow** đời cũ làm đúng điều đó (trả token trong phần fragment của URL), và đã bị loại khỏi OAuth 2.1. Code thì khác: nếu không có bước 6–7, code hoàn toàn vô dụng.

**Đã có code rồi, vì sao còn cần PKCE?** Vì code vẫn có thể bị chặn. Trên mobile, một app độc hại có thể đăng ký cùng custom URL scheme (ví dụ `trading://callback`) và nhận được code ở bước 4. SPA và mobile là **public client**, tức client không giữ được `client_secret`: mã chạy trên máy người dùng, ai cũng giải nén ra xem được. Không có PKCE, kẻ chặn được code là đổi được token. Có PKCE, verifier chưa từng đi qua mạng trước bước 6, nên kẻ chặn không có nó. Hiện nay PKCE được khuyến nghị cho **mọi** client, kể cả client có secret (RFC 9700, OAuth 2.0 Security Best Current Practice).

> 💡 Hình dung đời thường: PKCE giống **xé đôi tờ phiếu gửi đồ**. Bạn giữ một nửa (verifier), quầy giữ nửa kia (challenge). Ai nhặt được số thứ tự (code) mà không có nửa phiếu của bạn thì cũng không lấy được đồ.

#### Client Credentials: service gọi service

Flow ở trên cần một người dùng ngồi trước trình duyệt. Nhưng có những lời gọi không có người dùng nào cả. Ví dụ job đối soát cuối ngày (`reconciliation-job`) cần gọi `orders-api`. Trường hợp này dùng flow **Client Credentials**: service tự xác thực bằng thông tin của chính nó:

```
reconciliation-job ── POST /token  grant_type=client_credentials&client_id=recon&client_secret=***&scope=orders.read ──► AS
reconciliation-job ◄── access_token (sub = service account của client "recon")
reconciliation-job ── GET /api/orders  Authorization: Bearer ... ──► orders-api
```

Flow này không có refresh token: token hết hạn thì service chỉ việc xin token mới bằng chính client credentials của nó. Trong Spring, bạn dùng `spring-boot-starter-oauth2-client`, khai báo một registration với `authorization-grant-type: client_credentials`. `OAuth2AuthorizedClientManager` sẽ tự xin token, cache lại, xin lại khi hết hạn, và gắn token vào `RestClient` hoặc `WebClient`.

**Cấu hình đó trông như sau, và nó gồm hai khối: "tôi là client nào" (registration) và "xin token ở đâu" (provider).**

```yaml
spring:
  security:
    oauth2:
      client:
        registration:
          recon:                                         # tên registration, dùng lại trong code
            provider: keycloak
            client-id: recon
            client-secret: ${RECON_CLIENT_SECRET}        # lấy từ biến môi trường, không ghi vào git
            authorization-grant-type: client_credentials
            scope: orders.read
        provider:
          keycloak:
            issuer-uri: http://localhost:8080/realms/trading   # Spring tự tìm token endpoint qua discovery
```

Đọc từ trên xuống: khối `registration.recon` khai báo danh tính của job (`client-id`, `client-secret`), grant type, và scope nó xin; khối `provider.keycloak` chỉ cho Spring biết authorization server ở đâu, và từ `issuer-uri` Spring tự tìm ra endpoint `/token`. Trong code, bạn chỉ cần nói "gọi API này bằng token của registration `recon`"; mọi việc xin, cache, xin lại token do `OAuth2AuthorizedClientManager` lo, giống như `AddClientCredentialsTokenManagement` bên .NET.

#### Resource server trong Spring Boot

Phía API thì đơn giản hơn nhiều. Để biến một ứng dụng Spring Boot thành resource server tin token của Keycloak, bạn chỉ cần:

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: http://localhost:8080/realms/trading
          audiences: orders-api
```

Với chừng đó cấu hình, Spring tự làm bốn việc: gọi discovery của issuer để lấy `jwks_uri`; tạo một `JwtDecoder` dùng JWKS (có cache, tự tải lại khi gặp `kid` lạ); thêm validator kiểm `iss` và `aud`; và bật `BearerTokenAuthenticationFilter`. Toàn bộ chuỗi ở mục 1.2 chạy y hệt, chỉ khác ở chỗ khoá là khoá RSA lấy từ JWKS thay vì secret HS256 như trong module ví dụ.

### 8.3. Vì sao thiết kế như vậy — trade-off

**Vì sao tách authorization server khỏi resource server?** Để có đúng một chỗ giữ mật khẩu, MFA, chính sách đăng nhập và SSO giữa các ứng dụng; resource server chỉ cần public key để tin token. Cái giá là thêm một hệ thống phải vận hành, thêm một điểm phụ thuộc (JWKS, discovery), và độ phức tạp cấu hình (realm, client, scope, mapper).

**Vì sao dùng code + back-channel thay vì trả token qua trình duyệt?** Vì trình duyệt là môi trường không tin được: URL có thể lộ, extension có thể đọc. Code chỉ là một "phiếu hẹn", và muốn đổi phiếu lấy token thì phải đưa ra bằng chứng (verifier hoặc secret) qua kênh trực tiếp.

**Vì sao Password grant (Resource Owner Password Credentials) bị loại?** Vì trong flow này client nhận thẳng mật khẩu của người dùng, phá vỡ toàn bộ mục đích của uỷ quyền. Nó không hỗ trợ MFA hay SSO, và còn tập cho người dùng thói quen nhập mật khẩu vào bất cứ đâu. Nó bị loại khỏi OAuth 2.1 cùng với Implicit.

**Vì sao không gửi ID token tới API?** Vì `aud` của ID token là client, không phải API; ID token cũng không mang scope để phân quyền. Dùng nó gọi API nghĩa là bỏ qua việc kiểm `aud`. ID token dành cho client biết "ai vừa đăng nhập", còn access token mới dành cho API.

### 8.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: resource server không khởi động được trong môi trường mới.**
- *Triệu chứng:* app chết lúc khởi động, hoặc request đầu tiên lỗi 500 vì không gọi được `.../.well-known/openid-configuration`.
- *Nguyên nhân:* có hai khả năng. Một là `issuer-uri` trỏ tới một hostname mà container không phân giải được (ví dụ `localhost:8080` bên trong Docker). Hai là `iss` ghi trong token (`http://keycloak:8080/realms/trading`) khác chuỗi `issuer-uri` đã cấu hình (`http://localhost:8080/...`), nên mọi token đều bị từ chối với "The iss claim is not valid".
- *Sửa:* dùng đúng hostname mà token ghi trong `iss`. Nếu mạng nội bộ khác mạng công khai, cấu hình `jwk-set-uri` theo địa chỉ nội bộ và cấu hình validator `iss` riêng.

**Sự cố 2: lỗi "invalid_grant" khi đổi code.**
- *Triệu chứng:* đăng nhập lỗi ngẫu nhiên ở bước callback.
- *Nguyên nhân phổ biến:* code bị dùng hai lần (người dùng bấm back, hoặc SPA ở chế độ phát triển render hai lần và gọi `/token` hai lần); code hết hạn vì người dùng chần chừ; hoặc `redirect_uri` ở bước 6 khác bước 2 chỉ một ký tự (dấu `/` ở cuối).
- *Sửa:* đảm bảo mỗi code chỉ được đổi đúng một lần, và `redirect_uri` khớp chính xác với giá trị đã đăng ký.

**Sự cố 3: role trong Keycloak không có tác dụng.** Đã phân tích ở mục 5.4: role nằm ở claim `realm_access.roles`, nên cần một converter tuỳ chỉnh.

### 8.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: OAuth2 khác OIDC thế nào?**
Đáp: OAuth2 là framework **uỷ quyền**: nó cấp access token để client gọi API thay mặt người dùng. OIDC là lớp **xác thực** xây trên OAuth2: nó thêm ID token (một JWT nói về người dùng, có `aud` là client), scope `openid`, endpoint UserInfo và discovery. Muốn làm "đăng nhập bằng X" thì cần OIDC; chỉ cần "gọi API thay người dùng" thì OAuth2 là đủ.

**Hỏi: Vì sao Authorization Code cần bước đổi code lấy token?**
Đáp: Vì code đi qua trình duyệt nên có thể bị lộ. Để bù lại, code chỉ sống ngắn, chỉ dùng được một lần, và vô dụng nếu không kèm bằng chứng ở bước đổi (`code_verifier` hoặc `client_secret`). Token thì được trả qua kênh trực tiếp giữa client và authorization server, không bao giờ nằm trong URL.

**Hỏi: PKCE chống được gì, `state` chống được gì?**
Đáp: PKCE chống **đánh cắp code**: kẻ chặn được code không có `code_verifier` nên không đổi được token. `state` chống **CSRF ở bước redirect**: client chỉ chấp nhận callback mang đúng `state` mình đã sinh, nên kẻ tấn công không thể làm client của nạn nhân nhận một code thuộc tài khoản của kẻ tấn công. OIDC còn có thêm `nonce` gắn vào ID token để chống việc phát lại ID token cũ.

**Hỏi: Service gọi service dùng flow nào? Có refresh token không?**
Đáp: Dùng Client Credentials. Client tự xác thực bằng `client_id`/`client_secret` (hoặc bằng private key JWT, hoặc mTLS) để lấy access token với scope của chính nó. Không có refresh token, vì client luôn có sẵn credential để xin token mới. Spring hỗ trợ việc này qua `OAuth2AuthorizedClientManager`.

**Hỏi: Spring Boot app của bạn đóng vai trò nào?**
Đáp: Tuỳ ứng dụng. API là **resource server** (`spring-boot-starter-oauth2-resource-server`, cấu hình `issuer-uri`). Web app render phía server có đăng nhập người dùng là **client** (`spring-boot-starter-oauth2-client`, dùng `.oauth2Login()`). Một service gọi service khác bằng Client Credentials cũng là **client**. Còn nếu tự dựng authorization server thì dùng **Spring Authorization Server**.

**Hỏi: Gateway có nên đổi access token thành header `X-User-Id` cho service phía sau không?**
Đáp: Nên tránh. Nếu service phía sau tin một header thuần, thì ai vào được mạng nội bộ cũng giả mạo được header đó. Cách an toàn là gateway chuyển tiếp nguyên access token, và mỗi service tự kiểm như một resource server. Nếu cần một token có `aud` hẹp hơn cho service phía sau, dùng Token Exchange (RFC 8693).

### 8.6. Trả lời mẫu

**Bản 30 giây.** "OAuth2 là framework uỷ quyền: nó cấp access token có phạm vi để client gọi API thay người dùng mà không thấy mật khẩu. OIDC thêm ID token để client biết ai vừa đăng nhập. Người dùng qua trình duyệt hay mobile thì dùng Authorization Code kèm PKCE; service với service thì dùng Client Credentials; còn Implicit và Password đã bị loại. API Spring Boot của tôi là resource server, chỉ cần cấu hình `issuer-uri` và `audiences`."

**Bản 2 phút.** "Tôi đi qua Authorization Code + PKCE. Client sinh một `code_verifier` ngẫu nhiên, rồi gửi `code_challenge`, tức SHA-256 của verifier, lên `/authorize` cùng với `state`. Người dùng đăng nhập ngay tại authorization server, nên client không bao giờ thấy mật khẩu, và MFA, SSO được quản lý tập trung một chỗ.

AS redirect về với một code ngắn hạn, dùng một lần. Client kiểm `state` để chống CSRF ở bước redirect, rồi đổi code lấy token qua back-channel, kèm `code_verifier`. AS băm verifier và so với challenge, nên ai chặn được code trên trình duyệt, hay qua custom URL scheme trên mobile, cũng không đổi được token. Kết quả trả về là access token cho API, ID token cho client, và refresh token.

Service-to-service thì dùng Client Credentials, không có refresh token. Phía API, Spring Boot làm resource server: từ `issuer-uri` nó tự tìm JWKS, kiểm chữ ký, `iss`, `exp`, và tôi bật thêm `audiences`. Nếu dùng Keycloak thì cần thêm converter đọc `realm_access.roles` để role có tác dụng."

📖 Bản full: [Phần 8](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-8-oauth2--openid-connect)

---

## 9. CSRF: vì sao tấn công được và khi nào tắt an toàn

**Interviewer muốn kiểm tra gì.** Các câu hay gặp: "CSRF là gì?", "vì sao API JWT thường tắt CSRF?", "tắt CSRF có bao giờ nguy hiểm không?". Người hỏi muốn nghe bạn giải thích **cơ chế gốc** (trình duyệt tự đính cookie vào request), rồi từ đó suy ra **điều kiện** để tắt CSRF an toàn, thay vì thuộc lòng câu "REST thì tắt CSRF". Câu bẫy thường là: "lưu JWT trong cookie thì có cần CSRF không?".

### 9.1. Bài toán cụ thể

Trang web giao dịch dùng session cookie. Một trader đang đăng nhập `trade.example.com` ở một tab, rồi mở một trang tin tức chứng khoán `evil.example.net` ở tab khác. Trang tin tức này chứa đoạn HTML sau:

```html
<form action="https://trade.example.com/api/orders" method="POST">
  <input type="hidden" name="symbol" value="PENNY">
  <input type="hidden" name="quantity" value="100000">
</form>
<script>document.forms[0].submit()</script>
```

Kết quả: một lệnh mua 100.000 cổ phiếu rác được đặt dưới tên trader. Kẻ tấn công không đọc được cookie, cũng không biết mật khẩu; hắn chỉ cần **lừa trình duyệt của nạn nhân gửi request**. Đó là **CSRF** (Cross-Site Request Forgery, giả mạo request từ trang khác).

### 9.2. Bên trong hoạt động thế nào — đi từng bước

Để biết cách chặn, trước hết cần thấy cuộc tấn công thành công ở đâu.

**Cần nhớ:** gốc rễ là trình duyệt tự đính cookie; phòng bằng CSRF token (`CsrfFilter`, bật mặc định), `SameSite`, kiểm `Origin`; chỉ tắt khi credential không do trình duyệt tự gửi (Bearer trong header); SPA dùng cookie thì cấu hình `CookieCsrfTokenRepository`.

Bảng sau đi qua từng bước:

| Bước | Chuyện gì xảy ra | Vì sao |
|---|---|---|
| 1 | Trang `evil.example.net` tự submit form POST tới `trade.example.com` | HTML cho phép form gửi tới bất kỳ đâu. Đây không phải request do JavaScript gọi bằng `fetch`, nên CORS không chặn việc **gửi** |
| 2 | Trình duyệt tự đính cookie `SESSION=...` của `trade.example.com` | Cookie gắn với domain đích, nên được gửi kèm mọi request tới domain đó, bất kể request xuất phát từ trang nào (trừ khi thuộc tính `SameSite` ngăn lại) |
| 3 | Server thấy session hợp lệ, đặt lệnh | Server không phân biệt được request do người dùng chủ động bấm hay do trang khác kích hoạt |
| 4 | Response trả về tab `evil` | Kẻ tấn công không đọc được response (do Same-Origin Policy), nhưng hắn không cần đọc: lệnh đã được đặt |

Bước 2 là gốc rễ của mọi thứ: **trình duyệt tự đính credential**. Mọi cách phòng thủ bên dưới đều nhắm vào việc giúp server phân biệt request thật với request bị kích hoạt từ trang khác.

#### Cách phòng và cách Spring làm

**Có ba cách phòng CSRF, và chúng bổ sung cho nhau chứ không thay thế nhau:** (1) **CSRF token**, một giá trị bí mật mà trang khác không đọc được, bắt buộc kèm theo mọi request thay đổi trạng thái; (2) **thuộc tính `SameSite` của cookie**, để trình duyệt không gửi cookie trong request khởi phát từ site khác; (3) **kiểm header `Origin`/`Referer`** ở server. Spring Security làm sẵn cách 1; cách 2 là cấu hình cookie (Spring Boot: `server.servlet.session.cookie.same-site`); cách 3 bạn tự thêm nếu cần. Ba đoạn dưới đi qua từng cách theo đúng thứ tự đó.

**Cách thứ nhất, và chắc chắn nhất, là CSRF token** (còn gọi là synchronizer token). Server sinh một token ngẫu nhiên gắn với phiên của người dùng. Mọi request thay đổi trạng thái phải gửi kèm token đó, trong một field ẩn của form hoặc trong header `X-CSRF-TOKEN`/`X-XSRF-TOKEN`. Trang `evil` không đọc được token, vì **Same-Origin Policy** (SOP, quy tắc của trình duyệt cấm JavaScript của trang này đọc nội dung của trang khác) ngăn lại. Vì vậy request giả luôn thiếu token. **Spring Security bật cơ chế này mặc định**, thông qua `CsrfFilter`. Filter này có ba đặc điểm đáng nhớ:

1. **Chỉ những method có thể thay đổi trạng thái mới bị kiểm.** `GET`, `HEAD`, `TRACE`, `OPTIONS` đi qua không cần token. Spring giả định những method này chỉ đọc, nên quy tắc đi kèm là: **GET không bao giờ được thay đổi trạng thái**, nếu không thì CSRF có đường lách.
2. **Token được so bằng phép so sánh thời gian hằng**: luôn tốn cùng một khoảng thời gian dù hai chuỗi khác nhau ở ký tự đầu hay ký tự cuối. Nhờ vậy kẻ tấn công không đoán dần được token bằng cách đo thời gian phản hồi.
3. **Sai token thì trả 403 ngay tại filter**, không qua `ExceptionTranslationFilter` (đây là một đường tắt đã nhắc ở mục 4). Đó là lý do "POST bị 403 dù đủ quyền" khi bạn quên tắt CSRF hoặc quên gửi token.

> 📎 **Để tra mã nguồn (không cần thuộc):** danh sách method được bỏ qua nằm trong `requireCsrfProtectionMatcher`; so sánh thời gian hằng là `equalsConstantTime`; hai lỗi là `InvalidCsrfTokenException` / `MissingCsrfTokenException`; token nạp trì hoãn qua `DeferredCsrfToken`.

**Nếu muốn nhìn ba đặc điểm này trong mã nguồn:** phần để đối chiếu, không cần nhớ; mỗi đặc điểm có một comment tiếng Việt:

```java
// org.springframework.security.web.csrf.CsrfFilter#doFilterInternal (6.5.11, rút gọn)
DeferredCsrfToken deferredCsrfToken = this.tokenRepository.loadDeferredToken(request, response);
request.setAttribute(DeferredCsrfToken.class.getName(), deferredCsrfToken);
this.requestHandler.handle(request, response, deferredCsrfToken);
if (!this.requireCsrfProtectionMatcher.matches(request)) {   // GET, HEAD, TRACE, OPTIONS: bỏ qua
    filterChain.doFilter(request, response);
    return;
}
CsrfToken csrfToken = deferredCsrfToken.get();
String actualToken = this.requestHandler.resolveCsrfTokenValue(request, csrfToken);
if (!equalsConstantTime(csrfToken.getToken(), actualToken)) {   // so sánh thời gian hằng
    boolean missingToken = deferredCsrfToken.isGenerated();
    AccessDeniedException exception = (!missingToken) ? new InvalidCsrfTokenException(csrfToken, actualToken)
            : new MissingCsrfTokenException(actualToken);
    this.accessDeniedHandler.handle(request, response, exception);   // 403 ngay, không qua ExceptionTranslationFilter
    return;
}
filterChain.doFilter(request, response);
```

**Cách thứ hai là thuộc tính `SameSite` của cookie**, quyết định trình duyệt có gửi cookie trong request xuất phát từ site khác hay không. Với `Strict`, trình duyệt không gửi cookie trong mọi request khởi phát từ site khác. Với `Lax`, trình duyệt vẫn gửi khi người dùng bấm một link để chuyển trang (request GET ở cấp cao nhất), nhưng không gửi cho form POST từ site khác. Chrome coi cookie không khai báo `SameSite` là `Lax` từ năm 2020. Đây là lớp phòng thủ mạnh nhưng không đủ một mình, vì "site" được tính theo domain đăng ký: `evil.example.com` và `trade.example.com` được coi là **cùng site**, nên `SameSite` không chặn request giữa chúng.

**Cách thứ ba là kiểm header `Origin` hoặc `Referer`.** Request xuất phát từ trang khác mang header `Origin: https://evil.example.net`, nên server có thể từ chối những origin lạ.

#### Khi nào tắt an toàn

Quay lại gốc rễ: CSRF chỉ xảy ra được khi **trình duyệt tự đính credential**. Header `Authorization: Bearer ...` thì không bao giờ được trình duyệt tự thêm vào. Chỉ có JavaScript của chính ứng dụng (đọc token từ bộ nhớ của nó) mới thêm được header này, và JavaScript của trang `evil` thì không có token. Từ đó suy ra bảng sau:

| Cách xác thực | Trình duyệt tự gửi? | CSRF |
|---|---|---|
| Session cookie | Có | **Phải bật** |
| JWT trong cookie (kể cả `HttpOnly`) | Có | **Phải bật** (hoặc ít nhất `SameSite=Strict` + kiểm `Origin`) |
| JWT trong header `Authorization` | Không | Tắt được |
| Basic auth đã nhập qua hộp thoại trình duyệt | Có (trình duyệt nhớ và tự gửi) | Phải bật |
| Gọi từ mobile app, service khác (không phải trình duyệt) | Không có trình duyệt | Tắt được |

Quy tắc chung rút ra từ bảng: câu hỏi không phải là "có dùng JWT không", mà là "**credential có được trình duyệt tự gửi không**". Module ví dụ tắt CSRF vì nó chỉ nhận token qua header Bearer. Test `csrfDaTat_postBangBearerKhongCanCsrfToken` chứng minh POST không cần CSRF token, và comment trong `SecurityConfig` mô tả thí nghiệm ngược lại: bỏ dòng `csrf.disable()` thì POST `/auth/login` và `/api/orders` đều thành 403.

#### SPA dùng session cookie

**Trước hết cần biết Spring có hai nơi cất CSRF token phía server, và chọn nơi nào quyết định client lấy token bằng cách nào.** Bản mặc định cất token trong **session** (`HttpSessionCsrfTokenRepository`); trang HTML do server render (Thymeleaf, JSP) lấy token từ request attribute `_csrf` và in vào field ẩn của form. Bản thứ hai cất token trong một **cookie** (`CookieCsrfTokenRepository`), dành cho client không render HTML từ server.

Trường hợp khó hơn là một SPA dùng session cookie: cần CSRF, nhưng SPA không render form từ server nên không có chỗ đặt field ẩn. Cách làm là dùng bản thứ hai, để server đưa token vào một cookie mà JavaScript đọc được:

```java
http.csrf(csrf -> csrf
        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())   // cookie XSRF-TOKEN cho JS đọc
        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler()));            // tự viết theo docs Spring Security 6
```

Với cấu hình này, Spring ghi token vào cookie `XSRF-TOKEN` **không** có cờ `HttpOnly`, để JavaScript của SPA đọc được. SPA đọc cookie rồi gửi lại token qua header `X-XSRF-TOKEN`. Trang khác không đọc được cookie thuộc domain của bạn, nên không giả được header này.

> ⚠️ Spring Security 6 mặc định dùng một handler XOR: handler này "trộn" token với một giá trị ngẫu nhiên mỗi lần trả ra trang (để chống tấn công BREACH, một kiểu đoán dữ liệu bí mật qua kích thước response đã nén), và token được nạp trì hoãn. Hệ quả: nếu SPA đọc token thô từ cookie rồi gửi lên mà không cấu hình handler phù hợp, request sẽ bị **403**. Spring Security 6.5.11 chưa có cấu hình rút gọn cho SPA trong DSL `csrf(...)`; hãy làm theo mục "Single-Page Applications" trong tài liệu của đúng phiên bản bạn dùng.

> 📎 **Để tra mã nguồn (không cần thuộc):** handler XOR mặc định là `XorCsrfTokenRequestAttributeHandler`; DSL CSRF là `CsrfConfigurer`.

### 9.3. Vì sao thiết kế như vậy — trade-off

**Vì sao bật mặc định?** Vì Spring Security không biết bạn xác thực bằng gì. Nó chọn mặc định an toàn (bật), rồi để bạn tắt khi chứng minh được điều kiện ở trên. Cái giá: người mới viết API thường gặp một lỗi 403 khó hiểu ở request POST đầu tiên.

**Vì sao không chỉ dựa vào `SameSite`?** Vì ba lý do. Không phải trình duyệt nào cũng hỗ trợ đúng. "Cùng site" rộng hơn "cùng origin": một subdomain bị chiếm, hoặc một subdomain do bên thứ ba quản lý, vẫn được coi là cùng site. Và `Lax` vẫn cho GET điều hướng đi qua. Token là cơ chế chắc chắn, còn `SameSite` là lớp phòng thủ thêm.

**Vì sao CORS không thay được CSRF?** Vì CORS chỉ kiểm soát việc JavaScript **đọc** response; còn form HTML gửi request thì không cần qua CORS. Request CSRF đã gây tác dụng phụ trước khi CORS kịp có ý kiến. Riêng request JSON gửi từ `fetch` với `Content-Type: application/json` thì phải qua preflight (mục 10), nên một cấu hình CORS chặt cũng làm khó kiểu CSRF đó, nhưng nó không chặn được form và các request "đơn giản".

### 9.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: mọi POST trả 403 sau khi nâng cấp lên Spring Boot 3.**
- *Triệu chứng:* SPA (Angular hoặc React với axios) vẫn gửi `X-XSRF-TOKEN` như trước nhưng bị 403; log DEBUG có dòng `Invalid CSRF token found for ...`.
- *Nguyên nhân:* handler XOR mặc định của Spring Security 6 chờ nhận token đã được trộn, trong khi SPA gửi token thô đọc từ cookie.
- *Sửa:* cấu hình handler theo mục SPA của tài liệu (handler thử giải XOR trước, nếu không được thì so token thô lấy từ header).

**Sự cố 2: "tắt CSRF vì đã dùng JWT", rồi sau đó chuyển JWT vào cookie để chống XSS.**
- *Triệu chứng:* không có triệu chứng gì, cho tới khi pentest dựng được một form tự submit đặt lệnh thành công.
- *Nguyên nhân:* điều kiện để tắt CSRF không còn đúng nữa, vì credential giờ nằm trong cookie và được trình duyệt tự gửi.
- *Sửa:* bật lại CSRF với `CookieCsrfTokenRepository`, đặt cookie `SameSite=Strict`, kiểm `Origin`.
- *Phòng:* ghi rõ lý do tắt CSRF ngay trong file cấu hình (module ví dụ làm vậy), để người sau đổi cơ chế xác thực nhìn thấy.

### 9.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: Vì sao API dùng Bearer token tắt được CSRF?**
Đáp: Vì CSRF cần trình duyệt **tự động** đính credential vào request do trang khác kích hoạt. Trình duyệt tự gửi cookie, nhưng không bao giờ tự thêm header `Authorization`. Trang độc không có token, nên request giả của nó không xác thực được.

**Hỏi: JWT lưu trong cookie `HttpOnly` thì sao?**
Đáp: `HttpOnly` chỉ ngăn JavaScript **đọc** cookie, tức là chống XSS đánh cắp token. Nó không ngăn trình duyệt **gửi** cookie. Vậy là CSRF lại khả thi, và bạn phải bật CSRF token, hoặc tối thiểu dùng `SameSite=Strict` kèm kiểm `Origin`.

**Hỏi: `SameSite=Lax` có đủ chống CSRF không?**
Đáp: Nó chặn được form POST từ site khác, nhưng vẫn cho phép GET điều hướng ở cấp cao nhất, nên nếu có GET nào thay đổi trạng thái thì vẫn bị khai thác. Nó cũng không chặn request từ một subdomain cùng site. `Lax` là một lớp phòng thủ tốt, nhưng không thay được CSRF token với ứng dụng dùng cookie.

**Hỏi: Vì sao `evil` không đọc được CSRF token?**
Đáp: Vì token nằm trong HTML hoặc cookie thuộc origin của bạn, và Same-Origin Policy cấm JavaScript của origin khác đọc nội dung trang hay cookie của bạn. Kẻ tấn công gửi được request, nhưng không biết token để kèm theo.

**Hỏi: CSRF khác XSS thế nào?**
Đáp: CSRF lợi dụng việc trình duyệt tự gửi credential; kẻ tấn công không chạy được mã trên trang của bạn và cũng không đọc được response. XSS thì khác: kẻ tấn công chạy được JavaScript **ngay trên origin của bạn**. Khi đó mọi phòng thủ CSRF đều vô hiệu, vì mã độc đọc được token. Vì vậy chống XSS (escape output, Content-Security-Policy) là nền tảng của mọi thứ khác.

### 9.6. Trả lời mẫu

**Bản 30 giây.** "CSRF lợi dụng việc trình duyệt tự đính cookie khi một trang khác gửi request tới site của mình, nên server tưởng người dùng chủ động làm. Cách phòng là dùng CSRF token mà trang khác không đọc được, cộng thêm `SameSite` và kiểm `Origin`; Spring bật cơ chế này mặc định. Có thể tắt khi xác thực bằng header Bearer, vì trình duyệt không tự gửi header đó; còn nếu token hay session nằm trong cookie thì phải bật."

**Bản 2 phút.** "Gốc rễ của CSRF là trình duyệt tự đính cookie theo domain đích, bất kể request xuất phát từ trang nào. Một form tự submit trên trang độc có thể đặt lệnh dưới tên người dùng, dù kẻ tấn công không đọc được cookie hay response.

Spring Security bật `CsrfFilter` mặc định. Với method thay đổi trạng thái, filter so token trong request với token lưu phía server bằng phép so sánh thời gian hằng, sai thì trả 403 ngay tại filter. GET, HEAD, OPTIONS được bỏ qua, nên GET không bao giờ được thay đổi trạng thái.

Tôi chỉ tắt CSRF khi credential không do trình duyệt tự gửi, tức token nằm ở header `Authorization`. Nếu chuyển JWT vào cookie, kể cả cookie `HttpOnly`, thì phải bật lại. Với SPA dùng cookie, tôi dùng `CookieCsrfTokenRepository.withHttpOnlyFalse()` cùng một handler phù hợp, vì Spring Security 6 mặc định trộn token bằng XOR. `SameSite` là lớp phòng thủ thêm chứ không thay được token, vì nó không phân biệt các subdomain cùng site."

▶ Chạy thử: `mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=CorsAndCsrfTest`; xoá `csrf.disable()` trong [`SecurityConfig.java`](../08-spring-security/examples/src/main/java/com/tutorial/security/config/SecurityConfig.java) để thấy POST chuyển 403.

📖 Bản full: [Phần 9](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-9-csrf--cors) (mục 9.1)

---

## 10. CORS: preflight và vì sao phải cấu hình ở Security

**Interviewer muốn kiểm tra gì.** Các câu cơ bản: "CORS là gì?", "preflight là gì, khi nào xảy ra?". Câu thực chiến: "**`@CrossOrigin` đã đặt trên controller mà trình duyệt vẫn báo lỗi CORS, vì sao?**". Câu phân loại: "CORS có bảo vệ server không?". Người hiểu đúng sẽ nói CORS là cơ chế **nới lỏng** một quy tắc của trình duyệt, không phải một bức tường lửa bảo vệ server.

### 10.1. Bài toán cụ thể

SPA chạy ở `http://localhost:3000` (dev server), còn API chạy ở `http://localhost:8081`. Nút "Đặt lệnh" gọi:

```javascript
fetch("http://localhost:8081/api/orders", {
  method: "POST",
  headers: { "Authorization": "Bearer " + token, "Content-Type": "application/json" },
  body: JSON.stringify({ symbol: "FPT", quantity: 100 })
});
```

Console trình duyệt báo: "Access to fetch at ... has been blocked by CORS policy: Response to preflight request doesn't pass access control check". Bạn thêm `@CrossOrigin("http://localhost:3000")` vào controller, nhưng vẫn lỗi. Lý do nằm ở thứ tự filter đã học ở mục 1, và mục này sẽ đi qua từng bước để thấy rõ.

### 10.2. Bên trong hoạt động thế nào — đi từng bước

**Cần nhớ:** Origin và Same-Origin Policy, preflight `OPTIONS` (không mang token), `http.cors()` + bean `CorsConfigurationSource` để `CorsFilter` đứng trước xác thực (ba chỗ khai báo cấu hình: `@CrossOrigin`, `addCorsMappings`, bean; cả ba cần `http.cors()`), sáu header `Access-Control-Allow-*`, không dùng `*` kèm credentials; CORS không bảo vệ server.

Trước hết cần ba khái niệm:
- **Origin** là bộ ba scheme + host + port. `localhost:3000` và `localhost:8081` khác port, nên là hai origin khác nhau.
- **Same-Origin Policy** (SOP) là quy tắc của trình duyệt: JavaScript chạy ở origin này không được **đọc** response trả về từ origin khác.
- **CORS** (Cross-Origin Resource Sharing) là cách server nói với trình duyệt "tôi cho phép origin X đọc response của tôi", thông qua các header `Access-Control-Allow-*`.

**Khi nào trình duyệt gửi preflight?** Trình duyệt chia request cross-origin làm hai loại. Request "đơn giản" (GET, HEAD hoặc POST, chỉ có header thông thường, và `Content-Type` là kiểu form hoặc `text/plain`) được gửi thẳng. Request ở trên có header `Authorization` và `Content-Type: application/json`, nên **không đơn giản**. Với loại này, trình duyệt gửi trước một request **preflight** bằng method `OPTIONS` để hỏi server "tôi có được gửi request kiểu này không?", và chỉ gửi request thật nếu server đồng ý. Điểm quan trọng: preflight **không mang theo header `Authorization`**.

Giờ hãy theo preflight đi qua chain khi cấu hình chỉ có `@CrossOrigin` (cấu hình sai):

| Bước | Request | Trạm | Kết quả |
|---|---|---|---|
| 1 | `OPTIONS /api/orders`, `Origin: http://localhost:3000`, `Access-Control-Request-Method: POST`, `Access-Control-Request-Headers: authorization, content-type` | Trình duyệt tự gửi, **không kèm `Authorization`** | |
| 2 | | `FilterChainProxy` → chain `api`; không có `CorsFilter` trong chain | Cho qua |
| 3 | | `BearerTokenAuthenticationFilter`: không có token | Cho qua |
| 4 | | `AnonymousAuthenticationFilter` | Anonymous |
| 5 | | `AuthorizationFilter`: `/api/orders` cần authenticated | Từ chối |
| 6 | | `ExceptionTranslationFilter`: anonymous → entry point | **401**, không có header `Access-Control-Allow-Origin` |
| 7 | | Trình duyệt: preflight không thành công, thiếu header CORS | Báo "lỗi CORS", **không gửi POST thật** |

Vấn đề nằm ở chỗ `@CrossOrigin` được xử lý bởi Spring MVC, tức là **sau** `DispatcherServlet`. Nhưng preflight đã chết ở bước 6, trong chain bảo mật, chưa bao giờ tới được MVC. Tệ hơn, thông báo "lỗi CORS" trên console che mất nguyên nhân thật là 401, khiến bạn đi tìm lỗi sai chỗ.

So sánh với cấu hình đúng, dùng `http.cors(Customizer.withDefaults())` cộng một bean `CorsConfigurationSource` (như module ví dụ):

| Bước | Trạm | Kết quả |
|---|---|---|
| 1 | Preflight như trên | |
| 2 | `CorsFilter` (vị trí 5/14, **trước** mọi filter xác thực) đọc cấu hình cho `/**`: origin `http://localhost:3000` được phép, method POST được phép, header `Authorization`, `Content-Type` được phép | Ghi `Access-Control-Allow-Origin: http://localhost:3000`, `Access-Control-Allow-Methods`, `Access-Control-Allow-Headers`, `Access-Control-Max-Age: 3600` |
| 3 | `CorsFilter` thấy đây là preflight | **Dừng chain**, trả 200 (không đi tiếp tới xác thực) |
| 4 | Trình duyệt | Cache kết quả 3600 giây, gửi POST thật có `Authorization` |
| 5 | POST thật đi qua `CorsFilter` (thêm `Access-Control-Allow-Origin`), rồi xác thực, phân quyền như bình thường | 201, JavaScript đọc được response |

Khác biệt nằm ở bước 2 và 3: `CorsFilter` đứng trước các filter xác thực, trả lời preflight và dừng chain luôn, nên preflight không bao giờ chạm tới `AuthorizationFilter`. Cụ thể, `CorsFilter` (thuộc Spring Web) phân ba trường hợp:

- **Origin không được phép** (ví dụ `https://evil.example.com`): ghi 403 với body `Invalid CORS request` rồi dừng chain. Test `preflight_tuOriginLa_403` khẳng định điều này.
- **Preflight hợp lệ** (method `OPTIONS`, có `Origin` và `Access-Control-Request-Method`): ghi các header CORS rồi **vẫn dừng chain**. Response là 200 kèm header CORS. Test `preflight_tuOriginDuocPhep_200` khẳng định 200 kèm `Access-Control-Allow-Origin: http://localhost:3000` và `Access-Control-Max-Age: 3600`, dù request không có token.
- **Request thật hợp lệ**: không phải preflight, nên ghi header CORS rồi đi tiếp xuống chain, qua xác thực và phân quyền như thường.

> 📎 **Để tra mã nguồn (không cần thuộc):** xử lý header ở `DefaultCorsProcessor.processRequest` (từ chối bằng `rejectRequest`); nhận diện preflight bằng `CorsUtils.isPreFlightRequest`.

**Nếu muốn nhìn ba trường hợp này trong mã nguồn:** phần để đối chiếu, không cần nhớ; dòng `return` có comment tiếng Việt là chỗ "dừng ở đây":

```java
// org.springframework.web.filter.CorsFilter#doFilterInternal (Spring Framework 6.2.19)
CorsConfiguration corsConfiguration = this.configSource.getCorsConfiguration(request);
boolean isValid = this.processor.processRequest(corsConfiguration, request, response);
if (!isValid || CorsUtils.isPreFlightRequest(request)) {
    return;                        // origin không hợp lệ (403 "Invalid CORS request") HOẶC preflight: dừng ở đây
}
filterChain.doFilter(request, response);

// org.springframework.web.cors.CorsUtils#isPreFlightRequest
return (HttpMethod.OPTIONS.matches(request.getMethod()) &&
        request.getHeader(HttpHeaders.ORIGIN) != null &&
        request.getHeader(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD) != null);
```

Cấu hình của module ví dụ trông như sau:

```java
@Bean
CorsConfigurationSource corsConfigurationSource() {
    CorsConfiguration cfg = new CorsConfiguration();
    cfg.setAllowedOrigins(List.of("http://localhost:3000"));  // liệt kê chính xác; KHÔNG "*" kèm credentials
    cfg.setAllowedMethods(List.of("GET", "POST", "DELETE", "OPTIONS"));
    cfg.setAllowedHeaders(List.of("Authorization", "Content-Type"));
    cfg.setMaxAge(3600L);                                       // trình duyệt cache preflight 1 giờ
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/**", cfg);
    return source;
}
```

Khi bạn gọi `http.cors(Customizer.withDefaults())`, Spring Security tìm bean `CorsConfigurationSource` này và đặt `CorsFilter` vào chain ở đúng vị trí định sẵn, tức trước `CsrfFilter` và trước các filter xác thực.

**Đoạn cấu hình trên điều khiển đúng sáu header CORS mà server có thể trả về; biết tên sáu header này giúp bạn đọc được tab Network khi debug.** Ba header đầu chỉ xuất hiện trong response của preflight; `Allow-Origin` và `Allow-Credentials` xuất hiện ở cả preflight lẫn request thật; `Expose-Headers` thì Spring ghi ở cả hai, nhưng trình duyệt chỉ dùng nó cho response của request thật:

| Header trả về | Setter tương ứng | Ý nghĩa |
|---|---|---|
| `Access-Control-Allow-Methods` | `setAllowedMethods` | Các method được phép (chỉ có trong response preflight) |
| `Access-Control-Allow-Headers` | `setAllowedHeaders` | Các header client được gửi, ví dụ `Authorization` (chỉ có trong preflight) |
| `Access-Control-Max-Age` | `setMaxAge` | Trình duyệt được cache kết quả preflight bao lâu (giây) |
| `Access-Control-Allow-Origin` | `setAllowedOrigins` / `setAllowedOriginPatterns` | Origin nào được đọc response |
| `Access-Control-Allow-Credentials` | `setAllowCredentials(true)` | Có cho gửi kèm cookie và đọc response kèm cookie không |
| `Access-Control-Expose-Headers` | `setExposedHeaders` | Header nào của response mà JavaScript được đọc (mặc định JS chỉ đọc được vài header cơ bản, ví dụ không đọc được `Location` hay `X-Total-Count`) |

**Trong ứng dụng Spring Boot có Spring Security, có ba chỗ khai báo cấu hình CORS, và chỉ cần nhớ một quy tắc: dù khai báo ở đâu, phải bật `http.cors()` thì preflight mới được trả lời trước khi bị chặn.**

1. **`@CrossOrigin` trên controller hoặc method**: tiện cho một vài endpoint, nhưng cấu hình rải rác.

   ```java
   @CrossOrigin(origins = "http://localhost:3000")
   @RestController class OrderController { ... }
   ```

2. **`WebMvcConfigurer.addCorsMappings`**: cấu hình tập trung ở tầng Spring MVC.

   ```java
   @Configuration
   class WebConfig implements WebMvcConfigurer {
       @Override public void addCorsMappings(CorsRegistry registry) {
           registry.addMapping("/api/**").allowedOrigins("http://localhost:3000").allowedMethods("GET", "POST");
       }
   }
   ```

3. **Bean `CorsConfigurationSource`** (cách của module ví dụ, đoạn code ở trên): cấu hình tập trung mà Spring Security đọc trực tiếp.

**Chi tiết hay bị hiểu sai: cách 1 và cách 2 không "hỏng" khi có Spring Security, chúng chỉ hỏng khi thiếu `http.cors()`.** Khi bạn bật `http.cors(Customizer.withDefaults())`, Spring Security tìm cấu hình theo thứ tự: nếu có bean `CorsConfigurationSource` (tên `corsConfigurationSource`) thì dùng nó; nếu không có, và ứng dụng có Spring MVC, nó **hỏi lại Spring MVC** xem endpoint đích có cấu hình CORS nào không, tức là đọc được cả `@CrossOrigin` lẫn `addCorsMappings`. Vì vậy câu trả lời chính xác cho tình huống ở 10.1 là: lỗi không nằm ở `@CrossOrigin`, mà ở chỗ chain bảo mật **không có** `CorsFilter`; thêm `http.cors(Customizer.withDefaults())` là `@CrossOrigin` có tác dụng ngay. Dù vậy, cách 3 vẫn được khuyên dùng vì mọi quy tắc nằm một chỗ và không phụ thuộc vào việc tra ngược endpoint của MVC.

> 📎 **Để tra mã nguồn (không cần thuộc):** thứ tự tìm cấu hình nằm ở `CorsConfigurer#getCorsFilter`: `configurationSource(...)` truyền tường minh → bean tên `corsFilter` → bean tên `corsConfigurationSource` → nếu có Spring MVC thì dùng `HandlerMappingIntrospector` (đọc cấu hình CORS của handler mapping); không có gì thì báo lỗi lúc khởi động.

### 10.3. Vì sao thiết kế như vậy — trade-off

**Vì sao trình duyệt cần SOP?** Hãy tưởng tượng không có SOP. JavaScript trên trang `evil` gọi `fetch("https://bank.com/balance", {credentials: "include"})`, trình duyệt gửi kèm cookie của bạn, và trang độc đọc được số dư tài khoản của bạn. SOP sinh ra để bảo vệ **người dùng**, không phải server. CORS là lối thoát có kiểm soát, để các ứng dụng hợp pháp chạy khác origin vẫn làm việc được với nhau.

**Vì sao CORS không phải cơ chế bảo vệ server?** Vì server vẫn nhận và xử lý request như bình thường; chỉ có trình duyệt quyết định có cho JavaScript đọc response hay không. curl, Postman, hay script của kẻ tấn công thì không quan tâm gì tới CORS. Phân quyền vẫn phải làm ở server.

**Vì sao cần preflight?** Trước khi CORS ra đời, một trang chỉ gửi được sang origin khác những request "đơn giản" kiểu form HTML. Các server đời cũ được viết với giả định đó, ví dụ giả định rằng request `DELETE` hay request có header tuỳ chỉnh chắc chắn đến từ chính ứng dụng của mình. Preflight bảo đảm những request **kiểu mới** (PUT, DELETE, header tuỳ chỉnh, JSON) chỉ được gửi khi server đã đồng ý trước, để không phá vỡ giả định của server cũ. Cái giá là thêm một vòng request; `Max-Age` giảm chi phí này bằng cách cho trình duyệt cache kết quả.

**Vì sao phải cấu hình ở Security chứ không ở MVC?** Vì preflight không mang credential và bị chain bảo mật chặn trước khi tới MVC. `CorsFilter` nằm trong chain, đứng trước xác thực, và trả lời preflight ngay. Cấu hình ở một chỗ (`CorsConfigurationSource`) còn tránh được việc lệch nhau giữa nhiều `@CrossOrigin` rải rác khắp các controller.

### 10.4. Khi chạy thật (production): lỗi hay gặp, triệu chứng, cách phát hiện, cách sửa

**Sự cố 1: "lỗi CORS" thực chất là 401 hoặc 500.**
- *Triệu chứng:* console trình duyệt báo lỗi CORS.
- *Chẩn đoán:* mở tab Network và xem **mã trạng thái thật** của preflight hoặc của request. Hoặc tái hiện bằng `curl -i -X OPTIONS localhost:8081/api/orders -H 'Origin: http://localhost:3000' -H 'Access-Control-Request-Method: POST'` (lệnh có trong README ví dụ). Nguyên tắc cần nhớ: mọi response lỗi không có header CORS đều hiện lên console thành "lỗi CORS".
- *Sửa:* bật `http.cors`, và đảm bảo response lỗi (401, 500) cũng đi qua `CorsFilter`. Vì `CorsFilter` đứng gần đầu chain nên mặc định đã như vậy.

**Sự cố 2: `allowedOrigins("*")` kèm `allowCredentials(true)`.**
- *Triệu chứng:* ứng dụng báo lỗi khi xử lý request đầu tiên ("When allowCredentials is true, allowedOrigins cannot contain the special value \"*\""), hoặc trình duyệt từ chối response.
- *Sửa:* liệt kê origin cụ thể, hoặc dùng `setAllowedOriginPatterns(List.of("https://*.example.com"))` với phạm vi có kiểm soát.

**Sự cố 3: "sửa nhanh" bằng cách phản chiếu header `Origin`.**
- *Triệu chứng:* không có triệu chứng nào, cho tới khi pentest báo rằng mọi trang web đều đọc được dữ liệu người dùng.
- *Nguyên nhân:* một filter tự viết đọc `Origin` của request rồi trả lại y nguyên trong `Access-Control-Allow-Origin`, kèm `Allow-Credentials: true`. Làm vậy tương đương mở cửa cho mọi origin, kể cả trang độc.
- *Sửa:* dùng danh sách origin được phép (whitelist).

### 10.5. Chuỗi follow-up interviewer hay hỏi tiếp

**Hỏi: CORS là gì, có bảo vệ server không?**
Đáp: CORS là cơ chế để server cho phép JavaScript từ origin khác **đọc** response, tức là nới lỏng Same-Origin Policy của trình duyệt. Nó không bảo vệ server: request vẫn tới server và vẫn được xử lý, còn các công cụ ngoài trình duyệt hoàn toàn không bị ảnh hưởng.

**Hỏi: Khi nào trình duyệt gửi preflight?**
Đáp: Khi request không "đơn giản": method nằm ngoài GET/HEAD/POST, có header tuỳ chỉnh như `Authorization`, hoặc `Content-Type` nằm ngoài ba kiểu `application/x-www-form-urlencoded`, `multipart/form-data`, `text/plain` (ví dụ `application/json`). Preflight là một request `OPTIONS` mang các header `Origin`, `Access-Control-Request-Method`, `Access-Control-Request-Headers`, và không mang credential.

**Hỏi: Vì sao `@CrossOrigin` vẫn lỗi khi có Spring Security?**
Đáp: Vì preflight không có token, đi vào chain bảo mật trước khi tới MVC, bị `AuthorizationFilter` từ chối, và `ExceptionTranslationFilter` trả 401 không kèm header CORS. Trình duyệt thấy thiếu header nên báo lỗi CORS. Cách sửa là bật `http.cors()` để `CorsFilter` đứng trước các filter xác thực, trả lời preflight và dừng chain ngay tại đó.

**Hỏi: Vì sao không dùng `*` với credentials?**
Đáp: Đặc tả CORS cấm tổ hợp này (trình duyệt từ chối, Spring cũng báo lỗi), vì nó có nghĩa là "mọi trang web đều đọc được dữ liệu kèm cookie của người dùng". Cần nhiều origin thì liệt kê ra, hoặc dùng `allowedOriginPatterns`; tuyệt đối không phản chiếu `Origin`.

**Hỏi: CORS khác CSRF thế nào?**
Đáp: CORS là cơ chế trình duyệt kiểm soát việc **đọc** response cross-origin; CSRF là kiểu tấn công lợi dụng việc **gửi** request kèm cookie. Form HTML gửi request mà không cần qua CORS, nên một cấu hình CORS chặt không thay được việc chống CSRF.

### 10.6. Trả lời mẫu

**Bản 30 giây.** "CORS là cơ chế trình duyệt nới lỏng Same-Origin Policy, để JavaScript từ origin khác đọc được response; nó không bảo vệ server. Request không đơn giản, như có `Authorization` hay JSON, sẽ có preflight `OPTIONS` đi trước và preflight không mang token. Vì preflight đi qua Spring Security trước khi tới MVC, nếu chỉ dùng `@CrossOrigin` thì nó bị 401. Phải bật `http.cors()` để `CorsFilter` trả lời preflight trước các filter xác thực, và không dùng `*` kèm credentials."

**Bản 2 phút.** "Same-Origin Policy chặn JavaScript đọc response của origin khác để bảo vệ người dùng; CORS là cách server cho phép điều đó một cách có kiểm soát, qua các header `Access-Control-Allow-*`. Với request có `Authorization` hoặc `Content-Type: application/json`, trình duyệt gửi trước một preflight `OPTIONS` không kèm credential.

Nếu chỉ dùng `@CrossOrigin`, preflight đi vào chain Spring Security, không có token nên thành anonymous, `AuthorizationFilter` từ chối, và `ExceptionTranslationFilter` trả 401 không có header CORS. Trình duyệt báo lỗi CORS, che mất lỗi 401 thật.

Khi bật `http.cors()`, `CorsFilter` nằm ở vị trí trước CSRF và các filter xác thực. Mã của nó trả về ngay khi request là preflight hoặc khi origin không hợp lệ, nên preflight hợp lệ nhận 200 kèm header CORS, còn origin lạ nhận 403. Tôi liệt kê origin chính xác, đặt `Max-Age` để trình duyệt cache preflight, không dùng `*` với credentials và không phản chiếu `Origin`. Và tôi luôn nhớ CORS không thay được chống CSRF, vì form HTML gửi request mà không cần qua CORS."

▶ Chạy thử: `mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=CorsAndCsrfTest` (preflight từ origin được phép trả 200 không cần token, origin lạ 403).

📖 Bản full: [Phần 9](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-9-csrf--cors) (mục 9.2)

---

## Các câu hỏi nhanh

**1. `WebSecurityConfigurerAdapter` còn dùng được không? Spring Security 6 đổi gì?**
Không còn dùng được. Lớp này bị đánh dấu deprecated từ 5.7 và bị xoá hẳn ở 6.0 (tức Spring Boot 3). Cách mới là khai báo một bean `SecurityFilterChain` và cấu hình bằng lambda DSL. Những thay đổi tên cần nhớ khi chuyển code cũ:
- `authorizeRequests` thành `authorizeHttpRequests`.
- `antMatchers`/`mvcMatchers` thành `requestMatchers`.
- `@EnableGlobalMethodSecurity` thành `@EnableMethodSecurity` (bật `prePostEnabled` mặc định).
- Package `javax.servlet` thành `jakarta.servlet`.

Ngoài ra, kiểu viết nối chuỗi bằng `.and()` không dùng lambda đã bị deprecated từ 6.1.

**2. `permitAll()` khác `web.ignoring()` thế nào?**
`permitAll()` vẫn cho request đi qua toàn bộ chain: vẫn có header bảo mật, vẫn qua firewall, `SecurityContext` vẫn có user anonymous; chỉ là quy tắc phân quyền cho request đi qua. Còn `web.ignoring()` (cấu hình qua `WebSecurityCustomizer`) loại request ra khỏi Spring Security hoàn toàn: không header bảo mật, không có context. Vì vậy chỉ nên dùng `ignoring` cho tài nguyên tĩnh thuần tuý; endpoint động thì dùng `permitAll()`. Spring Security 6 còn in cảnh báo mỗi khi bạn `ignoring` một đường dẫn.

**3. Vì sao filter tự viết không nên đánh `@Component`?**
Vì Spring Boot tự đăng ký mọi bean có kiểu `Filter` với Tomcat. Nếu bạn còn thêm nó vào chain bằng `addFilterBefore`, filter sẽ chạy hai lần: một lần ở cấp Tomcat (bên ngoài Spring Security) và một lần trong chain. Hãy tạo filter bằng `new` trong cấu hình, hoặc tắt việc đăng ký với Tomcat bằng `FilterRegistrationBean#setEnabled(false)`. Nên kế thừa `OncePerRequestFilter` để filter không chạy lặp lại khi request bị forward.

**4. `@Secured`, `@RolesAllowed`, `@PreAuthorize` khác nhau thế nào?**
`@PreAuthorize` và `@PostAuthorize` hỗ trợ biểu thức SpEL (đọc tham số, `returnObject`, gọi bean), và được bật mặc định khi dùng `@EnableMethodSecurity`. `@Secured` (của Spring) và `@RolesAllowed` (chuẩn JSR-250) chỉ liệt kê được danh sách role hoặc authority, và phải bật riêng bằng `securedEnabled = true` hoặc `jsr250Enabled = true`. Dự án mới nên dùng `@PreAuthorize` cho nhất quán.

**5. `@WithMockUser` và post-processor `jwt()` dùng khi nào?**
`@WithMockUser` đặt sẵn một `UsernamePasswordAuthenticationToken` vào SecurityContext. Nó hợp với test gọi thẳng service, hoặc test MockMvc không quan tâm user được xác thực bằng cách nào. Post-processor `jwt()` của `spring-security-test` tạo một `JwtAuthenticationToken` với claim và authority tuỳ chọn, bỏ qua bước giải mã token; nó hợp với test phân quyền của resource server. Còn nếu muốn kiểm cả bước verify (token bị sửa chữ ký, token hết hạn), hãy gọi bằng token thật như `LoginAndJwtFlowTest`.

**6. Remember-me là gì, vì sao `ExceptionTranslationFilter` coi nó như anonymous?**
Remember-me là tính năng tự đăng nhập lại bằng một cookie sống dài khi session đã hết. Kiểu đăng nhập này yếu hơn đăng nhập đầy đủ, vì cookie có thể bị đánh cắp. Vì vậy, với quy tắc `fullyAuthenticated()` hoặc thao tác nhạy cảm, Spring buộc người dùng nhập lại mật khẩu: khi người đăng nhập bằng remember-me bị `AccessDeniedException`, lỗi được chuyển sang entry point (yêu cầu đăng nhập lại) thay vì trả 403.

**7. Session fixation là gì, Spring chống thế nào?**
Đây là kiểu tấn công trong đó kẻ tấn công cài sẵn một session ID cho nạn nhân (qua link hoặc cookie), chờ nạn nhân đăng nhập bằng session đó, rồi dùng chính ID ấy để vào tài khoản. Spring Security chống bằng cách mặc định **đổi session ID khi đăng nhập thành công** (gọi `HttpServletRequest.changeSessionId()`), nên ID cũ mà kẻ tấn công biết trở nên vô dụng. Log TRACE của module ví dụ có dòng "Preparing session with ChangeSessionIdAuthenticationStrategy" (tên strategy này nói thêm được thì là điểm cộng).

Hành vi này chỉnh được qua `http.sessionManagement(s -> s.sessionFixation(f -> f.xxx()))`, với bốn lựa chọn: `changeSessionId()` (mặc định, giữ nguyên dữ liệu session, chỉ đổi ID), `migrateSession()` (tạo session mới và chép dữ liệu cũ sang), `newSession()` (tạo session mới, không chép dữ liệu ứng dụng, chỉ giữ các thuộc tính của chính Spring Security), và `none()` (không làm gì, tức là để ngỏ lỗ hổng; không nên dùng).

**8. `HeaderWriterFilter` thêm những header nào?**
Mặc định nó thêm:
- `X-Content-Type-Options: nosniff`: cấm trình duyệt tự đoán kiểu nội dung.
- `X-Frame-Options: DENY`: cấm nhúng trang vào iframe, chống clickjacking.
- `Cache-Control: no-cache, no-store, max-age=0, must-revalidate` cùng `Pragma`, `Expires`: không cache response.
- `X-XSS-Protection: 0`.
- `Strict-Transport-Security`, chỉ khi request đi qua HTTPS.

Content-Security-Policy không được bật mặc định; bạn phải tự cấu hình qua `http.headers(h -> h.contentSecurityPolicy(...))`.

**9. Spring Security chống SQL injection không?**
Không trực tiếp. SQL injection được chống bằng truy vấn tham số hoá: `PreparedStatement`, tham số đặt tên trong JPA/JPQL, query sinh từ tên method của Spring Data. Chỗ nguy hiểm thật sự là nối chuỗi vào JPQL hoặc SQL native, và tên cột động trong `ORDER BY` (phải kiểm theo danh sách cho phép). Spring Security chỉ lo xác thực, phân quyền và các tấn công ở tầng HTTP.

**10. Rate limit đăng nhập đặt ở đâu?**
Ở gateway, hoặc ở một filter riêng đứng trước endpoint login, giới hạn theo IP và theo username (giới hạn theo username chống được credential stuffing đến từ nhiều IP). Spring Security không có sẵn rate limit; thường dùng Bucket4j, `RateLimiter` của Resilience4j, hoặc tính năng của API gateway. Có thể kết hợp khoá tạm tài khoản sau N lần sai, nhưng cẩn thận để kẻ tấn công không lợi dụng cơ chế này để cố tình khoá tài khoản của người khác.

**11. Spring có hỗ trợ kiểm tra mật khẩu đã bị lộ trong các vụ rò rỉ công khai không?**
Có, từ Spring Security 6.3, qua interface `CompromisedPasswordChecker`. Implementation có sẵn là `HaveIBeenPwnedRestApiPasswordChecker`, dùng kỹ thuật k-anonymity: nó chỉ gửi 5 ký tự đầu của hash SHA-1 lên dịch vụ, nên dịch vụ không biết mật khẩu thật. `DaoAuthenticationProvider` gọi checker này khi đăng nhập thành công và ném `CompromisedPasswordException` nếu mật khẩu nằm trong danh sách đã lộ. Bạn cũng nên kiểm khi người dùng đặt mật khẩu mới.

**12. Multi-tenant: một resource server nhận token từ nhiều issuer được không?**
Được, bằng `JwtIssuerAuthenticationManagerResolver` với danh sách issuer tin cậy. Nó đọc `iss` trong token (lúc này chưa verify), chọn `AuthenticationManager` tương ứng với issuer đó, rồi mới verify bằng JWKS của đúng issuer ấy. Danh sách issuer phải là danh sách cho phép cố định; không bao giờ được tin bất kỳ `iss` nào mà token tự khai.

**13. Lưu access token ở `localStorage` có sao không?**
Không dính CSRF, nhưng bất kỳ lỗ hổng XSS nào cũng đọc được token và mang đi dùng ở nơi khác cho tới khi nó hết hạn. Giữ token trong bộ nhớ (một biến JavaScript) thì khó lấy hơn, nhưng mất khi tải lại trang. Phương án an toàn nhất cho SPA là BFF: trình duyệt chỉ giữ một session cookie `HttpOnly; Secure; SameSite`, còn token nằm ở server. Dù chọn cách nào, XSS vẫn là gốc rễ, nên CSP và escape output là bắt buộc.

---

## Tự kiểm tra

Đọc từng câu, tự nói thành tiếng trong 1–2 phút, rồi mở mục tương ứng để đối chiếu.

1. Vì sao cần `DelegatingFilterProxy` khi đã có `FilterChainProxy`? → [mục 1](#1-kiến-trúc-filter-một-request-jwt-đi-qua-từng-trạm)
2. Có ba `SecurityFilterChain`, một request chạy qua mấy chain, chain nào? → [mục 1](#1-kiến-trúc-filter-một-request-jwt-đi-qua-từng-trạm)
3. Kể thứ tự các filter chính và lý do của thứ tự đó. → [mục 1](#1-kiến-trúc-filter-một-request-jwt-đi-qua-từng-trạm)
4. Đi qua từng trạm của một `POST /api/orders` có Bearer JWT, từ Tomcat tới 403. → [mục 1](#1-kiến-trúc-filter-một-request-jwt-đi-qua-từng-trạm)
5. Vì sao đăng nhập sai username và sai mật khẩu phải tốn cùng một khoảng thời gian, Spring làm thế nào? → [mục 2](#2-luồng-xác-thực-usernamepassword-và-lưu-mật-khẩu)
6. Giải phẫu chuỗi `$2a$10$...` và giải thích cách chọn cost BCrypt. → [mục 2](#2-luồng-xác-thực-usernamepassword-và-lưu-mật-khẩu)
7. Vì sao `@Async` thấy SecurityContext null, và vì sao `MODE_INHERITABLETHREADLOCAL` còn tệ hơn? → [mục 3](#3-securitycontextholder-threadlocal-và-async)
8. Ai xoá SecurityContext sau request, và chuyện gì xảy ra nếu không xoá? → [mục 3](#3-securitycontextholder-threadlocal-và-async)
9. Vẽ cây quyết định 401/403 của `ExceptionTranslationFilter`, kể cả nhánh anonymous. → [mục 4](#4-401-hay-403-exceptiontranslationfilter-và-các-đường-tắt)
10. Kể ba chỗ sinh 401/403 không đi qua `ExceptionTranslationFilter`. Không tải được JWKS thì client nhận mã gì? → [mục 4](#4-401-hay-403-exceptiontranslationfilter-và-các-đường-tắt)
11. Vì sao `@ExceptionHandler(Exception.class)` biến 403 thành 500? Sửa thế nào? → [mục 4](#4-401-hay-403-exceptiontranslationfilter-và-các-đường-tắt)
12. `hasRole("ROLE_ADMIN")` ở DSL URL và trong `@PreAuthorize` hành xử khác nhau thế nào? → [mục 5](#5-phân-quyền-url-method-security-role_-và-idor)
13. Giải thích self-invocation với `@PreAuthorize` và hai cách sửa. → [mục 5](#5-phân-quyền-url-method-security-role_-và-idor)
14. IDOR là gì, vì sao role không chống được, và vì sao không đặt `@PostAuthorize` lên method ghi dữ liệu? → [mục 5](#5-phân-quyền-url-method-security-role_-và-idor)
15. Verify JWT phải kiểm những gì? Spring kiểm sẵn cái nào, cái nào phải tự bật? → [mục 6](#6-jwt-cấu-trúc-chữ-ký-các-kiểu-tấn-công)
16. Giải thích algorithm confusion từng bước và chỗ Spring chặn nó. → [mục 6](#6-jwt-cấu-trúc-chữ-ký-các-kiểu-tấn-công)
17. Đi qua timeline refresh token rotation khi token bị đánh cắp; vì sao thu hồi cả họ? → [mục 7](#7-session-hay-jwt-refresh-token-rotation-và-thu-hồi)
18. So sánh năm cách thu hồi JWT theo độ trễ và chi phí. → [mục 7](#7-session-hay-jwt-refresh-token-rotation-và-thu-hồi)
19. Đi qua Authorization Code + PKCE từng bước; `state` và `code_verifier` mỗi cái chống gì? → [mục 8](#8-oauth2-và-openid-connect-authorization-code--pkce-client-credentials)
20. Khi nào tắt CSRF an toàn? JWT trong cookie `HttpOnly` thì sao? → [mục 9](#9-csrf-vì-sao-tấn-công-được-và-khi-nào-tắt-an-toàn)
21. Vì sao `@CrossOrigin` vẫn lỗi khi có Spring Security, và `CorsFilter` xử lý preflight thế nào? → [mục 10](#10-cors-preflight-và-vì-sao-phải-cấu-hình-ở-security)
22. Kể sáu cách xác thực hay dùng trong Spring Security, mỗi cách credential nằm ở đâu; và các PasswordEncoder có sẵn. → [mục 2](#2-luồng-xác-thực-usernamepassword-và-lưu-mật-khẩu)
23. Ba mode của `SecurityContextHolder` và bốn cách lấy user hiện tại trong code. → [mục 3](#3-securitycontextholder-threadlocal-và-async)
24. Ba lớp phân quyền, và sáu annotation method security (cái nào cần bật cờ riêng). → [mục 5](#5-phân-quyền-url-method-security-role_-và-idor)
25. JWT gồm những phần nào, ba loại claim là gì, và phát token trong Spring bằng gì? → [mục 6](#6-jwt-cấu-trúc-chữ-ký-các-kiểu-tấn-công)
26. Bốn giá trị `SessionCreationPolicy`; `NEVER` khác `STATELESS` ở đâu? → [mục 7](#7-session-hay-jwt-refresh-token-rotation-và-thu-hồi)
27. Kể các grant type của OAuth2, cái nào nên dùng khi nào, cái nào đã bị loại và vì sao. → [mục 8](#8-oauth2-và-openid-connect-authorization-code--pkce-client-credentials)
