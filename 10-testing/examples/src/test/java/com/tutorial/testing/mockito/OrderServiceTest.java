package com.tutorial.testing.mockito;

import com.tutorial.testing.order.OrderEventPublisher;
import com.tutorial.testing.order.OrderRejectedException;
import com.tutorial.testing.order.OrderService;
import com.tutorial.testing.order.OrderStatus;
import com.tutorial.testing.order.PlaceOrderCommand;
import com.tutorial.testing.order.RiskClient;
import com.tutorial.testing.order.RiskClient.RiskDecision;
import com.tutorial.testing.order.Side;
import com.tutorial.testing.order.TradeOrder;
import com.tutorial.testing.order.TradeOrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit test {@link OrderService} với Mockito: {@code @Mock}, stubbing, {@code ArgumentCaptor}, {@code verify},
 * {@code never()}, {@code InOrder}, BDD style, và {@code Clock.fixed} để "đóng băng" thời gian.
 *
 * <p>Xem {@code 10-testing/01-testing-junit-mockito-spring.md}, Phần 4 (4.3 MockitoExtension, 4.4 stubbing,
 * 4.6 verify, 4.7 BDD, 4.8 Clock) và Phần 1.4 (test double).
 *
 * <p><b>Thiết kế:</b> không dùng {@code @InjectMocks}. Vì {@code OrderService} dùng constructor injection, ta tự
 * {@code new} nó: rõ ràng hơn, và nếu thêm dependency mới thì compiler báo ngay (với {@code @InjectMocks}, Mockito
 * lặng lẽ để field null, mục 4.3 có cảnh báo). {@code Clock} là object THẬT ({@code Clock.fixed}), không phải mock:
 * đừng mock thứ mà bạn tạo được dễ dàng.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 10-testing/examples/pom.xml test -Dtest=OrderServiceTest} (chạy trong vài
 * trăm ms, không có Spring context).
 *
 * <p><b>Kết quả mong đợi:</b> tất cả xanh. Test happy path kiểm tra KẾT QUẢ (status, createdAt) trước, rồi mới verify
 * các tương tác thực sự là hành vi (gọi rủi ro, publish event).
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Thêm {@code when(repository.count()).thenReturn(5L);} vào test happy path: fail với
 *       {@code UnnecessaryStubbingException} (strict stubs, mục 4.5).</li>
 *   <li>Trong {@code OrderService.placeOrder}, đổi chỗ {@code repository.save} và {@code publisher.orderPlaced}: test
 *       {@code thuTu_riskTruocSave_saveTruocPublish} fail. Đó là ý nghĩa của {@code InOrder}: publish trước khi lưu
 *       thì consumer có thể nhận event của một lệnh chưa tồn tại.</li>
 *   <li>Trong stub {@code check}, viết {@code when(riskClient.check("A1", any()))}: lỗi
 *       {@code InvalidUseOfMatchersException} vì trộn giá trị thô với matcher (mục 4.4). Phải viết {@code eq("A1")}.</li>
 *   <li>Đổi {@code TRADING_TIME} thành {@code 2025-03-03T08:00:00Z} (15:00 giờ VN): test happy path fail với
 *       "Ngoài giờ giao dịch". Thời gian giờ là input của test, không còn là "giờ máy".</li>
 * </ol>
 */
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    /** Thứ 2, 03/03/2025, 10:00 giờ VN (03:00 UTC): đang trong phiên sáng. */
    private static final Instant TRADING_TIME = Instant.parse("2025-03-03T03:00:00Z");

    @Mock TradeOrderRepository repository;
    @Mock RiskClient riskClient;
    @Mock OrderEventPublisher publisher;
    @Captor ArgumentCaptor<TradeOrder> orderCaptor;

    private OrderService service;

    @BeforeEach
    void setUp() {
        service = new OrderService(repository, riskClient, publisher, Clock.fixed(TRADING_TIME, ZoneOffset.UTC));
    }

    private static PlaceOrderCommand buyVnm(int qty) {
        return new PlaceOrderCommand("A1", "VNM", Side.BUY, qty, new BigDecimal("65000"));
    }

    @Test
    void datLenhHopLe_luuVaPublish() {
        // Arrange
        when(riskClient.check(eq("A1"), any(BigDecimal.class))).thenReturn(RiskDecision.approve());
        when(repository.save(any(TradeOrder.class))).thenAnswer(inv -> inv.getArgument(0)); // trả lại chính object

        // Act
        TradeOrder result = service.placeOrder(buyVnm(100));

        // Assert: kết quả trước
        assertThat(result.getStatus()).isEqualTo(OrderStatus.NEW);
        assertThat(result.getCreatedAt()).isEqualTo(TRADING_TIME);   // nhờ Clock.fixed nên assert chính xác được

        // ...rồi mới tới tương tác
        verify(riskClient).check("A1", new BigDecimal("6500000"));    // 100 x 65.000
        verify(repository).save(orderCaptor.capture());
        assertThat(orderCaptor.getValue().getSymbol()).isEqualTo("VNM");
        verify(publisher).orderPlaced(result);
    }

    @Test
    void thuTu_riskTruocSave_saveTruocPublish() {
        when(riskClient.check(any(), any())).thenReturn(RiskDecision.approve());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.placeOrder(buyVnm(200));

        InOrder inOrder = inOrder(riskClient, repository, publisher);
        inOrder.verify(riskClient).check(any(), any());
        inOrder.verify(repository).save(any());
        inOrder.verify(publisher).orderPlaced(any());
    }

    @Test
    void ruiRoTuChoi_khongLuuKhongPublish() {
        when(riskClient.check(any(), any())).thenReturn(RiskDecision.reject("Vượt sức mua"));

        assertThatThrownBy(() -> service.placeOrder(buyVnm(100)))
                .isInstanceOf(OrderRejectedException.class)
                .hasMessageContaining("Vượt sức mua");

        verify(repository, never()).save(any());   // kiểm tra điều KHÔNG được xảy ra
        verifyNoInteractions(publisher);
    }

    @Nested
    class KiemTraTruocKhiGoiRuiRo {

        @ParameterizedTest(name = "qty = {0} bị từ chối")
        @ValueSource(ints = {0, -100, 50, 150})
        void khoiLuongKhongPhaiBoiSo100(int qty) {
            assertThatThrownBy(() -> service.placeOrder(buyVnm(qty)))
                    .isInstanceOf(OrderRejectedException.class)
                    .hasMessageContaining("bội số");
            verifyNoInteractions(riskClient, repository, publisher);
        }

        @Test
        void ngoaiGioGiaoDich_khongGoiHeThongRuiRo() {
            Clock afterClose = Clock.fixed(Instant.parse("2025-03-03T08:00:00Z"), ZoneOffset.UTC); // 15:00 giờ VN
            OrderService closedService = new OrderService(repository, riskClient, publisher, afterClose);

            assertThatThrownBy(() -> closedService.placeOrder(buyVnm(100)))
                    .hasMessage("Ngoài giờ giao dịch");
            verifyNoInteractions(riskClient);   // không tốn một lời gọi HTTP sang hệ thống rủi ro
        }
    }

    @Test
    void bddStyle_givenWhenThen() {
        // given
        given(riskClient.check(any(), any())).willReturn(RiskDecision.approve());
        given(repository.save(any())).willAnswer(inv -> inv.getArgument(0));

        // when
        service.placeOrder(new PlaceOrderCommand("A9", "FPT", Side.SELL, 300, new BigDecimal("120000")));

        // then
        then(publisher).should().orderPlaced(argThat(o -> o.getSide() == Side.SELL && o.getQty() == 300));
    }
}
