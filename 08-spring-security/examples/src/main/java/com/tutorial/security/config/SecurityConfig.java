package com.tutorial.security.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.ArrayList;
import java.util.List;

/**
 * Cấu hình Spring Security 6 kiểu mới: bean {@link SecurityFilterChain} + lambda DSL
 * (WebSecurityConfigurerAdapter đã bị XÓA từ Security 6). Xem 01-spring-security-jwt-oauth2.md, Phần 4.2-4.3.
 *
 * <p>Ma trận quyền của API (đọc cùng các test):
 * <pre>
 * POST /auth/login            : ai cũng gọi được (permitAll)
 * GET  /api/market/**         : ai cũng gọi được
 * /api/admin/**               : hasRole("ADMIN")  == authority "ROLE_ADMIN"
 * POST /api/orders/**         : hasAuthority("SCOPE_orders.write")
 * còn lại                     : authenticated()   (deny by default)
 * + method security trong OrderService (@PreAuthorize/@PostAuthorize)
 * </pre>
 * 401 = chưa xác thực (không/sai/hết hạn token), 403 = đã biết là ai nhưng thiếu quyền. Cả hai do
 * {@code ExceptionTranslationFilter} điều phối; resource server cài sẵn entry point/handler trả header
 * {@code WWW-Authenticate: Bearer ...} theo RFC 6750.
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Thêm dòng {@code requestMatchers("/api/**").authenticated()} ngay TRƯỚC dòng admin: TRADER vào được /api/admin
 *       vì quy tắc khớp đầu tiên thắng (Phần 5.3). Test {@code AuthorizationRulesTest} đỏ.</li>
 *   <li>Đổi {@code hasRole("ADMIN")} thành {@code hasRole("ROLE_ADMIN")}: app không khởi động được - Security 6 cấm
 *       tham số hasRole bắt đầu bằng ROLE_.</li>
 *   <li>Bỏ {@code csrf.disable()}: POST /auth/login và POST /api/orders đều bị 403 vì thiếu CSRF token (CsrfFilter
 *       đứng trước bước xác thực Bearer). Tắt được vì CSRF chỉ là mối lo khi trình duyệt TỰ gửi credential
 *       (cookie); header Bearer thì trình duyệt không tự gửi (Phần 9.1). Test {@code CorsAndCsrfTest} đỏ.</li>
 *   <li>Bỏ {@code .requestMatchers("/error").permitAll()}: lỗi 400 của /auth/login (body sai) biến thành 401, vì
 *       request forward sang /error cũng bị kiểm quyền (Phần 5.3).</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity // bật @PreAuthorize/@PostAuthorize (thay @EnableGlobalMethodSecurity cũ)
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())                         // API stateless, token ở header -> không có CSRF
            .cors(Customizer.withDefaults())                      // dùng bean corsConfigurationSource bên dưới
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS)) // không JSESSIONID
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/auth/login", "/error").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/market/**").permitAll()
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/orders/**").hasAuthority("SCOPE_orders.write")
                .anyRequest().authenticated())
            .oauth2ResourceServer(rs -> rs.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter())));
        return http.build();
    }

    /**
     * Mặc định resource server chỉ map claim "scope"/"scp" thành SCOPE_xxx. Token của ta có thêm claim "roles"
     * (["TRADER"]) nên map thêm thành ROLE_TRADER. Kết quả một token: [SCOPE_orders.read, SCOPE_orders.write, ROLE_TRADER].
     */
    static JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter(); // scope -> SCOPE_
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            List<GrantedAuthority> all = new ArrayList<>(scopes.convert(jwt));
            all.addAll(roles.convert(jwt));
            return all;
        });
        return converter;
    }

    /**
     * CORS phải cấu hình ở tầng Security ({@code http.cors}), vì preflight OPTIONS không mang token: nếu để
     * Spring MVC (@CrossOrigin) xử lý, Security đã chặn 401 trước khi tới MVC (Phần 9.2).
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration cfg = new CorsConfiguration();
        cfg.setAllowedOrigins(List.of("http://localhost:3000"));  // SPA dev server; KHÔNG dùng "*" kèm credentials
        cfg.setAllowedMethods(List.of("GET", "POST", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        cfg.setMaxAge(3600L);                                       // trình duyệt cache kết quả preflight 1 giờ
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cfg);
        return source;
    }

    /** BCrypt: chậm có chủ đích + salt ngẫu nhiên trong mỗi hash (Phần 2.5). Strength mặc định 10. */
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    /** User in-memory cho demo; thật thì UserDetailsService đọc DB (Phần 2.4). Mật khẩu lưu dạng hash BCrypt. */
    @Bean
    UserDetailsService users(PasswordEncoder encoder) {
        return new InMemoryUserDetailsManager(
                User.withUsername("viewer").password(encoder.encode("viewer123")).roles("VIEWER").build(),
                User.withUsername("trader").password(encoder.encode("trader123")).roles("TRADER").build(),
                User.withUsername("admin").password(encoder.encode("admin123")).roles("ADMIN", "TRADER").build());
    }

    /** AuthenticationManager do Boot dựng từ UserDetailsService + PasswordEncoder (DaoAuthenticationProvider). */
    @Bean
    AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
        return config.getAuthenticationManager();
    }
}
