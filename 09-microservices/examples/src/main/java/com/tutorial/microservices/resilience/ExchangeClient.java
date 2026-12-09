package com.tutorial.microservices.resilience;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Client giả lập gọi sang sàn để lấy giá. Test điều khiển được: lỗi N lần đầu, hoặc lỗi mãi.
 * Đếm số lần bị gọi thật để chứng minh retry/circuit breaker có (hoặc không) chạy.
 */
@Component
public class ExchangeClient {

    private final AtomicInteger calls = new AtomicInteger();
    private volatile int failuresRemaining = 0;

    public Quote fetchQuote(String symbol) throws IOException {
        calls.incrementAndGet();
        if (failuresRemaining > 0) {
            failuresRemaining--;
            throw new IOException("Kết nối tới sàn bị reset");
        }
        return new Quote(symbol, new BigDecimal("70.00"), false);
    }

    public void failNextCalls(int n) { this.failuresRemaining = n; }
    public void reset() { calls.set(0); failuresRemaining = 0; }
    public int calls() { return calls.get(); }
}
