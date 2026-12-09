package com.tutorial.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phân quyền theo URL + method security, kiểm bằng post-processor {@code jwt()} của spring-security-test.
 * Xem 01-spring-security-jwt-oauth2.md, Phần 5.2-5.4.
 *
 * <p>{@code jwt()} bỏ qua bước giải mã token: nó đặt thẳng một {@code JwtAuthenticationToken} vào SecurityContext
 * với subject/authority ta chọn. Nhanh và không cần khóa - dùng để test LUẬT PHÂN QUYỀN. Còn việc ký/verify
 * token thật thì đã có LoginAndJwtFlowTest.
 * Lưu ý: khi gọi {@code .authorities(...)}, converter của SecurityConfig KHÔNG chạy; authority là đúng cái ta truyền.
 *
 * <p>Cách chạy: {@code mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=AuthorizationRulesTest}
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Đổi {@link #trader()} thành chỉ có {@code SCOPE_orders.read}: test đặt lệnh của trader chuyển 403.</li>
 *   <li>Trong SecurityConfig, đổi dòng admin thành {@code .hasAnyRole("ADMIN", "TRADER")}: test
 *       {@code admin_traderVao_bi403_adminVao_200} đỏ.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthorizationRulesTest {

    @Autowired
    MockMvc mvc;

    static JwtRequestPostProcessor trader(String name) {
        return jwt().jwt(j -> j.subject(name)).authorities(
                new SimpleGrantedAuthority("ROLE_TRADER"),
                new SimpleGrantedAuthority("SCOPE_orders.read"),
                new SimpleGrantedAuthority("SCOPE_orders.write"));
    }

    static JwtRequestPostProcessor trader() {
        return trader("alice");
    }

    static JwtRequestPostProcessor admin() {
        return jwt().jwt(j -> j.subject("root")).authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    static String placeBody() {
        return "{\"symbol\":\"FPT\",\"quantity\":100}";
    }

    @Test
    void trader_datLenh_201() throws Exception {
        mvc.perform(post("/api/orders").with(trader()).contentType(MediaType.APPLICATION_JSON).content(placeBody()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.owner").value("alice")); // owner lấy từ authentication.name = claim sub
    }

    @Test
    void scopeChiDoc_datLenh_403() throws Exception {
        var viewer = jwt().authorities(new SimpleGrantedAuthority("SCOPE_orders.read"));
        mvc.perform(post("/api/orders").with(viewer).contentType(MediaType.APPLICATION_JSON).content(placeBody()))
                .andExpect(status().isForbidden());
    }

    @Test
    void admin_traderVao_bi403_adminVao_200() throws Exception {
        mvc.perform(get("/api/admin/stats").with(trader())).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/stats").with(admin())).andExpect(status().isOk());
    }

    @Test
    void admin_khongToken_bi401_khongPhai403() throws Exception {
        // Anonymous bị AccessDenied -> ExceptionTranslationFilter coi là "chưa đăng nhập" -> entry point -> 401
        mvc.perform(get("/api/admin/stats")).andExpect(status().isUnauthorized());
    }

    @Test
    void idor_traderKhacXemLenh_bi403() throws Exception {
        String location = mvc.perform(post("/api/orders").with(trader("alice"))
                        .contentType(MediaType.APPLICATION_JSON).content(placeBody()))
                .andReturn().getResponse().getHeader("Location").replace("http://localhost", "");

        mvc.perform(get(location).with(trader("alice"))).andExpect(status().isOk());       // chủ lệnh
        mvc.perform(get(location).with(trader("bob"))).andExpect(status().isForbidden());  // cùng role, khác chủ -> @PostAuthorize chặn
        mvc.perform(get(location).with(admin())).andExpect(status().isOk());               // admin xem mọi lệnh
    }

    @Test
    void lenhKhongTonTai_404_khongBiNuotThanh500() throws Exception {
        mvc.perform(get("/api/orders/999999").with(trader())).andExpect(status().isNotFound());
    }
}
