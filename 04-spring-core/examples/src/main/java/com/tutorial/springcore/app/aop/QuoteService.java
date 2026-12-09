package com.tutorial.springcore.app.aop;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/**
 * Service lấy giá: {@code bestPrice} được đo thời gian; {@code quoteBoard} gọi {@code bestPrice} NỘI BỘ nên
 * các lời gọi bên trong KHÔNG bị đo (self-invocation, cùng bản chất với lỗi {@code @Transactional}).
 * Test: {@code AopTimingTest}.
 */
@Service
public class QuoteService {

    @Timed
    public BigDecimal bestPrice(String symbol) {
        sleep(20);   // giả lập gọi market data
        return new BigDecimal("85.5");
    }

    /** Không có @Timed; gọi this.bestPrice() → aspect không chạy cho các lời gọi bên trong. */
    public List<BigDecimal> quoteBoard(List<String> symbols) {
        return symbols.stream().map(this::bestPrice).toList();
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
