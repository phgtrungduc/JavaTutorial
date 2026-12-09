package com.tutorial.security.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * Ký và verify JWT bằng HS256 (HMAC-SHA256, khóa đối xứng). Xem 01-spring-security-jwt-oauth2.md,
 * Phần 7.3 (HS256 vs RS256) và Phần 7.4 (JwtEncoder/JwtDecoder).
 *
 * <p><b>KHÓA DEMO</b> nằm trong application.yml, công khai trên git - chỉ để học. File .md dùng RS256 (cặp khóa);
 * ở đây dùng HS256 cho gọn vì app vừa phát hành vừa verify token (kiểu monolith). Nhược điểm cố hữu của HS256:
 * ai verify được thì cũng KÝ được, nên không chia secret cho service khác.
 *
 * <p>Vì có bean {@link JwtDecoder}, Spring Boot không cần {@code spring.security.oauth2.resourceserver.jwt.*};
 * {@code oauth2ResourceServer().jwt()} dùng bean này để verify mọi header {@code Authorization: Bearer}.
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Rút secret còn 16 ký tự: app không khởi động được (IllegalStateException bên dưới) - HS256 cần >= 256 bit.
 *       Nimbus cũng tự từ chối ký với khóa ngắn (KeyLengthException).</li>
 *   <li>Bỏ {@code setJwtValidator(...)}: token có {@code iss} lạ vẫn được chấp nhận (chỉ còn kiểm exp/nbf).
 *       Test {@code LoginAndJwtFlowTest.tokenSaiIssuer_bi401} sẽ đỏ.</li>
 * </ul>
 */
@Configuration
public class JwtConfig {

    @Bean
    SecretKey jwtSecretKey(@Value("${demo.jwt.secret}") String secret) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("HS256 secret phải >= 32 byte (256 bit), hiện có " + bytes.length);
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey key, @Value("${demo.jwt.issuer}") String issuer) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key)
                .macAlgorithm(MacAlgorithm.HS256) // CỐ ĐỊNH thuật toán: chống "alg: none" và algorithm confusion
                .build();
        // Mặc định đã kiểm exp/nbf (lệch đồng hồ cho phép 60s); thêm kiểm iss. Có audience thì kiểm cả aud.
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuer));
        return decoder;
    }
}
