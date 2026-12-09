# 08-spring-security: code mẫu

Module này là một REST API đặt lệnh được bảo vệ theo kiểu **Spring Security 6**: bean `SecurityFilterChain` với lambda DSL (không còn `WebSecurityConfigurerAdapter`), **stateless JWT** qua `spring-boot-starter-oauth2-resource-server`, endpoint `/auth/login` tự cấp token cho user in-memory (mật khẩu BCrypt), phân quyền theo URL và theo method (`@PreAuthorize`/`@PostAuthorize`), CORS, và lý do tắt CSRF. Mọi hành vi 401/403/200 đều được chứng minh bằng test (`spring-security-test`).

> **Khóa JWT trong `application.yml` là KHÓA DEMO**, công khai trên git, chỉ để học. Không bao giờ dùng cho môi trường thật. Production: lấy secret từ Vault/KMS/biến môi trường, hoặc tốt hơn là dùng Authorization Server (Keycloak, Entra ID...) ký RS256, resource server chỉ giữ public key.

```bash
# Chạy toàn bộ test (khoảng 26 test)
mvn -q -f 08-spring-security/examples/pom.xml test

# Chạy một class
mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=RoleVsAuthorityTest

# Chạy app thật trên cổng 8081 (Ctrl+C để dừng)
mvn -f 08-spring-security/examples/pom.xml spring-boot:run
```

Trong IntelliJ: mở `pom.xml` ở thư mục gốc repo, bấm Run cạnh class test hoặc cạnh `main` của `SecurityExamplesApplication`.

User demo (in-memory, mật khẩu lưu dạng hash BCrypt):

| User / mật khẩu | Role | Scope trong token | Được làm gì |
|---|---|---|---|
| `viewer` / `viewer123` | VIEWER | `orders.read` | Xem lệnh của mình; đặt lệnh thì 403 |
| `trader` / `trader123` | TRADER | `orders.read orders.write` | Đặt và xem lệnh của mình; vào `/api/admin` thì 403 |
| `admin` / `admin123` | ADMIN, TRADER | `orders.read orders.write` | Mọi thứ, kể cả xem lệnh người khác |

## Vì sao HS256 mà không phải RS256 như trong file .md

File `.md` (Phần 7.4) dùng RS256 với cặp khóa RSA. Ở đây app **vừa phát hành vừa verify** token (kiểu monolith), nên HS256 với một secret là đủ và gọn hơn: `NimbusJwtEncoder(new ImmutableSecret<>(key))` để ký, `NimbusJwtDecoder.withSecretKey(key).macAlgorithm(HS256)` để verify. Điểm cần nhớ khi phỏng vấn: với HS256, **ai verify được thì cũng ký được**, nên khi có nhiều service cần verify thì chuyển sang RS256/ES256 (Phần 7.3).

## Danh sách ví dụ

Code chính ở `src/main/java/com/tutorial/security`, test ở `src/test/java/com/tutorial/security`.

| File / Class | Minh họa gì | Phần trong `01-spring-security-jwt-oauth2.md` | Lệnh chạy |
|---|---|---|---|
| `config/SecurityConfig` | `SecurityFilterChain` lambda DSL, `csrf.disable`, `STATELESS`, `authorizeHttpRequests` theo thứ tự, map claim `roles` + `scope` thành authority, CORS, BCrypt, user in-memory, `AuthenticationManager` | Phần 2.4, 2.5, 4.2, 4.3, 5.3, 9 | (dùng trong mọi test) |
| `config/JwtConfig` | `JwtEncoder`/`JwtDecoder` HS256, cố định thuật toán, kiểm `iss` | Phần 7.3, 7.4 | (dùng trong `LoginAndJwtFlowTest`) |
| `auth/AuthController`, `auth/TokenService` | `/auth/login` qua `AuthenticationManager`, phát JWT có `iss/sub/iat/exp/jti/roles/scope` | Phần 2.3, 2.6, 7.2, 7.4 | `spring-boot:run` + curl |
| `order/OrderService` | `@PreAuthorize` theo scope/role, `@PostAuthorize` chống IDOR, lỗ hổng self-invocation cố ý | Phần 3, 5.4 | `-Dtest=MethodSecurityTest` |
| `api/DemoEndpoints` | `/api/me` in ra authority thực tế của token (công cụ gỡ lỗi 403), endpoint công khai, endpoint admin | Phần 5.2 | curl `/api/me` |
| `LoginAndJwtFlowTest` | Luồng thật: login, token 3 phần, decode payload không cần khóa; 401 khi thiếu token / sửa payload / hết hạn / sai issuer; 403 khi thiếu scope | Phần 4.3 (401 vs 403), 7.2, 7.3 | `-Dtest=LoginAndJwtFlowTest` |
| `AuthorizationRulesTest` | Post-processor `jwt()`: scope đọc mà đặt lệnh thì 403, trader vào admin thì 403, anonymous thì 401, IDOR (bob xem lệnh của alice thì 403) | Phần 5.2-5.4 | `-Dtest=AuthorizationRulesTest` |
| `RoleVsAuthorityTest` | `@WithMockUser(roles="ADMIN")` vào được; `authorities="ADMIN"` (thiếu `ROLE_`) bị 403 | Phần 5.2 | `-Dtest=RoleVsAuthorityTest` |
| `MethodSecurityTest` | Gọi thẳng service: không có user thì `AuthenticationCredentialsNotFoundException`, thiếu quyền thì `AccessDeniedException`, self-invocation bỏ qua `@PreAuthorize` | Phần 3, 5.4 | `-Dtest=MethodSecurityTest` |
| `CorsAndCsrfTest` | Preflight từ origin được phép trả 200 dù không có token, origin lạ thì 403; POST bằng Bearer không cần CSRF token | Phần 9.1, 9.2 | `-Dtest=CorsAndCsrfTest` |

## Gọi thử bằng curl

Chạy `mvn -f 08-spring-security/examples/pom.xml spring-boot:run`, rồi ở terminal khác (Git Bash):

```bash
# 1. Đăng nhập, lấy token
TOKEN=$(curl -s -X POST localhost:8081/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"trader","password":"trader123"}' | sed -E 's/.*"accessToken":"([^"]+)".*/\1/')
echo $TOKEN    # dán vào jwt.io để thấy payload đọc được mà không cần khóa

# 2. Xem token được map thành authority nào: ROLE_TRADER, SCOPE_orders.read, SCOPE_orders.write
curl -s localhost:8081/api/me -H "Authorization: Bearer $TOKEN"

# 3. 401: không có token (header WWW-Authenticate: Bearer)
curl -i localhost:8081/api/me

# 4. 403: trader vào trang admin (đã biết là ai nhưng thiếu quyền)
curl -i localhost:8081/api/admin/stats -H "Authorization: Bearer $TOKEN"

# 5. 201: trader đặt lệnh
curl -i -X POST localhost:8081/api/orders -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -d '{"symbol":"FPT","quantity":100}'

# 6. Sai mật khẩu -> 401
curl -i -X POST localhost:8081/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"trader","password":"sai"}'

# 7. Preflight CORS từ SPA ở localhost:3000 -> 200 kèm Access-Control-Allow-Origin
curl -i -X OPTIONS localhost:8081/api/orders -H 'Origin: http://localhost:3000' \
  -H 'Access-Control-Request-Method: POST'

# 8. Endpoint công khai, không cần token
curl localhost:8081/api/market/prices
```

Muốn xem từng filter của Spring Security xử lý request ra sao, đổi `logging.level.org.springframework.security` trong `application.yml` thành `TRACE` rồi gọi lại một lệnh curl. Rất đáng xem một lần.

## Thứ tự gợi ý và thí nghiệm nổi bật nhất

1. **`LoginAndJwtFlowTest`**: đọc payload in ra console. JWT chỉ được ký, không được mã hóa. Thử: sửa 1 ký tự ở phần chữ ký thay vì payload, vẫn 401.
2. **`RoleVsAuthorityTest`**: đây là lỗi 403 "khó hiểu" kinh điển. Thử viết `@WithMockUser(roles = "ROLE_ADMIN")`, test lỗi ngay vì tiền tố được tự thêm.
3. **`AuthorizationRulesTest`**: thêm `requestMatchers("/api/**").authenticated()` ngay trước dòng admin trong `SecurityConfig`, trader vào được `/api/admin` (quy tắc khớp đầu tiên thắng).
4. **`MethodSecurityTest`**: đặt `@PreAuthorize("hasRole('ADMIN')")` lên `emergencyCancelAll`, test self-invocation đỏ vì giờ trader bị chặn. Đây là cách sửa lỗ hổng.
5. **`CorsAndCsrfTest`**: xóa `csrf.disable()` trong `SecurityConfig`, POST bằng Bearer token chuyển 403 vì thiếu CSRF token.

Ghi chú: module phụ thuộc Spring nên không chạy file lẻ bằng `java X.java` được; hãy chạy qua Maven hoặc IntelliJ.
