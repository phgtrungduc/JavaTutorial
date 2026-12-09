package com.tutorial.testing.junit;

import com.tutorial.testing.fee.FeeCalculator;
import com.tutorial.testing.fee.FeeCalculator.Channel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * JUnit 5 cơ bản: {@code @ParameterizedTest} (CsvSource, MethodSource, ValueSource, EnumSource, NullSource),
 * {@code @Nested}, {@code @DisplayName}, {@code assertThrows}, {@code assertAll}.
 *
 * <p>Xem {@code 10-testing/01-testing-junit-mockito-spring.md}, Phần 2 (2.2 annotation, 2.4 assertions,
 * 2.5 parameterized, 2.6 nested). Cố ý dùng assertion của JUnit ở file này; file {@code AssertJShowcaseTest} dùng
 * AssertJ để so sánh.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 10-testing/examples/pom.xml test -Dtest=FeeCalculatorTest}. Trong IntelliJ,
 * cây kết quả hiển thị theo {@code @DisplayName} và {@code @Nested}, mỗi bộ dữ liệu của parameterized test là một
 * dòng riêng (vd "10000000 ONLINE → 25000").
 *
 * <p><b>Kết quả mong đợi:</b> tất cả xanh. Lợi ích nhìn thấy ngay: thêm một bậc phí chỉ cần thêm một dòng CSV.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code FeeCalculator}, đổi {@code compareTo(HUNDRED_MILLION) < 0} thành {@code <= 0}: chỉ đúng dòng
 *       biên {@code 100000000} fail. Đây là lý do luôn test giá trị BIÊN.</li>
 *   <li>Đổi {@code assertEquals(expected, fee)} thành so {@code BigDecimal} bằng {@code equals} với
 *       {@code new BigDecimal("25000.00")}: fail vì {@code equals} so cả scale. Dùng {@code compareTo} hoặc
 *       AssertJ {@code isEqualByComparingTo}.</li>
 *   <li>Trong {@code assertAll}, cố ý làm sai hai assertion: JUnit báo CẢ HAI lỗi một lần, thay vì dừng ở lỗi đầu.</li>
 * </ol>
 */
@DisplayName("Tính phí giao dịch")
class FeeCalculatorTest {

    private final FeeCalculator calculator = new FeeCalculator();   // instance mới cho mỗi test (PER_METHOD)

    @Nested
    @DisplayName("Kênh ONLINE theo bậc giá trị")
    class Online {

        @ParameterizedTest(name = "{0} ONLINE → {1}")
        @CsvSource({
                "10000000,    25000",     // 0.25%
                "99999999,    250000",    // 249.999,9975 làm tròn HALF_UP
                "100000000,   200000",    // biên: sang bậc 0.20%
                "1000000000,  1500000",   // biên: sang bậc 0.15%
                "1000000,     5000"       // 2.500 < phí tối thiểu
        })
        void tinhTheoBac(BigDecimal value, BigDecimal expected) {
            assertEquals(0, expected.compareTo(calculator.fee(value, Channel.ONLINE)));
        }
    }

    @Nested
    @DisplayName("Kênh BROKER cộng thêm 0.05%")
    class Broker {

        static Stream<Arguments> cases() {
            return Stream.of(
                    Arguments.of(new BigDecimal("10000000"), new BigDecimal("30000")),
                    Arguments.of(new BigDecimal("1000000000"), new BigDecimal("2000000")));
        }

        @ParameterizedTest(name = "{0} BROKER → {1}")
        @MethodSource("cases")
        void congThemPhiMoiGioi(BigDecimal value, BigDecimal expected) {
            assertEquals(0, expected.compareTo(calculator.fee(value, Channel.BROKER)));
        }

        @Test
        void brokerLuonDatHonOnline() {
            BigDecimal value = new BigDecimal("500000000");
            assertTrue(calculator.fee(value, Channel.BROKER).compareTo(calculator.fee(value, Channel.ONLINE)) > 0);
        }
    }

    @Nested
    @DisplayName("Dữ liệu không hợp lệ")
    class Invalid {

        @ParameterizedTest(name = "giá trị {0} bị từ chối")
        @ValueSource(strings = {"0", "-1", "-1000000"})
        void giaTriKhongDuong_nemIllegalArgument(String raw) {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> calculator.fee(new BigDecimal(raw), Channel.ONLINE));
            assertTrue(ex.getMessage().contains("phải dương"));
        }

        @ParameterizedTest
        @NullSource
        void null_nemIllegalArgument(BigDecimal value) {
            assertThrows(IllegalArgumentException.class, () -> calculator.fee(value, Channel.ONLINE));
        }
    }

    @ParameterizedTest(name = "phí tối thiểu áp dụng cho kênh {0}")
    @EnumSource(Channel.class)
    void lenhNho_apPhiToiThieu(Channel channel) {
        BigDecimal fee = calculator.fee(new BigDecimal("100000"), channel);
        assertAll("phí tối thiểu",
                () -> assertEquals(0, new BigDecimal("5000").compareTo(fee)),
                () -> assertEquals(0, fee.scale()));
    }
}
