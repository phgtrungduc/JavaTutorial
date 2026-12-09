package com.tutorial.testing.order;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Giờ giao dịch khớp lệnh liên tục của HOSE (giản lược): thứ 2–6, 09:00–11:30 và 13:00–14:30, giờ Việt Nam.
 * Hàm thuần, nhận {@link Instant} từ ngoài vào: không tự gọi {@code Instant.now()}, nên test được mọi thời điểm.
 */
public final class MarketSession {

    public static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private MarketSession() { }

    public static boolean isOpen(Instant instant) {
        ZonedDateTime t = instant.atZone(VN);
        if (t.getDayOfWeek() == DayOfWeek.SATURDAY || t.getDayOfWeek() == DayOfWeek.SUNDAY) return false;
        LocalTime time = t.toLocalTime();
        boolean morning = !time.isBefore(LocalTime.of(9, 0)) && time.isBefore(LocalTime.of(11, 30));
        boolean afternoon = !time.isBefore(LocalTime.of(13, 0)) && time.isBefore(LocalTime.of(14, 30));
        return morning || afternoon;
    }
}
