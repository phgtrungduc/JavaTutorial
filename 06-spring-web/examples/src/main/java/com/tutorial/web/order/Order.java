package com.tutorial.web.order;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Lệnh đặt mua/bán (dùng luôn làm DTO trả ra cho gọn; dự án thật tách entity JPA và DTO,
 * xem 01-spring-mvc-rest-api.md Phần 7.6 "Không trả entity JPA trực tiếp").
 *
 * <p>Là {@code record} nên bất biến: đổi trạng thái thì tạo bản mới bằng {@link #withStatus}.
 * Jackson (JSON lẫn XML) serialize record trực tiếp, không cần getter.
 */
public record Order(long id, String symbol, Side side, int quantity, BigDecimal price,
                    Status status, Instant createdAt) {

    public enum Side { BUY, SELL }

    /** NEW có thể hủy; CANCELLED hay FILLED thì không (hủy nữa -> 409 Conflict). */
    public enum Status { NEW, FILLED, CANCELLED }

    public Order withStatus(Status newStatus) {
        return new Order(id, symbol, side, quantity, price, newStatus, createdAt);
    }
}
