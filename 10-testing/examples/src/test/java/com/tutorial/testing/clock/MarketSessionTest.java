package com.tutorial.testing.clock;

import com.tutorial.testing.order.MarketSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test logic phụ thuộc thời gian bằng {@link Clock} / {@link Instant} truyền vào, thay vì {@code Instant.now()}.
 *
 * <p>Xem {@code 10-testing/01-testing-junit-mockito-spring.md}, Phần 4.8 (inject Clock thay vì mock static) và
 * Phần 1.3 (chữ R trong FIRST: Repeatable, không phụ thuộc giờ hệ thống).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 10-testing/examples/pom.xml test -Dtest=MarketSessionTest}
 *
 * <p><b>Kết quả mong đợi:</b> mọi mốc biên (08:59:59, 09:00, 11:29:59, 11:30, 14:30, thứ 7) cho kết quả đúng, chạy lúc
 * 3 giờ sáng hay Chủ nhật vẫn y như vậy.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Sửa {@code MarketSession.isOpen} để dùng {@code Instant.now()} thay cho tham số: test chỉ còn đúng nếu bạn
 *       chạy đúng lúc phiên mở, tức là test FLAKY.</li>
 *   <li>Đổi {@code !time.isBefore(LocalTime.of(9, 0))} thành {@code time.isAfter(LocalTime.of(9, 0))}: chỉ dòng
 *       {@code 09:00:00} fail. Lỗi lệch-một kiểu này chỉ test biên mới bắt được.</li>
 * </ol>
 */
class MarketSessionTest {

    @ParameterizedTest(name = "{0} (giờ VN) → mở cửa = {1}")
    @CsvSource({
            "2025-03-03T08:59:59, false",   // thứ 2, trước phiên sáng
            "2025-03-03T09:00:00, true",    // biên mở cửa
            "2025-03-03T11:29:59, true",
            "2025-03-03T11:30:00, false",   // nghỉ trưa
            "2025-03-03T13:00:00, true",
            "2025-03-03T14:29:59, true",
            "2025-03-03T14:30:00, false",   // hết khớp lệnh liên tục
            "2025-03-08T10:00:00, false"    // thứ 7
    })
    void gioGiaoDich(LocalDateTime vnTime, boolean expectedOpen) {
        Instant instant = vnTime.atZone(MarketSession.VN).toInstant();
        assertThat(MarketSession.isOpen(instant)).isEqualTo(expectedOpen);
    }

    @Test
    void clockOffset_moPhongThoiGianTroiQua() {
        Clock at1129 = Clock.fixed(Instant.parse("2025-03-03T04:29:00Z"), MarketSession.VN); // 11:29 giờ VN
        Clock twoMinutesLater = Clock.offset(at1129, Duration.ofMinutes(2));                 // 11:31

        assertThat(MarketSession.isOpen(at1129.instant())).isTrue();
        assertThat(MarketSession.isOpen(twoMinutesLater.instant())).isFalse();
    }
}
