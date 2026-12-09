package com.tutorial.springboot.app;

import com.tutorial.springboot.app.health.ExchangeGateway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Health indicator tùy biến xuất hiện trong {@code /actuator/health}; DOWN thì HTTP 503.
 *
 * <p>Xem {@code 05-spring-boot/01-spring-boot-auto-config.md}, Phần 8 (8.2 endpoint, 8.3 custom health indicator).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=ActuatorHealthTest}
 * (hoặc chạy ứng dụng thật rồi mở {@code http://localhost:8080/actuator/health}).
 *
 * <p><b>Kết quả mong đợi</b> (body JSON được {@code print()} ra console):
 * <pre>
 * {"status":"UP","components":{"db":{...},"diskSpace":{...},
 *   "exchangeConnection":{"status":"UP","details":{"exchange":"HOSE"}}, "ping":{...}}}
 * </pre>
 * Sau khi "rút dây" ({@code setConnected(false)}): status tổng hợp {@code DOWN}, HTTP 503. Load balancer/K8s đọc
 * mã 503 này để ngừng gửi traffic.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đặt {@code management.endpoint.health.show-details=never} (trong application.yml): chỉ còn {@code {"status":"UP"}}.</li>
 *   <li>Đổi tên class thành {@code ExchangeConnectionHealth}: tên component thành {@code exchangeConnectionHealth}
 *       (Boot chỉ bỏ hậu tố {@code HealthIndicator}).</li>
 *   <li>Thêm {@code management.endpoint.health.group.readiness.include=readinessState,exchangeConnection} rồi gọi
 *       {@code /actuator/health/readiness} (mục 8.4).</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class ActuatorHealthTest {

    @Autowired MockMvc mvc;
    @Autowired ExchangeGateway gateway;

    @AfterEach
    void reconnect() { gateway.setConnected(true); }   // context được cache và dùng chung, phải trả lại trạng thái

    @Test
    void ketNoiTot_healthUp() throws Exception {
        mvc.perform(get("/actuator/health"))
           .andDo(print())
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.status").value("UP"))
           .andExpect(jsonPath("$.components.exchangeConnection.status").value("UP"))
           .andExpect(jsonPath("$.components.exchangeConnection.details.exchange").value("HOSE"));
    }

    @Test
    void matKetNoiSan_healthDown_http503() throws Exception {
        gateway.setConnected(false);

        mvc.perform(get("/actuator/health"))
           .andExpect(status().isServiceUnavailable())
           .andExpect(jsonPath("$.status").value("DOWN"))
           .andExpect(jsonPath("$.components.exchangeConnection.details.reason").value("FIX session lost"));
    }
}
