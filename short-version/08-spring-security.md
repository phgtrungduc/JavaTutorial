# Spring Security, JWT và OAuth2 — bản rút gọn

> Đọc trong khoảng 60 phút. Bản đầy đủ: [01-spring-security-jwt-oauth2.md](../08-spring-security/01-spring-security-jwt-oauth2.md). Code chạy thử: [08-spring-security/examples/](../08-spring-security/examples/README.md).

Spring Security nhìn thì nhiều class, nhưng xoay quanh vài ý: mọi request đi qua **một chuỗi filter**; filter xác thực đặt "ai đang gọi" vào **SecurityContext**; filter cuối quyết định **có cho qua không**; và lỗi được dịch thành **401 hoặc 403**. Phần còn lại (JWT, OAuth2, CSRF, CORS) là các biến thể của câu hỏi "request này chứng minh danh tính bằng gì, và trình duyệt có thể bị lừa gửi request không".

## Mục lục

- [1. Kiến trúc: chuỗi filter](#1-kiến-trúc-chuỗi-filter)
- [2. Authentication vs Authorization và luồng xác thực](#2-authentication-vs-authorization-và-luồng-xác-thực)
- [3. SecurityContextHolder và ThreadLocal](#3-securitycontextholder-và-threadlocal)
- [4. Cấu hình Spring Security 6: SecurityFilterChain và lambda DSL](#4-cấu-hình-spring-security-6-securityfilterchain-và-lambda-dsl)
- [5. 401 và 403 được sinh ra ở đâu](#5-401-và-403-được-sinh-ra-ở-đâu)
- [6. Phân quyền: ROLE_ vs authority, thứ tự quy tắc, PreAuthorize](#6-phân-quyền-role_-vs-authority-thứ-tự-quy-tắc-preauthorize)
- [7. Session vs stateless JWT](#7-session-vs-stateless-jwt)
- [8. JWT: cấu trúc, verify, HS256 vs RS256](#8-jwt-cấu-trúc-verify-hs256-vs-rs256)
- [9. Refresh token và thu hồi JWT](#9-refresh-token-và-thu-hồi-jwt)
- [10. OAuth2 và OpenID Connect ở mức khái niệm](#10-oauth2-và-openid-connect-ở-mức-khái-niệm)
- [11. CSRF](#11-csrf)
- [12. CORS](#12-cors)
- [Câu hỏi phỏng vấn hay gặp nhất](#câu-hỏi-phỏng-vấn-hay-gặp-nhất)
- [Bẫy kinh điển (tóm tắt)](#bẫy-kinh-điển-tóm-tắt)
- [Checklist trước buổi phỏng vấn](#checklist-trước-buổi-phỏng-vấn)

---

## 1. Kiến trúc: chuỗi filter

**Bài toán.** Không có Spring Security, mỗi controller phải tự đọc header `Authorization`, tự verify token, tự kiểm tra quyền. Logic bảo mật bị lặp ở hàng trăm chỗ, quên một endpoint là có lỗ hổng. Cách tốt hơn là kiểm tra **trước khi request tới controller**, ở một chỗ duy nhất. Trong thế giới Servlet, chỗ đó là **Filter**: thành phần mà Tomcat gọi trước khi request tới `DispatcherServlet`. Spring Security về bản chất là **một chuỗi filter được sắp xếp cẩn thận**.

> 💡 Liên hệ .NET: giống middleware pipeline với `UseAuthentication()` và `UseAuthorization()`; thứ tự quan trọng ở cả hai bên.

Đường đi của request `GET /api/orders`, qua ba lớp cần phân biệt:

1. **`DelegatingFilterProxy`**: một Servlet Filter chuẩn đăng ký với Tomcat. Nó tồn tại vì Tomcat khởi tạo filter theo vòng đời của nó, có thể **trước khi Spring context sẵn sàng**, nên filter đó không thể là bean Spring trực tiếp. Proxy này chỉ giữ tên bean `springSecurityFilterChain` và tra bean một cách lười (lazy) khi request đầu tiên tới.
2. **`FilterChainProxy`**: bean Spring, điểm vào của Spring Security. Nó chọn **`SecurityFilterChain` đầu tiên khớp URL**, và lo các việc chung như **xoá SecurityContext sau mỗi request** (để thread được dùng lại không rò rỉ danh tính) và `HttpFirewall` chặn URL độc hại.
3. **`SecurityFilterChain`**: một `RequestMatcher` cộng danh sách filter. Có thể khai báo nhiều chain (API stateless dùng JWT, trang admin dùng form login); chain chung nhất (không có `securityMatcher`) phải đứng cuối.

Các filter chính, theo thứ tự trong chain: `SecurityContextHolderFilter` (nạp SecurityContext) → `CorsFilter` (trả lời preflight trước khi tới bước xác thực) → `CsrfFilter` → các filter xác thực như `UsernamePasswordAuthenticationFilter` (form login) hay `BearerTokenAuthenticationFilter` (JWT) → `AnonymousAuthenticationFilter` (chưa ai đăng nhập thì đặt user anonymous, để `Authentication` không bao giờ null) → `ExceptionTranslationFilter` (dịch lỗi thành 401/403, mục 5) → `AuthorizationFilter` (trạm cuối, quyết định cho qua). Muốn xem chain thật, đặt log `org.springframework.security=TRACE`.

**Trả lời phỏng vấn:** *"Spring Security là một chuỗi Servlet Filter. Tomcat gọi `DelegatingFilterProxy`, filter này tra bean Spring một cách lazy vì container khởi tạo filter trước khi Spring context sẵn sàng. Nó uỷ quyền cho `FilterChainProxy`, bean này chọn `SecurityFilterChain` đầu tiên khớp URL và chạy các filter: nạp SecurityContext, CORS, CSRF, các filter xác thực, anonymous, `ExceptionTranslationFilter`, cuối cùng `AuthorizationFilter`. Request chỉ tới `DispatcherServlet` nếu qua hết."*

📖 Chi tiết: [Phần 1 của bản full](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-1-kiến-trúc-spring-security--chuỗi-filter)

---

## 2. Authentication vs Authorization và luồng xác thực

**Authentication** (xác thực) trả lời "**bạn là ai**": đăng nhập, verify token; thất bại thì **401**. **Authorization** (phân quyền) trả lời "**bạn được làm gì**"; đã biết là ai nhưng thiếu quyền thì **403**. Trong Spring, hai việc này do `AuthenticationManager` và `AuthorizationManager` đảm nhận.

Các thành phần của luồng xác thực, mỗi cái làm một việc:
- **`Authentication`**: vừa là đầu vào (username, password gọi là `credentials`) vừa là đầu ra (`principal`, danh sách quyền `authorities`, `isAuthenticated() = true`).
- **`AuthenticationManager`**: interface đúng một method `authenticate(Authentication)`. Implementation phổ biến là **`ProviderManager`**, bản thân nó không xác thực mà duyệt danh sách **`AuthenticationProvider`**, provider nào `supports()` loại token đó thì xử lý.
- **`UserDetailsService`**: tải user theo username, trả `UserDetails` (password hash, quyền, cờ khoá/hết hạn). **`PasswordEncoder`**: so mật khẩu nhập vào với hash đã lưu.

Luồng với user `alice` đăng nhập: filter tạo `UsernamePasswordAuthenticationToken` **chưa xác thực** → gọi `ProviderManager` → `DaoAuthenticationProvider` gọi `loadUserByUsername("alice")` → `passwordEncoder.matches(...)` → kiểm tra cờ khoá, hết hạn → trả về `Authentication` **mới, đã xác thực** kèm `authorities = [ROLE_USER]` → filter đặt nó vào `SecurityContextHolder`. Sai mật khẩu thì `BadCredentialsException`. Hai cơ chế ngầm đáng nói: username không tồn tại cũng trả cùng thông báo "sai username hoặc mật khẩu" (không cho dò username), và provider vẫn chạy encoder trên một hash giả để thời gian phản hồi như nhau (chống timing attack).

**Mật khẩu lưu bằng BCrypt, không phải SHA-256.** SHA-256 được thiết kế để **nhanh**, GPU thử được hàng tỷ hash mỗi giây; không có salt thì cùng mật khẩu cho cùng hash, bị tra bằng rainbow table. BCrypt **chậm có chủ đích** (tham số cost) và tự sinh **salt** lưu ngay trong chuỗi hash. Argon2id là lựa chọn hiện đại OWASP ưu tiên. `DelegatingPasswordEncoder` với tiền tố `{bcrypt}`, `{sha256}` cho phép nâng cấp thuật toán dần mà không bắt user đặt lại mật khẩu.

**Trả lời phỏng vấn:** *"Authentication là xác minh bạn là ai, thất bại trả 401; authorization là bạn được làm gì, thiếu quyền trả 403. Filter xác thực tạo `Authentication` chưa xác thực rồi gọi `ProviderManager`; provider phù hợp, với username/password là `DaoAuthenticationProvider`, gọi `UserDetailsService` tải user và `PasswordEncoder` so mật khẩu, rồi trả `Authentication` đã xác thực kèm authorities vào `SecurityContextHolder`. Mật khẩu lưu bằng BCrypt hoặc Argon2 vì chậm có chủ đích và có salt."*

📖 Chi tiết: [Phần 2 của bản full](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-2-authentication-flow)

---

## 3. SecurityContextHolder và ThreadLocal

Service cần biết user hiện tại để ghi `created_by`, nhưng truyền username qua mọi tham số từ controller xuống thì quá phiền. Spring Security cho bạn lấy ở bất kỳ đâu trong cùng request: `SecurityContextHolder.getContext().getAuthentication()`, hoặc trong controller dùng `@AuthenticationPrincipal Jwt jwt`.

"Toàn cục" mà mỗi request lại thấy user khác nhau vì nó lưu trong **`ThreadLocal`** (mặc định `MODE_THREADLOCAL`): mỗi thread có một bản riêng. Mô hình Servlet là mỗi request một thread, nên "của thread" cũng là "của request". Hệ quả:

1. **Phải xoá context sau mỗi request**, vì thread của Tomcat được dùng lại; không xoá thì request của bob thấy danh tính của alice. `FilterChainProxy` tự làm việc này.
2. **`@Async`, executor, `CompletableFuture` chạy ở thread khác nên thấy `null`.** Giải bằng cách bọc executor bằng `DelegatingSecurityContextAsyncTaskExecutor` (copy context sang thread thực thi, xoá sau khi xong), hoặc truyền thông tin user tường minh qua tham số. Đừng dùng `MODE_INHERITABLETHREADLOCAL` với thread pool: thread được tạo một lần rồi dùng lại, nó giữ context của request đã sinh ra nó, nên tác vụ của bob có thể chạy dưới danh tính alice.
3. **WebFlux** không dùng ThreadLocal (một request nhảy qua nhiều thread) mà dùng `ReactiveSecurityContextHolder` trên Reactor `Context`.
4. **Spring Security 6 không tự lưu context vào session nữa.** Login JSON tự viết cho ứng dụng dùng session phải tự gọi `securityContextRepository.saveContext(...)`, nếu không request sau lại thành anonymous.

> 💡 Liên hệ .NET: `HttpContext.User` dùng `AsyncLocal`, tự "chảy" theo `await`, nên bên .NET hầu như không gặp chuyện "mất user khi chạy async".

**Trả lời phỏng vấn:** *"`SecurityContextHolder` mặc định lưu context trong ThreadLocal, hợp với mô hình mỗi request một thread. `FilterChainProxy` xoá context sau request để không rò rỉ khi thread được dùng lại. `@Async` hay executor chạy thread khác sẽ thấy null; tôi bọc executor bằng `DelegatingSecurityContextAsyncTaskExecutor` hoặc truyền user tường minh, và không dùng inheritable mode với thread pool. WebFlux dùng `ReactiveSecurityContextHolder`."*

📖 Chi tiết: [Phần 3 của bản full](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-3-securitycontextholder--threadlocal)

---

## 4. Cấu hình Spring Security 6: SecurityFilterChain và lambda DSL

Rất nhiều bài hướng dẫn cũ kế thừa `WebSecurityConfigurerAdapter`. Class này deprecated từ 5.7 và **bị xoá ở 6.0** (Boot 3). Cách mới: **khai báo bean** `SecurityFilterChain` và cấu hình bằng **lambda DSL**. Interviewer hay hỏi để xem bạn có cập nhật kiến thức không. Những đổi tên cần nhớ: `authorizeRequests` → `authorizeHttpRequests`; `antMatchers`/`mvcMatchers` → `requestMatchers`; `@EnableGlobalMethodSecurity` → `@EnableMethodSecurity`; chuỗi `.and()` → lambda; `javax.servlet` → `jakarta.servlet`.

Cấu hình điển hình cho REST API stateless nhận JWT:

```java
@Configuration
@EnableWebSecurity
@EnableMethodSecurity                                   // bật @PreAuthorize/@PostAuthorize
public class SecurityConfig {
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())               // token ở header → không bị CSRF (mục 11)
            .cors(Customizer.withDefaults())            // dùng bean CorsConfigurationSource (mục 12)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/api/auth/**").permitAll()
                .requestMatchers("/api/admin/**").hasRole("ADMIN")                    // = authority "ROLE_ADMIN"
                .requestMatchers(HttpMethod.POST, "/api/orders/**").hasAuthority("SCOPE_orders.write")
                .anyRequest().authenticated())          // deny by default
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()));
        return http.build();
    }
}
```

Đọc từng khối: `csrf.disable()` vì token nằm ở header, trình duyệt không tự gửi; `STATELESS` nghĩa là không tạo và không dùng HTTP session, mỗi request tự mang token; `authorizeHttpRequests` duyệt quy tắc **từ trên xuống, quy tắc đầu tiên khớp được áp dụng**, kết thúc bằng `anyRequest().authenticated()` theo nguyên tắc **deny by default** (endpoint mới quên cấu hình sẽ bị chặn chứ không bị mở); `oauth2ResourceServer().jwt()` bật `BearerTokenAuthenticationFilter`, verify JWT bằng public key lấy từ `spring.security.oauth2.resourceserver.jwt.issuer-uri`. Mặc định Spring map claim `scope` thành authority `SCOPE_xxx`; muốn map claim `roles` thành `ROLE_xxx` thì thêm `JwtAuthenticationConverter` tuỳ chỉnh.

Hai lưu ý thực tế: dùng `permitAll()` thay vì `web.ignoring()` cho endpoint động (`ignoring` bỏ qua toàn bộ Spring Security, mất cả security header); và filter tự viết thì kế thừa `OncePerRequestFilter`, **không đánh `@Component`**, vì Boot sẽ tự đăng ký nó vào Tomcat và nó chạy hai lần (một lần ngoài chain).

**Trả lời phỏng vấn:** *"Từ Spring Security 6, `WebSecurityConfigurerAdapter` đã bị xoá; tôi khai báo bean `SecurityFilterChain` với lambda DSL, dùng `authorizeHttpRequests` và `requestMatchers`, `@EnableMethodSecurity`. Với REST API JWT, tôi tắt CSRF, đặt STATELESS, bật `oauth2ResourceServer().jwt()` với `issuer-uri`, và kết thúc quy tắc bằng `anyRequest().authenticated()`."*

▶ Chạy thử: xem [`SecurityConfig.java`](../08-spring-security/examples/src/main/java/com/tutorial/security/config/SecurityConfig.java), rồi `mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=AuthorizationRulesTest` — scope chỉ đọc mà đặt lệnh thì 403, trader vào admin thì 403, anonymous thì 401.

📖 Chi tiết: [Phần 4 của bản full](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-4-cấu-hình-kiểu-mới--spring-security-6)

---

## 5. 401 và 403 được sinh ra ở đâu

Hai mã này hay bị nhầm. **401 Unauthorized** thực chất nghĩa là "**chưa xác thực**": tôi không biết bạn là ai (không có token, token sai hoặc hết hạn). **403 Forbidden** nghĩa là "**đã biết bạn là ai, nhưng bạn không có quyền**".

Nơi quyết định là **`ExceptionTranslationFilter`**, bọc các filter phía sau (chủ yếu `AuthorizationFilter`) trong một khối try/catch:

1. Bắt được **`AuthenticationException`** → gọi **`AuthenticationEntryPoint`**: API trả 401, web app redirect sang trang login.
2. Bắt được **`AccessDeniedException`** → kiểm tra user có phải anonymous không:
   - **Anonymous**: coi như chưa đăng nhập, gọi `AuthenticationEntryPoint` → **401**. Hợp lý vì lý do thật là "bạn chưa đăng nhập".
   - **Đã đăng nhập**: gọi **`AccessDeniedHandler`** → **403**.

> ⚠️ Bẫy `@ControllerAdvice`: `AccessDeniedException` ném từ `@PreAuthorize` xảy ra bên trong controller/service. Nếu bạn có `@ExceptionHandler(Exception.class)` toàn cục, nó bắt exception này **trước khi** kịp lan về `ExceptionTranslationFilter`, và 403 biến thành 500. Hãy ném lại hoặc xử lý riêng `AccessDeniedException`/`AuthenticationException`.

Một bẫy nữa của Spring Security 6: authorization áp dụng cho mọi dispatcher type, kể cả khi Boot forward lỗi sang `/error`. Nếu `/error` chưa được `permitAll()`, client nhận 401/403 thay vì lỗi thật (400, 500).

**Trả lời phỏng vấn:** *"401 nghĩa là chưa xác thực, 403 là đã xác thực nhưng thiếu quyền. `ExceptionTranslationFilter` điều phối: `AuthenticationException` thì gọi `AuthenticationEntryPoint` trả 401; `AccessDeniedException` thì gọi `AccessDeniedHandler` trả 403, trừ khi user là anonymous thì vẫn trả 401. Cần cẩn thận `@ControllerAdvice` bắt `Exception` sẽ nuốt `AccessDeniedException` và biến 403 thành 500."*

▶ Chạy thử: `mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=LoginAndJwtFlowTest` — 401 khi thiếu token, sửa payload, hết hạn, sai issuer; 403 khi đủ token nhưng thiếu scope.

📖 Chi tiết: [Phần 4 của bản full](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-4-cấu-hình-kiểu-mới--spring-security-6) (mục 4.3)

---

## 6. Phân quyền: ROLE_ vs authority, thứ tự quy tắc, PreAuthorize

**Role vs authority** là chỗ gây lỗi 403 "khó hiểu" kinh điển. `GrantedAuthority` là một chuỗi bất kỳ (`order:write`, `SCOPE_read`). **Role chỉ là authority có tiền tố `ROLE_`**. `hasRole("ADMIN")` **tự thêm tiền tố**, nên tương đương `hasAuthority("ROLE_ADMIN")`. Lỗi kinh điển: DB lưu authority `ADMIN` (không tiền tố) rồi cấu hình `hasRole("ADMIN")`; Spring tìm `ROLE_ADMIN`, không thấy, trả **403** dù user "rõ ràng là admin". Ngược lại, viết `hasRole("ROLE_ADMIN")` thì Spring Security 6 báo lỗi ngay. Scope của OAuth2 được map thành `SCOPE_xxx`, nên dùng `hasAuthority("SCOPE_orders.write")`.

**Thứ tự quy tắc URL**: quy tắc đầu tiên khớp thắng. Viết `requestMatchers("/api/**").permitAll()` trước `requestMatchers("/api/admin/**").hasRole("ADMIN")` thì quy tắc admin không bao giờ được dùng, ai cũng vào trang admin. Quy tắc cụ thể trước, chung sau, `anyRequest()` cuối.

**Method security.** URL chưa đủ: cùng một method nghiệp vụ có thể được gọi từ REST, Kafka listener, job định kỳ. `@EnableMethodSecurity` bật:

```java
@PreAuthorize("hasRole('ADMIN') or #userId == authentication.name")   // trước khi gọi method
public List<OrderDto> findByUser(String userId) { ... }

@PostAuthorize("returnObject.ownerId == authentication.name or hasRole('ADMIN')")  // sau khi có kết quả
public OrderDto findById(Long id) { ... }                                          // chống IDOR

@PreAuthorize("@orderSecurity.canEdit(#id, authentication)")          // logic phức tạp → bean riêng, dễ test
public void update(Long id, OrderUpdate req) { ... }
```

Ba điểm cần nói được: (1) method security chạy bằng **AOP proxy**, nên có **cùng hạn chế với `@Transactional`**: self-invocation không bị kiểm tra, method private không áp dụng (xem [mục 10 file Spring Core](04-spring-core.md#10-self-invocation-vì-sao-transactional-tự-nhiên-không-chạy)); (2) **IDOR** (Insecure Direct Object Reference): user A đổi `/orders/123` thành `/orders/124` và xem được đơn của B; role không giải được vì cả hai đều là `USER`, phải kiểm tra **ownership**; (3) senior dùng cả hai lớp: URL bảo vệ endpoint, method bảo vệ logic nghiệp vụ (defense in depth).

**Trả lời phỏng vấn:** *"`hasRole('ADMIN')` tự thêm tiền tố nên tương đương `hasAuthority('ROLE_ADMIN')`; lưu authority thiếu `ROLE_` là ra 403. Scope OAuth2 map thành `SCOPE_xxx`. Quy tắc URL duyệt theo thứ tự, cụ thể trước, kết thúc bằng `anyRequest().authenticated()`. Tôi dùng thêm `@PreAuthorize` để bảo vệ logic nghiệp vụ dù được gọi từ đâu, nhưng nó chạy bằng AOP proxy nên self-invocation không được kiểm tra. Và phải kiểm tra ownership để chống IDOR."*

▶ Chạy thử: `mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=RoleVsAuthorityTest` — `@WithMockUser(roles="ADMIN")` vào được, `authorities="ADMIN"` (thiếu `ROLE_`) bị 403. Thêm `-Dtest=MethodSecurityTest` để thấy self-invocation bỏ qua `@PreAuthorize`.

📖 Chi tiết: [Phần 5 của bản full](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-5-authorization--url--method-security)

---

## 7. Session vs stateless JWT

HTTP không trạng thái: sau khi đăng nhập, mỗi request tiếp theo phải mang theo thứ gì đó để chứng minh danh tính. Hai trường phái:

- **Session (stateful)**: server lưu thông tin đăng nhập (bộ nhớ hoặc Redis), trình duyệt chỉ giữ **session ID** ngẫu nhiên trong cookie `JSESSIONID`.
- **Token (stateless)**: server đóng gói thông tin user vào một **token có chữ ký** (thường là JWT); request sau gửi kèm token, server chỉ **verify chữ ký**, không tra cứu gì.

> 💡 Hình dung: session giống **vé gửi xe có số**, thông tin xe nằm trong sổ của bãi. Token giống **giấy phép lái xe** có dấu đỏ chống giả: cảnh sát nhìn dấu là tin, không cần gọi về trung tâm. Nhưng giấy phép bị thu hồi mà bạn vẫn cầm bản gốc thì cảnh sát ở xa không biết.

| | Session | JWT stateless |
|---|---|---|
| Thu hồi / logout | Dễ: xoá session là xong | Khó: token còn hạn vẫn hợp lệ (mục 9) |
| Scale ngang | Cần sticky session hoặc session store chung (Redis) | Dễ: mọi server tự verify bằng public key |
| CSRF | Có nguy cơ vì cookie tự gửi, cần CSRF token | Không, nếu token ở header |
| XSS | Cookie HttpOnly không đọc được bằng JS | Token trong `localStorage` bị đánh cắp nếu có XSS |
| Phù hợp | Web render phía server, BFF | API cho mobile/SPA, microservices |

Với SPA, xu hướng hiện nay là **BFF (Backend for Frontend)**: trình duyệt chỉ nói chuyện với BFF bằng session cookie `HttpOnly` + `SameSite`, BFF giữ access/refresh token phía server. Token không bao giờ nằm trong trình duyệt.

**Trả lời phỏng vấn:** *"Session lưu trạng thái ở server, thu hồi dễ nhưng cần session store chung khi scale và phải chống CSRF. JWT tự chứa thông tin và chữ ký, scale dễ, không dính CSRF nếu ở header, nhưng khó thu hồi và dễ bị XSS đánh cắp nếu lưu trong localStorage. API cho mobile và microservices tôi dùng JWT với STATELESS; web render phía server dùng session; với SPA tôi ưu tiên BFF."*

📖 Chi tiết: [Phần 6 của bản full](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-6-session-based-vs-stateless)

---

## 8. JWT: cấu trúc, verify, HS256 vs RS256

Nếu token chỉ là chuỗi ngẫu nhiên, 10 microservice nhận token đều phải hỏi lại server phát hành "token này của ai?". **JWT** đưa thông tin user **vào ngay trong token**, kèm **chữ ký số**: service nào có khoá verify là tự kiểm tra được token thật và chưa bị sửa.

JWT gồm ba phần `header.payload.signature`, mỗi phần mã hoá **base64url**. Header có `alg` (thuật toán ký) và `kid` (key ID, khoá nào đã ký). Payload chứa các **claim**: `iss` (ai phát hành), `sub` (về ai), `aud` (dành cho service nào), `exp` (hết hạn), `iat`, `nbf`, `jti` (ID duy nhất, dùng cho blacklist). Signature ký trên header và payload; sửa một ký tự là chữ ký không còn khớp.

> ⚠️ **JWT chỉ được ký, KHÔNG được mã hoá.** Ai cầm token cũng decode được payload (dán vào jwt.io là thấy). Chữ ký chống **sửa**, không chống **đọc**. Không bao giờ đặt dữ liệu nhạy cảm vào payload; cần bí mật nội dung thì dùng JWE.

**Khi verify phải kiểm tra đủ**: chữ ký, `exp`/`nbf`, `iss` đúng issuer mình tin, `aud` đúng service mình (không thì token phát cho service gửi email lại gọi được service thanh toán), và **cố định thuật toán** phía server.

**HS256 vs RS256/ES256.** **HS256** là **đối xứng**: cùng một secret để ký và verify, nên **ai verify được thì cũng ký được**. 10 service cùng giữ secret, một service bị lộ là kẻ tấn công tự phát hành token giả cho cả hệ thống. **RS256/ES256** là **bất đối xứng**: private key ký (chỉ authorization server giữ), public key verify (công khai qua **JWKS endpoint** `/.well-known/jwks.json`); có public key cũng không ký được. Đổi khoá dễ: `kid` chọn khoá, khoá mới được publish song song. Chọn HS256 khi một service vừa phát hành vừa verify (monolith), RS256/ES256 khi có authorization server tách riêng và nhiều resource server.

> 💡 Hình dung: HS256 như **mật khẩu chung của nhóm chat**, ai biết thì vừa đọc vừa gửi tin nhân danh nhóm. RS256 như **con dấu và mẫu dấu**: chỉ giám đốc giữ con dấu, đối tác có mẫu dấu để đối chiếu nhưng không tự đóng dấu được.

Hai lỗ hổng kinh điển, cùng một cách phòng (cố định thuật toán): **`alg: none`** (thư viện cũ chấp nhận token không chữ ký) và **algorithm confusion** (server dùng RS256; kẻ tấn công đổi header thành HS256 và ký HMAC bằng chính public key công khai làm secret; thư viện "ngây thơ" tin `alg` trong header nên verify bằng public key, chữ ký khớp).

**Trả lời phỏng vấn:** *"JWT gồm header, payload, signature mã hoá base64url; nó chỉ được ký chứ không mã hoá, nên không đặt dữ liệu nhạy cảm. Khi verify phải kiểm tra chữ ký, `exp`, `iss`, `aud` và cố định thuật toán để chống `alg: none` và algorithm confusion. Với microservices tôi dùng RS256 hoặc ES256: auth server giữ private key, các service lấy public key qua JWKS, đổi khoá bằng `kid`. HS256 chỉ hợp khi một service vừa phát hành vừa verify, vì ai verify được cũng ký được."*

▶ Chạy thử: `mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=LoginAndJwtFlowTest` — console in payload decode được mà không cần khóa; sửa một ký tự payload thì 401. (Ví dụ dùng HS256 vì app vừa phát hành vừa verify, xem lý do trong [README ví dụ](../08-spring-security/examples/README.md).)

📖 Chi tiết: [Phần 7 của bản full](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-7-jwt) (mục 7.2–7.3)

---

## 9. Refresh token và thu hồi JWT

**Bài toán.** Access token phải **ngắn hạn** vì khó thu hồi, nhưng bắt người dùng đăng nhập lại mỗi 15 phút thì không chấp nhận được. Giải pháp là **hai loại token**:

- **Access token**: ngắn hạn (5–15 phút), stateless, verify cục bộ, gửi tới mọi API.
- **Refresh token**: dài hạn (ví dụ 7 ngày), **stateful** (lưu trong DB/Redis ở dạng **hash**, giống mật khẩu), **chỉ gửi tới auth endpoint**, không bao giờ gửi tới API nghiệp vụ. Nên là chuỗi ngẫu nhiên "mờ" (opaque), không nhất thiết là JWT.

Luồng: đăng nhập nhận cả hai → gọi API bằng access token → hết hạn, API trả 401 → client gửi refresh token tới `/refresh`, auth server **tra DB** (tồn tại, chưa dùng, chưa thu hồi) → cấp access token mới **và refresh token mới**.

**Refresh token rotation kèm reuse detection.** Mỗi lần refresh, cấp refresh token mới và đánh dấu cái cũ "đã dùng". Nếu một refresh token **đã dùng** lại được gửi lên, đó là dấu hiệu bị đánh cắp. Server không biết ai là kẻ trộm, ai là người thật, nên **thu hồi cả "họ" token** (mọi token sinh ra từ cùng một lần đăng nhập) và buộc đăng nhập lại.

**Thu hồi (revoke) JWT.** JWT stateless nên server không có danh sách để xoá; token đã phát hợp lệ tới khi hết hạn. Các cách, từ phổ biến tới đặc biệt:
1. **Access token ngắn + thu hồi refresh token trong DB** (phổ biến nhất): logout hay khoá tài khoản thì thu hồi refresh token, access token hiện tại tự hết hạn sau vài phút.
2. **Blacklist theo `jti`** trong Redis với TTL bằng thời gian còn lại của token.
3. **Token version theo user**: tăng version khi đổi mật khẩu hay "đăng xuất mọi thiết bị", token mang version cũ bị từ chối.
4. **Introspection** với opaque token: resource server hỏi auth server mỗi lần.
5. **Đổi signing key**: vô hiệu **toàn bộ** token của mọi người, chỉ dùng khi lộ khoá.

Mọi cách ngoài cách 1 đều đánh đổi một phần lợi ích "không cần tra cứu" của JWT. Đó là trade-off cần nói ra: độ trễ thu hồi bằng thời hạn access token, đổi lấy không tốn chi phí tra cứu mỗi request.

**Trả lời phỏng vấn:** *"Access token ngắn hạn và stateless, refresh token dài hạn lưu dạng hash ở server và chỉ gửi tới auth endpoint. Mỗi lần refresh tôi rotate refresh token; nếu token cũ bị dùng lại thì coi là bị đánh cắp và thu hồi cả họ token. Thu hồi JWT chủ yếu dựa vào access token ngắn cộng thu hồi refresh token; cần tức thì thì thêm blacklist `jti` hoặc token version, chấp nhận mất một phần tính stateless."*

📖 Chi tiết: [Phần 7 của bản full](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-7-jwt) (mục 7.5–7.7)

---

## 10. OAuth2 và OpenID Connect ở mức khái niệm

**Bài toán.** App in ảnh muốn lấy ảnh từ Google Photos của bạn. Cách tệ nhất là đưa mật khẩu Google cho app đó: nó có toàn quyền, bạn không thu hồi được nếu không đổi mật khẩu. **OAuth2** giải bằng **uỷ quyền**: bạn đăng nhập **trực tiếp với Google**, đồng ý cho app "chỉ đọc ảnh", Google cấp cho app một **access token** giới hạn đúng quyền đó. App không bao giờ thấy mật khẩu.

Bốn vai trò: **Resource Owner** (người dùng), **Client** (ứng dụng muốn truy cập: SPA, mobile, service khác), **Authorization Server** (xác thực và phát token: Keycloak, Auth0, Entra ID), **Resource Server** (API giữ dữ liệu, chấp nhận access token: chính Spring Boot app của bạn với `oauth2ResourceServer`).

**OAuth2 vs OpenID Connect** là điểm hay nhầm. OAuth2 là framework **uỷ quyền**, cấp access token để truy cập tài nguyên, nhưng không chuẩn hoá cách biết người dùng là ai. **OIDC** là lớp **xác thực** trên OAuth2, thêm **ID token** (luôn là JWT, `aud` là **client**, để client biết ai vừa đăng nhập), scope `openid`, endpoint UserInfo, và **discovery** `/.well-known/openid-configuration` (nhờ đó resource server chỉ cần `issuer-uri` là tự tìm được JWKS). "Đăng nhập bằng Google" chính là OIDC. Access token gửi tới API; **ID token không gửi tới API**, vì `aud` của nó là client và nó không mang scope để phân quyền.

**Các flow cần biết:**
- **Authorization Code + PKCE**: cho người dùng đăng nhập qua trình duyệt hoặc mobile. Người dùng nhập mật khẩu **tại authorization server**; client nhận một **authorization code** qua redirect, rồi đổi code lấy token qua kênh server-tới-server. Code đi qua trình duyệt (có thể lộ qua lịch sử, log), nhưng chỉ dùng một lần và sống rất ngắn. **PKCE**: client sinh bí mật `code_verifier`, gửi trước `code_challenge = SHA256(verifier)`; lúc đổi code phải trình `code_verifier`, nên kẻ chặn được code cũng không đổi được token. Tham số `state` chống CSRF ở bước redirect. PKCE hiện được khuyến nghị cho mọi client.
- **Client Credentials**: service với service, không có người dùng; không có refresh token, hết hạn thì lấy token mới.
- **Implicit** (trả token thẳng qua URL fragment, lộ trong lịch sử trình duyệt) và **Password flow** (client cầm mật khẩu người dùng, phá vỡ mục đích uỷ quyền) đều **bị loại khỏi OAuth 2.1**.

Spring Boot làm resource server chỉ cần `spring-boot-starter-oauth2-resource-server` và `issuer-uri`: Spring tự lấy `jwks_uri` qua discovery, kiểm tra `iss`, cache JWKS và tự tải lại khi gặp `kid` lạ (hỗ trợ đổi khoá không cần restart).

> 💡 Hình dung: OAuth2 giống **thẻ phòng khách sạn**: lễ tân kiểm tra CMND rồi phát thẻ chỉ mở phòng 305 và phòng gym, có hạn tới trưa mai. Đưa thẻ cho người dọn phòng thì họ chỉ vào được đúng những chỗ đó, không ai cần biết số CMND của bạn.

**Trả lời phỏng vấn:** *"OAuth2 là framework uỷ quyền, cấp access token để client truy cập API thay người dùng mà không cần mật khẩu; OIDC là lớp xác thực phía trên, thêm ID token cho client biết ai đăng nhập, cùng UserInfo và discovery. Access token gửi tới API, ID token thì không. Người dùng qua trình duyệt hay mobile thì dùng Authorization Code kèm PKCE; service với service dùng Client Credentials; Implicit và Password flow bị loại. Spring Boot làm resource server chỉ cần `issuer-uri`."*

📖 Chi tiết: [Phần 8 của bản full](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-8-oauth2--openid-connect)

---

## 11. CSRF

> CSRF và CORS tên na ná nên rất hay nhầm. Một câu tóm tắt: **CSRF là một kiểu tấn công** cần phòng; **CORS là cơ chế của trình duyệt** để nới lỏng giới hạn cross-origin.

**Bài toán: trình duyệt tự gửi cookie.** Bạn đang đăng nhập `bank.com`. Bạn mở tab `evil.com`, trang này tự submit một form POST tới `bank.com/transfer`. Trình duyệt **tự đính cookie của `bank.com`** vào request (hành vi mặc định của cookie, bất kể request xuất phát từ trang nào). Server thấy cookie session hợp lệ, tưởng chính bạn yêu cầu, và chuyển tiền. Kẻ tấn công không cần đọc cookie, chỉ cần **lừa trình duyệt gửi request**. Đó là **CSRF** (Cross-Site Request Forgery).

Cách phòng: **CSRF token** (server sinh token ngẫu nhiên, mỗi request thay đổi trạng thái phải gửi lại; `evil.com` không đọc được token vì Same-Origin Policy; **Spring Security bật CSRF mặc định**), cookie **`SameSite=Lax/Strict`**, kiểm tra header `Origin`, và GET không bao giờ thay đổi trạng thái.

**Khi nào tắt CSRF được?** Khi API **không dùng cookie để xác thực**, tức token nằm trong header `Authorization: Bearer`. Trình duyệt không tự đính header này, nên form trên `evil.com` gửi đi không có token và bị từ chối.

> ⚠️ "Dùng JWT thì tắt CSRF" chỉ đúng khi JWT nằm ở **header**. Nếu bạn lưu JWT trong **cookie** (để tránh XSS), trình duyệt lại tự gửi nó, nên **vẫn phải bật CSRF** (hoặc tối thiểu `SameSite=Strict` kết hợp kiểm tra `Origin`).

**Trả lời phỏng vấn:** *"CSRF lợi dụng việc trình duyệt tự gửi cookie khi một trang khác gửi request tới site của ta; phòng bằng CSRF token, SameSite cookie và kiểm tra Origin. API xác thực bằng Bearer token trong header thì tắt CSRF được vì trình duyệt không tự gửi header đó, nhưng nếu token hoặc session nằm trong cookie thì vẫn phải bật."*

📖 Chi tiết: [Phần 9 của bản full](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-9-csrf--cors) (mục 9.1)

---

## 12. CORS

**Bài toán.** SPA ở `https://app.example.com` gọi `fetch("https://api.example.com/orders")` thì trình duyệt báo lỗi CORS. Vì trình duyệt áp dụng **Same-Origin Policy**: JavaScript của một **origin** (scheme + domain + port) không được **đọc response** từ origin khác, trừ khi server kia cho phép. **CORS** là cơ chế để server nói với trình duyệt "tôi cho origin X đọc response" qua các header `Access-Control-Allow-*`.

Hai điều quan trọng: **CORS không phải cơ chế bảo vệ server** (server vẫn nhận và xử lý request; curl, Postman không bị ảnh hưởng), nó là cách **nới lỏng** SOP. Và **CORS khác CSRF**: CORS kiểm soát việc *đọc response*, CSRF lợi dụng việc *gửi request*; cấu hình CORS chặt không thay được việc chống CSRF.

Với request "không đơn giản" (PUT/DELETE, có header `Authorization`, `Content-Type: application/json`), trình duyệt gửi trước một request **`OPTIONS` gọi là preflight** để hỏi server có cho phép không.

**Vì sao `@CrossOrigin` vẫn lỗi khi có Spring Security?** Câu rất hay gặp. Từng bước: (1) preflight `OPTIONS` **không mang token**; (2) nó đi vào security chain **trước khi** tới Spring MVC; (3) `AuthorizationFilter` thấy chưa xác thực, trả **401**; (4) response 401 không có header CORS nên trình duyệt báo "lỗi CORS", dù `@CrossOrigin` trên controller đúng hoàn toàn, vì request chưa bao giờ tới controller. Cách sửa: bật `http.cors(...)` để `CorsFilter` chạy **trong chain, trước các filter xác thực**, kèm bean `CorsConfigurationSource`:

```java
@Bean
CorsConfigurationSource corsConfigurationSource() {
    CorsConfiguration config = new CorsConfiguration();
    config.setAllowedOrigins(List.of("https://app.example.com"));  // KHÔNG dùng "*" khi allowCredentials = true
    config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
    config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
    config.setAllowCredentials(true);
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/api/**", config);
    return source;
}
```

> ⚠️ Trình duyệt từ chối `Access-Control-Allow-Origin: *` cùng `Allow-Credentials: true`. Đặc biệt **đừng "phản chiếu" mọi Origin** (đọc header `Origin` rồi trả lại y nguyên): tương đương mở cho mọi trang, kể cả `evil.com`, đọc dữ liệu kèm cookie của người dùng. Cần wildcard có kiểm soát thì dùng `allowedOriginPatterns`.

**Trả lời phỏng vấn:** *"CORS là cơ chế trình duyệt nới lỏng Same-Origin Policy để JavaScript cross-origin đọc được response, không phải cơ chế bảo vệ server. Preflight `OPTIONS` không mang token nên nếu chỉ cấu hình `@CrossOrigin` thì Spring Security chặn nó với 401 trước khi tới MVC; phải bật `http.cors()` để `CorsFilter` chạy trước filter xác thực, và không dùng `*` cùng credentials."*

▶ Chạy thử: `mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=CorsAndCsrfTest` — preflight từ origin được phép trả 200 dù không có token, origin lạ thì 403; POST bằng Bearer không cần CSRF token. Xoá `csrf.disable()` trong `SecurityConfig` để thấy POST chuyển 403.

📖 Chi tiết: [Phần 9 của bản full](../08-spring-security/01-spring-security-jwt-oauth2.md#phần-9-csrf--cors) (mục 9.2)

---

## Câu hỏi phỏng vấn hay gặp nhất

**Q1. Spring Security hoạt động thế nào ở mức kiến trúc?**
<details><summary>Đáp án</summary>

Là một chuỗi Servlet Filter chạy trước `DispatcherServlet`: Tomcat gọi `DelegatingFilterProxy`, proxy uỷ quyền cho bean `FilterChainProxy`, bean này chọn `SecurityFilterChain` đầu tiên khớp request và chạy các filter.

Các filter lần lượt nạp SecurityContext, CORS, CSRF, xác thực, anonymous, `ExceptionTranslationFilter`, cuối cùng `AuthorizationFilter`. Điểm cộng: giải thích vì sao cần `DelegatingFilterProxy` (container khởi tạo filter trước khi Spring context sẵn sàng).

</details>

**Q2. Authentication và Authorization khác nhau thế nào?**
<details><summary>Đáp án</summary>

Authentication xác minh bạn là ai, thất bại trả 401; authorization xác định bạn được làm gì, thiếu quyền trả 403.

Hai việc tương ứng `AuthenticationManager` và `AuthorizationManager`; response lỗi do `AuthenticationEntryPoint` và `AccessDeniedHandler` tạo. Điểm cộng: 401 "Unauthorized" thực chất nghĩa là chưa xác thực, và user anonymous bị từ chối quyền nhận 401 chứ không phải 403.

</details>

**Q3. Mô tả luồng xác thực username/password.**
<details><summary>Đáp án</summary>

Filter tạo `UsernamePasswordAuthenticationToken` chưa xác thực, gọi `ProviderManager`; `DaoAuthenticationProvider` tải user qua `UserDetailsService`, so mật khẩu bằng `PasswordEncoder`, kiểm tra cờ khoá/hết hạn, trả `Authentication` đã xác thực.

Kết quả được đặt vào `SecurityContextHolder`. Điểm cộng: nhắc hai cơ chế ngầm là che giấu username không tồn tại và chạy encoder trên hash giả để chống timing attack.

</details>

**Q4. Vì sao dùng BCrypt mà không dùng SHA-256?**
<details><summary>Đáp án</summary>

SHA-256 được thiết kế để nhanh nên GPU thử được hàng tỷ hash mỗi giây; BCrypt chậm có chủ đích (cost điều chỉnh được) và tự sinh salt.

Salt khiến cùng mật khẩu cho hash khác nhau, chống rainbow table. Argon2id là lựa chọn OWASP ưu tiên hiện nay. Điểm cộng: `DelegatingPasswordEncoder` với tiền tố `{id}` để nâng cấp thuật toán dần.

</details>

**Q5. `WebSecurityConfigurerAdapter` còn dùng được không?**
<details><summary>Đáp án</summary>

Không, deprecated từ 5.7 và bị xoá ở Spring Security 6.0 (Boot 3).

Thay bằng bean `SecurityFilterChain` với lambda DSL; `antMatchers` → `requestMatchers`, `authorizeRequests` → `authorizeHttpRequests`, `@EnableGlobalMethodSecurity` → `@EnableMethodSecurity`. Điểm cộng: cách viết không lambda bị deprecated từ 6.1 và bị loại ở Spring Security 7.

</details>

**Q6. `hasRole` khác `hasAuthority` thế nào?**
<details><summary>Đáp án</summary>

`hasRole("ADMIN")` tự thêm tiền tố và kiểm tra `ROLE_ADMIN`; `hasAuthority("ADMIN")` kiểm tra đúng chuỗi `ADMIN`.

Lỗi phổ biến: lưu authority `ADMIN` rồi dùng `hasRole("ADMIN")`, ra 403. Scope OAuth2 map thành `SCOPE_xxx`. Điểm cộng: Spring Security 6 báo lỗi khi viết `hasRole("ROLE_ADMIN")`.

</details>

**Q7. 401 và 403 được tạo ra ở đâu trong Spring Security?**
<details><summary>Đáp án</summary>

Ở `ExceptionTranslationFilter`: `AuthenticationException` → `AuthenticationEntryPoint` (401 hoặc redirect login); `AccessDeniedException` → `AccessDeniedHandler` (403), trừ khi user là anonymous thì gọi entry point (401).

Exception từ method security cũng được dịch, miễn là không bị `@ControllerAdvice` bắt trước. Điểm cộng: chỉ ra bẫy `@ExceptionHandler(Exception.class)` biến 403 thành 500.

</details>

**Q8. `SecurityContextHolder` lưu dữ liệu thế nào? Vấn đề gì với `@Async`?**
<details><summary>Đáp án</summary>

Mặc định trong ThreadLocal, nên code ở thread khác (`@Async`, executor, `CompletableFuture`) thấy `null`.

Giải bằng `DelegatingSecurityContextAsyncTaskExecutor` hoặc truyền user tường minh; không dùng `MODE_INHERITABLETHREADLOCAL` với thread pool. `FilterChainProxy` xoá context sau mỗi request. Điểm cộng: WebFlux dùng `ReactiveSecurityContextHolder`, .NET dùng `AsyncLocal` nên không gặp.

</details>

**Q9. `@PreAuthorize` hoạt động thế nào? Có hạn chế gì?**
<details><summary>Đáp án</summary>

`@EnableMethodSecurity` đăng ký một AOP interceptor đánh giá biểu thức SpEL trước khi gọi method.

Hạn chế giống mọi Spring AOP proxy: self-invocation không được kiểm tra, method private không áp dụng. Tham chiếu `#tenThamSo` cần cờ biên dịch `-parameters`. Điểm cộng: chuyển logic phức tạp sang bean riêng (`@orderSecurity.canEdit(...)`) để dễ test, và dùng `@PostAuthorize` chống IDOR.

</details>

**Q10. JWT gồm những phần nào? Payload có được mã hoá không? Verify cần kiểm tra gì?**
<details><summary>Đáp án</summary>

Header.Payload.Signature, mỗi phần base64url; payload **không được mã hoá**, chỉ được ký để chống sửa đổi.

Không đặt dữ liệu nhạy cảm vào payload (cần bí mật thì dùng JWE). Verify: chữ ký, `exp`/`nbf`, `iss`, `aud`, và cố định thuật toán. Điểm cộng: giải thích `alg: none` và algorithm confusion.

</details>

**Q11. HS256 và RS256 khác nhau thế nào, chọn cái nào?**
<details><summary>Đáp án</summary>

HS256 đối xứng, cùng secret để ký và verify nên ai verify được cũng ký được; RS256/ES256 bất đối xứng, private key ký ở auth server, public key phân phối qua JWKS.

Microservices hoặc auth server tách riêng thì chọn RS256/ES256, đổi khoá bằng `kid`. Một service tự phát hành và tự verify thì HS256 chấp nhận được với secret đủ mạnh (ít nhất 256 bit ngẫu nhiên).

</details>

**Q12. Làm sao revoke/logout với JWT?**
<details><summary>Đáp án</summary>

Cách chính là access token ngắn hạn kết hợp thu hồi refresh token lưu trong DB; bổ sung khi cần bằng blacklist `jti`, token version theo user, hoặc introspection.

Đổi signing key là biện pháp khẩn cấp vô hiệu toàn bộ token. Mọi cách ngoài cách chính đều đánh đổi một phần tính stateless. Điểm cộng: nói rõ trade-off giữa độ trễ thu hồi và chi phí tra cứu mỗi request.

</details>

**Q13. Refresh token rotation là gì?**
<details><summary>Đáp án</summary>

Mỗi lần dùng refresh token, server cấp refresh token mới và vô hiệu cái cũ.

Nếu một refresh token đã dùng bị gửi lại, đó là dấu hiệu bị đánh cắp, nên thu hồi cả chuỗi token của phiên đó và buộc đăng nhập lại. Refresh token lưu dạng hash. Điểm cộng: giải thích vì sao phải thu hồi cả "họ" token (server không phân biệt được ai là kẻ trộm).

</details>

**Q14. OAuth2 và OpenID Connect khác nhau thế nào?**
<details><summary>Đáp án</summary>

OAuth2 là framework uỷ quyền, cấp access token để truy cập tài nguyên; OIDC là lớp xác thực trên OAuth2, thêm ID token (JWT về người dùng, dành cho client), scope `openid`, UserInfo và discovery.

Access token gửi tới API; ID token để client biết ai đăng nhập, không gửi cho API vì `aud` của nó là client. Điểm cộng: nêu được Authorization Code + PKCE cho người dùng, Client Credentials cho service-to-service, và vì sao Implicit/Password flow bị loại.

</details>

**Q15. CSRF là gì? Vì sao API JWT thường tắt CSRF?**
<details><summary>Đáp án</summary>

CSRF lợi dụng việc trình duyệt tự đính cookie khi một trang khác gửi request tới site của ta; API dùng header `Authorization: Bearer` thì trình duyệt không tự gửi header đó nên tắt được.

Nếu token hoặc session nằm trong cookie thì phải bật CSRF (hoặc tối thiểu SameSite kèm kiểm tra Origin). Điểm cộng: phân biệt rõ CSRF với CORS.

</details>

**Q16. CORS là gì? Vì sao `@CrossOrigin` vẫn lỗi khi có Spring Security?**
<details><summary>Đáp án</summary>

CORS là cơ chế trình duyệt cho phép JavaScript cross-origin đọc response; `@CrossOrigin` vẫn lỗi vì preflight `OPTIONS` không mang token, bị Spring Security chặn 401 trước khi tới Spring MVC.

Bật `http.cors(...)` để `CorsFilter` chạy trong chain trước filter xác thực, kèm bean `CorsConfigurationSource`. Điểm cộng: không dùng `*` cùng `allowCredentials`, không phản chiếu mọi Origin, CORS không bảo vệ server.

</details>

**Q17. Lưu JWT ở localStorage hay cookie? Bảo vệ quan điểm.**
<details><summary>Đáp án</summary>

Tôi ưu tiên BFF với cookie HttpOnly SameSite kèm CSRF token; nếu buộc phải để token ở SPA thì access token trong memory, refresh token trong cookie HttpOnly, kèm CSP chặt.

`localStorage` không dính CSRF nhưng XSS lấy được token mang đi dùng nơi khác; cookie HttpOnly không đọc được bằng JS nhưng cần chống CSRF. Điểm cộng: nhấn mạnh XSS là gốc rễ, phòng XSS quan trọng hơn chọn chỗ lưu.

</details>

**Q18. Thiết kế authentication/authorization cho hệ thống gồm SPA, mobile app và 10 service backend.**
<details><summary>Đáp án</summary>

Authorization server tập trung với OIDC; SPA (qua BFF) và mobile dùng Authorization Code + PKCE; JWT ký bất đối xứng ngắn hạn, mỗi service tự verify; Client Credentials cho service-to-service.

Gateway validate JWT và rate limit, nhưng mỗi service vẫn là resource server tự verify (zero trust); `aud` riêng cho từng API; phân quyền thô bằng scope/role trong token, chi tiết (ownership) trong từng service; thu hồi bằng access token ngắn và refresh token rotation. Điểm cộng: giải thích vì sao vẫn verify ở từng service dù gateway đã verify (defense in depth).

</details>

---

## Bẫy kinh điển (tóm tắt)

1. **"JWT được mã hoá nên an toàn."** Sai: JWT chỉ được ký, ai cũng decode được payload. Nói đúng: "JWT chống sửa đổi, không chống đọc; không đặt dữ liệu nhạy cảm, cần bí mật thì dùng JWE."

2. **"API thì tắt CSRF cho gọn."** Sai nếu xác thực bằng session cookie hoặc JWT trong cookie, vì trình duyệt tự gửi cookie. Nói đúng: "Chỉ tắt khi token nằm ở header `Authorization`."

3. **Viết `hasRole("ROLE_ADMIN")` hoặc lưu authority `ADMIN` rồi dùng `hasRole("ADMIN")`.** `hasRole` tự thêm `ROLE_`; cách đầu báo lỗi, cách sau ra 403. Nói đúng: "`hasRole("ADMIN")` tương đương `hasAuthority("ROLE_ADMIN")`, dữ liệu phải có tiền tố."

4. **Sai thứ tự quy tắc URL.** Đặt `/api/**` permitAll trước `/api/admin/**` thì âm thầm mở trang admin, vì quy tắc đầu tiên khớp thắng. Nói đúng: "Cụ thể trước, chung sau, `anyRequest()` cuối cùng."

5. **"Đã có `@PreAuthorize` thì method luôn được kiểm tra."** Sai khi gọi nội bộ trong cùng class, vì method security chạy qua AOP proxy. Nói đúng: "Tách sang bean khác hoặc kiểm tra ở method public được gọi từ ngoài."

6. **`@ControllerAdvice` bắt `Exception`.** Nuốt `AccessDeniedException`, biến 403 thành 500. Nói đúng: "Ném lại hoặc xử lý riêng hai exception bảo mật."

7. **CORS `*` kèm credentials, hoặc phản chiếu Origin.** Trình duyệt từ chối `*` với credentials; phản chiếu Origin thì mở cho mọi trang độc. Nói đúng: "Liệt kê chính xác origin, hoặc `allowedOriginPatterns` có kiểm soát."

8. **Không kiểm tra `aud`/`iss`, hoặc access token sống 30 ngày.** Token phát cho service khác vẫn qua; token bị lộ dùng được cả tháng mà khó thu hồi. Nói đúng: "Kiểm tra chữ ký, `exp`, `iss`, `aud`, cố định thuật toán; access token 5–15 phút kèm refresh token có rotation."

---

## Checklist trước buổi phỏng vấn

- [ ] Vẽ được đường đi request qua `DelegatingFilterProxy` → `FilterChainProxy` → `SecurityFilterChain`, và giải thích vì sao cần cả ba.
- [ ] Phân biệt được authentication với authorization, và kể luồng `ProviderManager` → `DaoAuthenticationProvider` → `UserDetailsService` + `PasswordEncoder`.
- [ ] Giải thích được vì sao BCrypt chứ không phải SHA-256.
- [ ] Giải thích được `SecurityContextHolder` dùng ThreadLocal và vì sao `@Async` mất thông tin user.
- [ ] Viết được `SecurityFilterChain` bằng lambda DSL cho REST API JWT, và kể được các đổi tên từ Security 5 sang 6.
- [ ] Giải thích được 401 vs 403 và vai trò của `ExceptionTranslationFilter`, kể cả trường hợp anonymous.
- [ ] Giải thích được bẫy `ROLE_` với `hasRole`, thứ tự quy tắc URL, và hạn chế self-invocation của `@PreAuthorize`.
- [ ] So sánh được session với JWT stateless, HS256 với RS256, và nêu các claim phải kiểm tra khi verify.
- [ ] Thiết kế được access token + refresh token có rotation, và kể được các cách revoke JWT kèm trade-off.
- [ ] Phân biệt được OAuth2 với OIDC, access token với ID token, và giải thích PKCE để làm gì.
- [ ] Giải thích được CSRF (khi nào tắt được) và CORS (preflight, vì sao phải bật `http.cors()`).
