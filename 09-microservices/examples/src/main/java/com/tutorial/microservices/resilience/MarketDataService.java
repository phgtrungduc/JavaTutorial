package com.tutorial.microservices.resilience;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.math.BigDecimal;

/**
 * Dùng Resilience4j bằng annotation. Xem 09-microservices/01-microservices-spring-cloud.md, Phần 8.3.
 * Cấu hình instance "exchange" nằm trong application.properties.
 *
 * <p>Thứ tự mặc định từ ngoài vào trong: Retry( CircuitBreaker( method ) ). Mỗi lần retry đi qua circuit breaker,
 * nên circuit breaker đếm TỪNG lần thử.
 *
 * <p>Fallback đặt ở {@code @Retry} (lớp ngoài cùng): thử hết số lần rồi mới trả giá dự phòng.
 * Nếu chuyển fallbackMethod sang {@code @CircuitBreaker} (lớp trong), circuit breaker "nuốt" exception ngay lần đầu
 * và trả fallback, Retry thấy thành công nên KHÔNG retry nữa. Đây là một bẫy hay gặp khi dùng chung hai annotation.
 */
@Service
public class MarketDataService {

    private final ExchangeClient client;

    public MarketDataService(ExchangeClient client) {
        this.client = client;
    }

    @Retry(name = "exchange", fallbackMethod = "lastKnownQuote")
    @CircuitBreaker(name = "exchange")
    public Quote getQuote(String symbol) throws IOException {
        return client.fetchQuote(symbol);
    }

    /**
     * Fallback: cùng kiểu trả về, cùng tham số, thêm một tham số exception ở cuối.
     * Ngoài đời sẽ lấy từ cache (Redis/Caffeine); ở đây trả một giá cố định, đánh dấu stale.
     */
    private Quote lastKnownQuote(String symbol, Throwable cause) {
        System.out.println("   [FALLBACK] " + cause.getClass().getSimpleName() + " -> trả giá cache cho " + symbol);
        return new Quote(symbol, new BigDecimal("69.50"), true);
    }

    /**
     * Self-invocation: gọi this.getQuote(...) KHÔNG đi qua proxy AOP, nên không có retry, không có circuit breaker,
     * không có fallback. Giống hệt bẫy của @Transactional (04-spring-core/02-aop-proxy-transaction.md, Phần 4).
     */
    public Quote getQuoteForDashboard(String symbol) throws IOException {
        return this.getQuote(symbol);
    }
}
