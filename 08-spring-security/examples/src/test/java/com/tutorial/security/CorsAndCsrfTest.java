package com.tutorial.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CORS (preflight) và CSRF trong API stateless. Xem 01-spring-security-jwt-oauth2.md, Phần 9.1 và 9.2.
 *
 * <p>CORS: trình duyệt gửi preflight {@code OPTIONS} kèm {@code Origin}, {@code Access-Control-Request-Method}
 * (KHÔNG kèm token). CorsFilter của Security trả lời trước khi tới bước xác thực - nên preflight hợp lệ nhận 200
 * dù không có token, còn origin lạ bị 403 "Invalid CORS request". Nhớ: CORS là cơ chế của TRÌNH DUYỆT bảo vệ
 * người dùng, không phải cơ chế xác thực của server - curl/Postman không bị CORS chặn.
 *
 * <p>CSRF: đã tắt vì token nằm ở header Authorization, trình duyệt không tự đính kèm như cookie.
 *
 * <p>Cách chạy: {@code mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=CorsAndCsrfTest}
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Đổi {@code .cors(Customizer.withDefaults())} thành {@code .cors(c -> c.disable())} trong SecurityConfig: preflight
 *       từ localhost:3000 bị 401 (không có token) - đúng triệu chứng "đã có @CrossOrigin mà vẫn lỗi CORS".</li>
 *   <li>Xóa {@code csrf.disable()}: {@link #csrfDaTat_postBangBearerKhongCanCsrfToken} chuyển 403.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class CorsAndCsrfTest {

    @Autowired
    MockMvc mvc;

    @Test
    void preflight_tuOriginDuocPhep_200() throws Exception {
        mvc.perform(options("/api/orders")
                        .header(HttpHeaders.ORIGIN, "http://localhost:3000")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_MAX_AGE, "3600"));
    }

    @Test
    void preflight_tuOriginLa_403() throws Exception {
        mvc.perform(options("/api/orders")
                        .header(HttpHeaders.ORIGIN, "https://evil.example.com")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isForbidden());
    }

    @Test
    void requestThuong_tuOriginDuocPhep_coHeaderAllowOrigin() throws Exception {
        mvc.perform(get("/api/market/prices").header(HttpHeaders.ORIGIN, "http://localhost:3000"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3000"));
    }

    @Test
    void csrfDaTat_postBangBearerKhongCanCsrfToken() throws Exception {
        // Không có .with(csrf()) mà vẫn 201: CsrfFilter không chạy vì đã tắt
        mvc.perform(post("/api/orders")
                        .with(jwt().authorities(new SimpleGrantedAuthority("SCOPE_orders.write")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"symbol\":\"FPT\",\"quantity\":100}"))
                .andExpect(status().isCreated());
    }
}
