package com.tutorial.security;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * REST API đặt lệnh được bảo vệ bằng JWT stateless. Xem 08-spring-security/01-spring-security-jwt-oauth2.md.
 *
 * <p>Thành phần:
 * <ul>
 *   <li>{@code config/SecurityConfig}: SecurityFilterChain lambda DSL, phân quyền URL, CORS, user in-memory + BCrypt
 *       (Phần 2, 4, 5.3, 9).</li>
 *   <li>{@code config/JwtConfig}: JwtEncoder/JwtDecoder HS256 với khóa DEMO (Phần 7.3, 7.4).</li>
 *   <li>{@code auth/AuthController}: POST /auth/login cấp access token (Phần 2.6).</li>
 *   <li>{@code order/OrderService}: method security @PreAuthorize/@PostAuthorize, IDOR, self-invocation (Phần 5.4).</li>
 * </ul>
 *
 * <p><b>Cách chạy</b>: {@code mvn -f 08-spring-security/examples/pom.xml spring-boot:run} (cổng 8081),
 * rồi theo các lệnh curl trong README.md. User demo: viewer/viewer123, trader/trader123, admin/admin123.
 */
@SpringBootApplication
public class SecurityExamplesApplication {
    public static void main(String[] args) {
        SpringApplication.run(SecurityExamplesApplication.class, args);
    }
}
