package com.tutorial.security.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Phát hành access token JWT sau khi đăng nhập. Xem 01-spring-security-jwt-oauth2.md, Phần 7.2 (claim) và 7.4.
 *
 * <p>Payload ví dụ (decode base64url phần giữa token là đọc được - JWT chỉ KÝ, không MÃ HÓA):
 * <pre>
 * {"iss":"http://localhost:8081","sub":"trader","iat":...,"exp":...,"jti":"...",
 *  "roles":["TRADER"],"scope":"orders.read orders.write"}
 * </pre>
 * Role (ai bạn là) và scope (được làm gì) tách riêng để thấy rõ hasRole vs hasAuthority.
 *
 * <p>Thử chọc ngoáy: đổi TTL trong application.yml thành {@code 1s}, chạy app, login rồi đợi > 61 giây mới gọi
 * /api/me: 401 với {@code error="invalid_token"} (60s là clock skew mặc định của JwtTimestampValidator).
 */
@Service
public class TokenService {

    private final JwtEncoder encoder;
    private final String issuer;
    private final Duration ttl;

    public TokenService(JwtEncoder encoder,
                        @Value("${demo.jwt.issuer}") String issuer,
                        @Value("${demo.jwt.ttl}") Duration ttl) {
        this.encoder = encoder;
        this.issuer = issuer;
        this.ttl = ttl;
    }

    public String issue(Authentication auth) {
        Instant now = Instant.now();
        List<String> roles = auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring("ROLE_".length())) // claim "roles" không có tiền tố; converter sẽ thêm lại
                .toList();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(auth.getName())
                .issuedAt(now)
                .expiresAt(now.plus(ttl))                // access token ngắn hạn vì khó thu hồi (Phần 7.5-7.6)
                .id(UUID.randomUUID().toString())        // jti: dùng cho blacklist nếu cần revoke
                .claim("roles", roles)
                .claim("scope", String.join(" ", scopesFor(roles)))
                .build();
        // PHẢI ghi rõ HS256: JwsHeader mặc định của NimbusJwtEncoder là RS256, sẽ không tìm thấy khóa RSA.
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public long ttlSeconds() {
        return ttl.toSeconds();
    }

    /** Ánh xạ role -> scope (thực tế do Authorization Server cấu hình). */
    static Set<String> scopesFor(List<String> roles) {
        Set<String> scopes = new LinkedHashSet<>();
        if (roles.contains("VIEWER") || roles.contains("TRADER")) scopes.add("orders.read");
        if (roles.contains("TRADER")) scopes.add("orders.write");
        return scopes;
    }
}
