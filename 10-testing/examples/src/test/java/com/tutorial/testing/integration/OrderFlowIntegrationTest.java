package com.tutorial.testing.integration;

import com.tutorial.testing.order.OrderEventPublisher;
import com.tutorial.testing.order.RiskClient;
import com.tutorial.testing.order.RiskClient.RiskDecision;
import com.tutorial.testing.order.TradeOrder;
import com.tutorial.testing.order.TradeOrderRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration test {@code @SpringBootTest} + MockMvc: nạp TOÀN BỘ ứng dụng (controller → service → JPA → H2 thật),
 * chỉ thay những gì nằm ngoài ranh giới hệ thống.
 *
 * <p>Xem {@code 10-testing/01-testing-junit-mockito-spring.md}, Phần 5 (5.1 vì sao cần, 5.2 {@code @SpringBootTest}),
 * Phần 6 (6.2 cơ chế Bean Override, 6.3 context caching), Phần 7.2 (vì sao KHÔNG gắn {@code @Transactional} ở đây).
 *
 * <p>Ba kiểu Bean Override của Spring Framework 6.2 trong cùng một test:
 * <ul>
 *   <li>{@code @TestBean Clock clock}: thay bean {@code Clock} bằng object do method static cùng tên {@code clock()}
 *       tạo ra: đóng băng thời gian vào giữa phiên giao dịch.</li>
 *   <li>{@code @MockitoBean RiskClient}: hệ thống rủi ro bên ngoài → mock.</li>
 *   <li>{@code @MockitoSpyBean OrderEventPublisher}: giữ bean thật nhưng ghi lại tương tác để verify.</li>
 * </ul>
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 10-testing/examples/pom.xml test -Dtest=OrderFlowIntegrationTest}
 *
 * <p><b>Kết quả mong đợi:</b> POST tạo lệnh, đọc lại bằng GET và bằng repository (dữ liệu nằm thật trong H2);
 * {@code createdAt} đúng bằng giờ đã đóng băng; khi rủi ro từ chối thì 422 và DB không có dòng nào.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Xóa field {@code @TestBean Clock clock} và method {@code clock()}: test chỉ pass nếu bạn chạy trong giờ giao dịch
 *       thật, ngoài giờ sẽ nhận 422. Đây là ví dụ thật của test phụ thuộc giờ hệ thống.</li>
 *   <li>Gắn {@code @Transactional} lên class và bỏ {@code @AfterEach}: vẫn pass vì MockMvc chạy cùng thread nên request
 *       nằm trong transaction của test. Nhưng nếu đổi sang {@code webEnvironment = RANDOM_PORT} + {@code TestRestTemplate}
 *       thì request chạy ở thread khác, transaction của test không bao được (mục 7.2).</li>
 *   <li>Thêm một test class khác cũng {@code @SpringBootTest} nhưng có {@code @MockitoBean} khác: log cho thấy Spring
 *       dựng context THỨ HAI (cache key khác). Đây là nguyên nhân suite chậm (mục 6.3).</li>
 * </ol>
 */
@SpringBootTest
@AutoConfigureMockMvc
class OrderFlowIntegrationTest {

    /** Thứ 2, 03/03/2025, 10:00 giờ VN. */
    static final Instant FROZEN = Instant.parse("2025-03-03T03:00:00Z");

    @TestBean Clock clock;

    static Clock clock() {   // factory cho @TestBean: static, cùng tên với field
        return Clock.fixed(FROZEN, ZoneOffset.UTC);
    }

    @MockitoBean RiskClient riskClient;
    @MockitoSpyBean OrderEventPublisher publisher;

    @Autowired MockMvc mockMvc;
    @Autowired TradeOrderRepository repository;

    @AfterEach
    void cleanDb() { repository.deleteAll(); }   // không dùng @Transactional nên tự dọn dữ liệu đã commit

    private static final String BODY = """
            {"accountId":"A1","symbol":"VNM","side":"BUY","qty":100,"price":65000}
            """;

    @Test
    void datLenh_roiDocLai_quaToanBoCacTang() throws Exception {
        when(riskClient.check(eq("A1"), any())).thenReturn(RiskDecision.approve());

        String location = mockMvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader("Location");

        mockMvc.perform(get(location))
               .andExpect(status().isOk())
               .andExpect(jsonPath("$.symbol").value("VNM"))
               .andExpect(jsonPath("$.createdAt").value("2025-03-03T03:00:00Z"));   // giờ đã đóng băng

        assertThat(repository.findAll()).singleElement()
                .satisfies(o -> assertThat(o.getPrice()).isEqualByComparingTo("65000"));
        verify(publisher).orderPlaced(any(TradeOrder.class));   // bean THẬT vẫn chạy (xem log), spy chỉ ghi lại
    }

    @Test
    void ruiRoTuChoi_422_khongLuuGi() throws Exception {
        when(riskClient.check(any(), any())).thenReturn(RiskDecision.reject("Vượt sức mua"));

        mockMvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(BODY))
               .andExpect(status().isUnprocessableEntity())
               .andExpect(jsonPath("$.detail").value("Rủi ro từ chối: Vượt sức mua"));

        assertThat(repository.count()).isZero();
        verify(publisher, never()).orderPlaced(any());
    }

    @Test
    void clockTrongContext_chinhLaClockDaDongBang() {
        assertThat(clock.instant()).isEqualTo(FROZEN);
    }
}
