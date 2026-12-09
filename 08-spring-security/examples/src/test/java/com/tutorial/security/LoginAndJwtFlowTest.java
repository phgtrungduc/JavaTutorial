package com.tutorial.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Luồng thật từ đầu tới cuối: login (BCrypt) -> nhận JWT -> gọi API bằng {@code Authorization: Bearer}.
 * Không dùng mock: token do TokenService ký thật và được NimbusJwtDecoder verify thật.
 * Xem 01-spring-security-jwt-oauth2.md, Phần 2.3, 2.6, 4.3 ("401 và 403 được sinh ra ở đâu?"), 7.2-7.4.
 *
 * <p>Cách chạy: {@code mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=LoginAndJwtFlowTest}
 *
 * <p>Kết quả mong đợi: login đúng -> 200 + token 3 phần; mọi trường hợp token thiếu/sửa/hết hạn/sai issuer -> 401
 * với header {@code WWW-Authenticate: Bearer ...}; viewer đăng lệnh -> 403 (biết là ai nhưng thiếu scope).
 * Console in payload token đã decode - để thấy JWT chỉ được KÝ chứ không MÃ HÓA.
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Dán token in ra console vào jwt.io: đọc được hết claim mà không cần khóa.</li>
 *   <li>Trong {@link #tokenBiSua_bi401}, thay vì sửa payload hãy sửa 1 ký tự ở phần chữ ký: vẫn 401.</li>
 *   <li>Đổi secret trong application.yml rồi chạy lại: mọi test vẫn xanh (token được ký và verify bằng cùng khóa mới) -
 *       nhưng token phát ra trước khi đổi khóa sẽ hết hiệu lực ngay: đó là "rotation" thô sơ của HS256.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class LoginAndJwtFlowTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JwtEncoder encoder;

    String login(String user, String pass) throws Exception {
        String body = mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"%s\",\"password\":\"%s\"}".formatted(user, pass)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("accessToken").asText();
    }

    static String bearer(String token) {
        return "Bearer " + token;
    }

    @Test
    void loginDung_nhanToken_goiApiDuoc() throws Exception {
        String token = login("trader", "trader123");
        String[] parts = token.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        System.out.println("[KẾT QUẢ] token = " + token);
        System.out.println("[KẾT QUẢ] payload decode bằng base64, KHÔNG cần khóa: " + payload);

        mvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("trader"))
                .andExpect(jsonPath("$.type").value("JwtAuthenticationToken"))
                .andExpect(jsonPath("$.authorities", hasItems("ROLE_TRADER", "SCOPE_orders.read", "SCOPE_orders.write")));
    }

    @Test
    void saiMatKhau_bi401() throws Exception {
        mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"trader\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Invalid username or password"));
    }

    @Test
    void khongCoToken_bi401_kemWwwAuthenticate() throws Exception {
        mvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
    }

    @Test
    void tokenBiSua_bi401() throws Exception {
        String token = login("viewer", "viewer123");
        String[] p = token.split("\\.");
        // Kẻ xấu tự nâng quyền: sửa payload thành roles ADMIN, giữ nguyên chữ ký cũ
        String forgedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                new String(Base64.getUrlDecoder().decode(p[1]), StandardCharsets.UTF_8)
                        .replace("\"VIEWER\"", "\"ADMIN\"").getBytes(StandardCharsets.UTF_8));
        String forged = p[0] + "." + forgedPayload + "." + p[2];

        mvc.perform(get("/api/admin/stats").header(HttpHeaders.AUTHORIZATION, bearer(forged)))
                .andExpect(status().isUnauthorized())   // chữ ký không khớp -> chưa xác thực, không phải 403
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("invalid_token")));
    }

    @Test
    void tokenHetHan_bi401() throws Exception {
        Instant past = Instant.now().minusSeconds(3600);
        String expired = sign(JwtClaimsSet.builder().issuer("http://localhost:8081").subject("trader")
                .issuedAt(past).expiresAt(past.plusSeconds(60)).claim("roles", List.of("TRADER")).build());

        mvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION, bearer(expired)))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("expired")));
    }

    @Test
    void tokenSaiIssuer_bi401() throws Exception {
        // Chữ ký hợp lệ (cùng khóa) nhưng iss lạ -> validator iss từ chối
        String token = sign(JwtClaimsSet.builder().issuer("https://evil.example.com").subject("trader")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(600)).build());

        mvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void viewerDatLenh_bi403_viThieuScope() throws Exception {
        String token = login("viewer", "viewer123"); // scope chỉ có orders.read
        mvc.perform(post("/api/orders").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"symbol\":\"FPT\",\"quantity\":100}"))
                .andExpect(status().isForbidden())      // đã biết là viewer, nhưng không có SCOPE_orders.write
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, containsString("insufficient_scope")));
    }

    @Test
    void endpointCongKhai_khongCanToken() throws Exception {
        mvc.perform(get("/api/market/prices")).andExpect(status().isOk());
    }

    private String sign(JwtClaimsSet claims) {
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
