package com.tutorial.microservices.resilience;

import java.math.BigDecimal;

/** Giá của một mã. {@code stale = true} nghĩa là giá lấy từ cache dự phòng (fallback), có thể đã cũ. */
public record Quote(String symbol, BigDecimal price, boolean stale) {
}
