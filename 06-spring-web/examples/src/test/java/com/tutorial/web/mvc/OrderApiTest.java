package com.tutorial.web.mvc;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * ResponseEntity + status code đúng + ProblemDetail + pagination, kiểm bằng MockMvc.
 * Xem 01-spring-mvc-rest-api.md, Phần 4 (status code), Phần 6 (ProblemDetail), Phần 7.5 (pagination).
 *
 * <p>Cách chạy: {@code mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=OrderApiTest}
 * hoặc bấm Run cạnh tên class trong IntelliJ.
 *
 * <p>MockMvc: gọi DispatcherServlet thật (có filter, interceptor, converter, advice) nhưng KHÔNG mở cổng
 * mạng - nhanh, và vẫn kiểm được gần như toàn bộ tầng web.
 *
 * <p>Kết quả mong đợi: tất cả xanh. Lỗi 404/409/400/500 đều có {@code Content-Type: application/problem+json}.
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Thêm {@code .andDo(print())} (import MockMvcResultHandlers.print) vào một test để xem toàn bộ
 *       request/response trên console.</li>
 *   <li>Đổi {@code size=2} thành {@code size=1000} trong {@link #search_phanTrangVaSort}: size bị chặn về 100
 *       (MAX_PAGE_SIZE) - xem jsonPath $.size.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class OrderApiTest {

    @Autowired
    MockMvc mvc;

    static String body(String symbol, int qty, String price) {
        return """
                {"symbol":"%s","side":"BUY","quantity":%d,"price":%s}""".formatted(symbol, qty, price);
    }

    /** Đặt lệnh, trả về id lấy từ header Location. */
    long placeOrder(String symbol, int qty, String price) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(body(symbol, qty, price)))
                .andExpect(status().isCreated()).andReturn();
        String location = r.getResponse().getHeader("Location");
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    @Test
    void place_tra201VaLocation() throws Exception {
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .content(body("FPT", 200, "120000")))
                .andExpect(status().isCreated())                                       // 201, không phải 200
                .andExpect(header().string("Location", matchesPattern("http://localhost/api/v1/orders/\\d+")))
                .andExpect(jsonPath("$.status").value("NEW"))
                .andExpect(jsonPath("$.symbol").value("FPT"));
    }

    @Test
    void get_khongTonTai_tra404ProblemDetail() throws Exception {
        mvc.perform(get("/api/v1/orders/999999"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Order not found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.instance").value("/api/v1/orders/999999")) // Spring tự điền
                .andExpect(jsonPath("$.orderId").value(999999));                   // field mở rộng
    }

    @Test
    void cancel_haiLan_lanHaiTra409() throws Exception {
        long id = placeOrder("VNM", 100, "65000");
        mvc.perform(post("/api/v1/orders/{id}/cancellation", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(post("/api/v1/orders/{id}/cancellation", id))
                .andExpect(status().isConflict())                       // request hợp lệ nhưng xung đột trạng thái
                .andExpect(jsonPath("$.detail").value(containsString("CANCELLED")));
    }

    @Test
    void search_phanTrangVaSort() throws Exception {
        // HPG chỉ dùng trong test này để không lẫn với lệnh của test khác (context Spring dùng chung)
        for (String price : new String[]{"30000", "28000", "29000", "27000", "31000"}) {
            placeOrder("HPG", 100, price);
        }
        // Trang thứ 2 (page=1, đếm từ 0), mỗi trang 2 phần tử, giá tăng dần: 27000 28000 | 29000 30000 | 31000
        mvc.perform(get("/api/v1/orders").param("symbol", "HPG")
                        .param("page", "1").param("size", "2").param("sort", "price,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].price").value(29000))
                .andExpect(jsonPath("$.content[1].price").value(30000))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3));
    }

    @Test
    void search_sortFieldKhongTrongWhitelist_tra400() throws Exception {
        mvc.perform(get("/api/v1/orders").param("sort", "password,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value(containsString("not allowed")));
    }

    @Test
    void boom_tra500KhongLoChiTiet() throws Exception {
        mvc.perform(get("/api/v1/orders/boom"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.detail").value("Unexpected error"))
                .andExpect(content().string(not(containsString("password")))); // chi tiết chỉ nằm trong log server
    }

    @Test
    void fillRequest_tra202Accepted() throws Exception {
        long id = placeOrder("MWG", 300, "50000");
        mvc.perform(post("/api/v1/orders/{id}/fill-request", id))
                .andExpect(status().isAccepted());
    }
}
