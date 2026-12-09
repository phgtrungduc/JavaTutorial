package com.tutorial.testing.web;

import com.tutorial.testing.order.OrderRejectedException;
import com.tutorial.testing.order.OrderService;
import com.tutorial.testing.order.PlaceOrderCommand;
import com.tutorial.testing.order.Side;
import com.tutorial.testing.order.TradeOrder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.assertj.MockMvcTester;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Test slice {@code @WebMvcTest}: chỉ nạp tầng web (controller, {@code @RestControllerAdvice}, Jackson, validation),
 * service được thay bằng mock qua {@code @MockitoBean}.
 *
 * <p>Xem {@code 10-testing/01-testing-junit-mockito-spring.md}, Phần 5.3 (test slices), Phần 6.1 (MockMvc,
 * MockMvcTester), Phần 6.2 ({@code @MockBean} → {@code @MockitoBean}).
 *
 * <p>Dùng {@link MockitoBean} của Spring Framework 6.2
 * ({@code org.springframework.test.context.bean.override.mockito.MockitoBean}); {@code @MockBean} của Boot đã
 * deprecated từ Boot 3.4 và bị xóa ở Boot 4.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 10-testing/examples/pom.xml test -Dtest=OrderControllerWebMvcTest}
 *
 * <p><b>Kết quả mong đợi:</b> POST hợp lệ → 201 + header Location; body sai → 400 với mảng {@code errors} và service
 * KHÔNG bị gọi; service từ chối → 422 ProblemDetail; không tìm thấy → 404. Test cuối in ra: context của slice không
 * có bean {@code TradeOrderRepository} (tầng JPA không được nạp).
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Xóa field {@code @MockitoBean OrderService}: context không khởi động được ("No qualifying bean of type
 *       OrderService"), vì slice không quét {@code @Service}.</li>
 *   <li>Bỏ {@code @Valid} trong {@code OrderController.place}: test 400 fail, request lọt xuống service.</li>
 *   <li>Đổi {@code @WebMvcTest(OrderController.class)} thành {@code @SpringBootTest} +
 *       {@code @AutoConfigureMockMvc}: vẫn pass nhưng chậm hơn rõ rệt, vì nạp cả JPA, H2, Hibernate.</li>
 * </ol>
 */
@WebMvcTest(OrderController.class)
class OrderControllerWebMvcTest {

    @Autowired MockMvc mockMvc;
    @Autowired MockMvcTester mvc;          // API kiểu AssertJ (Spring 6.2), Boot tự cấu hình khi có AssertJ
    @Autowired ApplicationContext context;

    @MockitoBean OrderService orderService;

    private static TradeOrder savedOrder(long id) {
        TradeOrder o = new TradeOrder("A1", "VNM", Side.BUY, 100, new BigDecimal("65000"),
                Instant.parse("2025-03-03T03:00:00Z"));
        ReflectionTestUtils.setField(o, "id", id);   // giả lập id do DB sinh ra
        return o;
    }

    @Test
    void postHopLe_201_coLocation() throws Exception {
        when(orderService.placeOrder(any(PlaceOrderCommand.class))).thenReturn(savedOrder(42L));

        mockMvc.perform(post("/api/orders")
                       .contentType(MediaType.APPLICATION_JSON)
                       .content("""
                               {"accountId":"A1","symbol":"VNM","side":"BUY","qty":100,"price":65000}
                               """))
               .andDo(print())
               .andExpect(status().isCreated())
               .andExpect(header().string("Location", "/api/orders/42"))
               .andExpect(jsonPath("$.id").value(42))
               .andExpect(jsonPath("$.status").value("NEW"))
               .andExpect(jsonPath("$.createdAt").value("2025-03-03T03:00:00Z"));

        verify(orderService).placeOrder(new PlaceOrderCommand("A1", "VNM", Side.BUY, 100, new BigDecimal("65000")));
    }

    @Test
    void bodySai_400_vaKhongGoiService() throws Exception {
        mockMvc.perform(post("/api/orders")
                       .contentType(MediaType.APPLICATION_JSON)
                       .content("""
                               {"accountId":"","symbol":"VNM","side":"BUY","qty":0,"price":65000}
                               """))
               .andExpect(status().isBadRequest())
               .andExpect(jsonPath("$.errors.length()").value(2))
               .andExpect(jsonPath("$.errors[0]").value("accountId: must not be blank"));

        verifyNoInteractions(orderService);   // validation chặn trước khi tới service
    }

    @Test
    void serviceTuChoi_422_problemDetail() throws Exception {
        when(orderService.placeOrder(any())).thenThrow(new OrderRejectedException("Ngoài giờ giao dịch"));

        mockMvc.perform(post("/api/orders")
                       .contentType(MediaType.APPLICATION_JSON)
                       .content("""
                               {"accountId":"A1","symbol":"VNM","side":"BUY","qty":100,"price":65000}
                               """))
               .andExpect(status().isUnprocessableEntity())
               .andExpect(jsonPath("$.title").value("Order rejected"))
               .andExpect(jsonPath("$.detail").value("Ngoài giờ giao dịch"));
    }

    @Test
    void getKhongTonTai_404_voiMockMvcTester() {
        when(orderService.findById(99L)).thenReturn(Optional.empty());

        assertThat(mvc.get().uri("/api/orders/{id}", 99))
                .hasStatus(404)
                .bodyJson().extractingPath("$.detail").isEqualTo("Không tìm thấy lệnh 99");
    }

    @Test
    void sliceChiNapTangWeb() {
        boolean hasRepository = context.getBeanNamesForType(
                com.tutorial.testing.order.TradeOrderRepository.class).length > 0;
        System.out.println("[KẾT QUẢ] @WebMvcTest: số bean = " + context.getBeanDefinitionCount()
                + ", có TradeOrderRepository? " + hasRepository);
        assertThat(hasRepository).isFalse();
        assertThat(context.getBean(OrderController.class)).isNotNull();
    }
}
