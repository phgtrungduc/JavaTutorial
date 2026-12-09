package com.tutorial.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Role chỉ là authority có tiền tố {@code ROLE_}: {@code hasRole("ADMIN")} == {@code hasAuthority("ROLE_ADMIN")}.
 * Xem 01-spring-security-jwt-oauth2.md, Phần 5.2 "Role vs Authority" - nguồn gốc của rất nhiều lỗi 403 "khó hiểu".
 *
 * <p>{@code @WithMockUser} đặt một {@code UsernamePasswordAuthenticationToken} giả vào SecurityContext cho cả test
 * (không cần token, không cần mật khẩu). {@code roles = "ADMIN"} tự thêm tiền tố thành ROLE_ADMIN;
 * {@code authorities = "ADMIN"} thì giữ nguyên chuỗi "ADMIN".
 *
 * <p>Cách chạy: {@code mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=RoleVsAuthorityTest}
 *
 * <p>Thử chọc ngoáy: viết {@code @WithMockUser(roles = "ROLE_ADMIN")} - test lỗi ngay với IllegalArgumentException
 * (tham số roles không được bắt đầu bằng ROLE_ vì tiền tố được tự thêm), giống hasRole("ROLE_ADMIN") trong config.
 */
@SpringBootTest
@AutoConfigureMockMvc
class RoleVsAuthorityTest {

    @Autowired
    MockMvc mvc;

    @Test
    @WithMockUser(roles = "ADMIN") // -> authority "ROLE_ADMIN"
    void roles_ADMIN_vaoDuoc() throws Exception {
        mvc.perform(get("/api/me")).andExpect(jsonPath("$.authorities", contains("ROLE_ADMIN")));
        mvc.perform(get("/api/admin/stats")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(authorities = "ADMIN") // BẪY: DB lưu "ADMIN" không tiền tố, nhưng hasRole tìm "ROLE_ADMIN"
    void authority_ADMIN_khongTienTo_bi403() throws Exception {
        mvc.perform(get("/api/me")).andExpect(jsonPath("$.authorities", contains("ADMIN")));
        mvc.perform(get("/api/admin/stats")).andExpect(status().isForbidden()); // "rõ ràng là admin" mà vẫn 403
    }

    @Test
    @WithMockUser(authorities = "ROLE_ADMIN") // ghi tay đủ tiền tố thì tương đương roles = "ADMIN"
    void authority_ROLE_ADMIN_vaoDuoc() throws Exception {
        mvc.perform(get("/api/admin/stats")).andExpect(status().isOk());
    }

    @Test
    @WithAnonymousUser
    void anonymous_bi401() throws Exception {
        mvc.perform(get("/api/admin/stats")).andExpect(status().isUnauthorized());
    }
}
