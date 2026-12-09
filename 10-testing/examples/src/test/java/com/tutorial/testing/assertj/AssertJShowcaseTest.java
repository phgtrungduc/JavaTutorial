package com.tutorial.testing.assertj;

import com.tutorial.testing.order.OrderRejectedException;
import com.tutorial.testing.order.OrderStatus;
import com.tutorial.testing.order.Side;
import com.tutorial.testing.order.TradeOrder;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * AssertJ: các phép kiểm tra hay dùng nhất khi test code nghiệp vụ.
 *
 * <p>Xem {@code 10-testing/01-testing-junit-mockito-spring.md}, Phần 3 (3.1, 3.2).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 10-testing/examples/pom.xml test -Dtest=AssertJShowcaseTest}
 *
 * <p><b>Kết quả mong đợi:</b> tất cả xanh. Giá trị thật sự của AssertJ chỉ thấy khi test FAIL, nên hãy làm các thí
 * nghiệm dưới đây và đọc thông báo lỗi.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code extracting_voiTuple}, đổi "FPT" thành "HPG": AssertJ in rõ phần tử nào thiếu, phần tử nào thừa.</li>
 *   <li>Trong {@code softAssertions}, làm sai cả ba dòng: thấy CẢ BA lỗi trong một lần chạy.</li>
 *   <li>Trong {@code bigDecimal}, đổi {@code isEqualByComparingTo} thành {@code isEqualTo}: fail vì
 *       {@code 65000.00} và {@code 65000} khác scale.</li>
 *   <li>Trong {@code recursiveComparison}, bỏ {@code .ignoringFields("id", "createdAt")}: fail và AssertJ liệt kê
 *       từng field khác nhau.</li>
 * </ol>
 */
class AssertJShowcaseTest {

    private static final Instant T = Instant.parse("2025-03-03T02:30:00Z");

    private final List<TradeOrder> orders = List.of(
            new TradeOrder("A1", "VNM", Side.BUY, 100, new BigDecimal("65000"), T),
            new TradeOrder("A1", "FPT", Side.SELL, 200, new BigDecimal("120000"), T),
            new TradeOrder("A2", "HPG", Side.BUY, 1000, new BigDecimal("27500"), T));

    @Test
    void extracting_voiTuple() {
        assertThat(orders)
                .filteredOn(o -> o.getAccountId().equals("A1"))
                .extracting(TradeOrder::getSymbol, TradeOrder::getSide)
                .containsExactlyInAnyOrder(tuple("VNM", Side.BUY), tuple("FPT", Side.SELL));
    }

    @Test
    void collectionVaChuoi() {
        assertThat(orders).hasSize(3)
                .allSatisfy(o -> assertThat(o.getStatus()).isEqualTo(OrderStatus.NEW))
                .anyMatch(o -> o.getQty() >= 1000)
                .extracting(TradeOrder::getSymbol).doesNotContain("SSI");

        assertThat(orders.get(0).toString()).startsWith("TradeOrder[").contains("BUY VNM 100");
    }

    @Test
    void bigDecimal() {
        // equals của BigDecimal so cả scale: 65000.00 != 65000. Luôn dùng isEqualByComparingTo cho tiền.
        assertThat(new BigDecimal("65000.00")).isEqualByComparingTo("65000");
        assertThat(orders.get(0).value()).isEqualByComparingTo("6500000");
    }

    @Test
    void optional() {
        Optional<TradeOrder> found = orders.stream().filter(o -> o.getSymbol().equals("FPT")).findFirst();
        assertThat(found).isPresent().get().extracting(TradeOrder::getQty).isEqualTo(200);
        assertThat(Optional.empty()).isEmpty();
    }

    @Test
    void exception() {
        assertThatThrownBy(() -> { throw new OrderRejectedException("Ngoài giờ giao dịch"); })
                .isInstanceOf(OrderRejectedException.class)
                .hasMessageContaining("giờ giao dịch")
                .hasNoCause();
    }

    @Test
    void recursiveComparison() {
        TradeOrder expected = new TradeOrder("A1", "VNM", Side.BUY, 100, new BigDecimal("65000"), Instant.EPOCH);
        // So sánh theo TỪNG FIELD mà không cần equals(); bỏ qua field do hệ thống sinh ra.
        assertThat(orders.get(0)).usingRecursiveComparison()
                .ignoringFields("id", "createdAt")
                .isEqualTo(expected);
    }

    @Test
    void softAssertions() {
        TradeOrder o = orders.get(2);
        SoftAssertions.assertSoftly(soft -> {          // gom mọi lỗi lại, báo một lần ở cuối
            soft.assertThat(o.getSymbol()).isEqualTo("HPG");
            soft.assertThat(o.getQty()).isEqualTo(1000);
            soft.assertThat(o.value()).isEqualByComparingTo("27500000");
        });
    }
}
