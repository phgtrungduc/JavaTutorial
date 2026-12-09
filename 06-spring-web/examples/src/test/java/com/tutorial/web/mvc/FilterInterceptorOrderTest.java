package com.tutorial.web.mvc;

import com.tutorial.web.pipeline.ExecutionTrace;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Thứ tự chạy Filter -> Interceptor -> Controller, và khác biệt khi controller ném exception.
 * Xem 01-spring-mvc-rest-api.md, Phần 1.3 (luồng DispatcherServlet) và Phần 2.
 *
 * <p>Cách chạy: {@code mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=FilterInterceptorOrderTest},
 * nhìn console các dòng {@code [TRACE]} và {@code [KẾT QUẢ]}.
 *
 * <p>Kết quả mong đợi:
 * <pre>
 * Thành công: FILTER before, INTERCEPTOR preHandle, CONTROLLER, INTERCEPTOR postHandle, INTERCEPTOR afterCompletion, FILTER after
 * Lỗi 404   : FILTER before, INTERCEPTOR preHandle, CONTROLLER, INTERCEPTOR afterCompletion, FILTER after  (không có postHandle)
 * Body sai  : FILTER before, INTERCEPTOR preHandle, INTERCEPTOR afterCompletion, FILTER after (thân controller không chạy)
 * </pre>
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Đổi addPathPatterns trong WebConfig thành {@code "/admin/**"}: interceptor không còn chạy cho /api,
 *       Filter thì vẫn chạy cho mọi URL.</li>
 *   <li>Chạy app ({@code spring-boot:run}) và curl GET /api/v1/orders/1: dòng postHandle in {@code committed=true}
 *       - bằng chứng body đã ghi xong trước postHandle.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class FilterInterceptorOrderTest {

    @Autowired
    MockMvc mvc;

    @BeforeEach
    void reset() {
        ExecutionTrace.clear();
    }

    /** Chỉ giữ "loại" bước (2 từ đầu) để so sánh, bỏ chi tiết như thời gian, URI. */
    static List<String> kinds() {
        return ExecutionTrace.snapshot().stream()
                .map(s -> s.split(" ")[0] + " " + s.split(" ")[1])
                .toList();
    }

    @Test
    void requestThanhCong_filterBocNgoaiInterceptorBocController() throws Exception {
        String loc = mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"symbol":"TCB","side":"SELL","quantity":500,"price":23000}"""))
                .andReturn().getResponse().getHeader("Location");
        ExecutionTrace.clear();

        mvc.perform(get(loc.replace("http://localhost", "")).header("X-Request-Id", "req-123"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Request-Id", "req-123")); // filter gắn correlation id

        System.out.println("[KẾT QUẢ] " + String.join("  ->  ", ExecutionTrace.snapshot()));
        assertThat(kinds()).containsExactly(
                "FILTER before", "INTERCEPTOR preHandle", "CONTROLLER get",
                "INTERCEPTOR postHandle", "INTERCEPTOR afterCompletion", "FILTER after");
        assertThat(ExecutionTrace.snapshot().get(1)).contains("handler=OrderController#get"); // interceptor biết handler
    }

    @Test
    void controllerNemException_khongCoPostHandle_nhungVanCoAfterCompletion() throws Exception {
        mvc.perform(get("/api/v1/orders/424242")).andExpect(status().isNotFound());

        System.out.println("[KẾT QUẢ] " + String.join("  ->  ", ExecutionTrace.snapshot()));
        assertThat(kinds()).containsExactly(
                "FILTER before", "INTERCEPTOR preHandle", "CONTROLLER get",
                "INTERCEPTOR afterCompletion", "FILTER after");
    }

    @Test
    void bodySai_controllerKhongDuocGoi() throws Exception {
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        System.out.println("[KẾT QUẢ] " + String.join("  ->  ", ExecutionTrace.snapshot()));
        // @Valid chạy khi resolve tham số, tức SAU preHandle nhưng TRƯỚC thân method controller
        assertThat(kinds()).containsExactly(
                "FILTER before", "INTERCEPTOR preHandle", "INTERCEPTOR afterCompletion", "FILTER after");
    }
}
