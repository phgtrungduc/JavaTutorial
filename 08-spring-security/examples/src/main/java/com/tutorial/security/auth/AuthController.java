package com.tutorial.security.auth;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Login API tự viết bằng JSON: xác thực username/password qua {@link AuthenticationManager} rồi cấp JWT.
 * Xem 01-spring-security-jwt-oauth2.md, Phần 2.3 (luồng xác thực) và Phần 2.6.
 *
 * <p>Luồng: {@code UsernamePasswordAuthenticationToken.unauthenticated} -> ProviderManager ->
 * DaoAuthenticationProvider -> UserDetailsService.loadUserByUsername -> BCrypt matches -> Authentication đã xác thực.
 *
 * <p>Lưu ý bảo mật: sai user hay sai mật khẩu đều trả CÙNG một thông báo (chống dò username). Spring cũng
 * mặc định đổi UsernameNotFoundException thành BadCredentialsException ({@code hideUserNotFoundExceptions}).
 * Production nên có rate limit / khóa tạm sau N lần sai, và ưu tiên Authorization Server chuẩn thay vì tự viết.
 *
 * <p>Thử chọc ngoáy: bỏ khối try/catch - sai mật khẩu vẫn ra 401, nhưng do ExceptionTranslationFilter bắt
 * BadCredentialsException và gọi entry point của resource server (body rỗng, header WWW-Authenticate).
 */
@RestController
@RequestMapping("/auth")
public class AuthController {

    public record LoginRequest(@NotBlank String username, @NotBlank String password) {}

    public record TokenResponse(String accessToken, String tokenType, long expiresIn) {}

    private final AuthenticationManager authenticationManager;
    private final TokenService tokenService;

    public AuthController(AuthenticationManager authenticationManager, TokenService tokenService) {
        this.authenticationManager = authenticationManager;
        this.tokenService = tokenService;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody LoginRequest req) {
        try {
            Authentication auth = authenticationManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(req.username(), req.password()));
            return ResponseEntity.ok(new TokenResponse(tokenService.issue(auth), "Bearer", tokenService.ttlSeconds()));
        } catch (AuthenticationException e) {
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Invalid username or password");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(pd);
        }
    }
}
