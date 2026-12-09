package com.tutorial.microservices;

import com.tutorial.microservices.resilience.ExchangeClient;
import com.tutorial.microservices.resilience.MarketDataService;
import com.tutorial.microservices.resilience.Quote;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Resilience4j bằng annotation trong Spring: {@code @Retry} + {@code @CircuitBreaker} + fallback, và bẫy self-invocation.
 * Xem 09-microservices/01-microservices-spring-cloud.md, Phần 8.3 (thứ tự áp dụng, fallback, AOP proxy).
 * Code được test: {@code resilience/MarketDataService.java}; cấu hình: {@code application.properties} (instance "exchange").
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 09-microservices/examples/pom.xml test -Dtest=ResilienceAnnotationTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>Lỗi thoáng qua 2 lần: client bị gọi 3 lần, lần 3 thành công, không fallback.</li>
 *   <li>Lỗi mãi: hết 3 lần thử → fallback trả giá cache ({@code stale = true}).</li>
 *   <li>Lỗi liên tục qua nhiều request: sau 4 lần thử lỗi (minimum-number-of-calls = 4, 100% lỗi) mạch OPEN; từ đó
 *       client KHÔNG bị gọi nữa – {@code CallNotPermittedException} không nằm trong retry-exceptions nên cũng không bị retry.</li>
 *   <li>Self-invocation ({@code getQuoteForDashboard} gọi {@code this.getQuote}): không retry, không fallback, exception bay thẳng ra.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Chuyển {@code fallbackMethod} từ {@code @Retry} sang {@code @CircuitBreaker}: test "lỗi thoáng qua" fail – client chỉ
 *       bị gọi 1 lần, vì circuit breaker (lớp trong) trả fallback ngay và Retry (lớp ngoài) tưởng đã thành công.</li>
 *   <li>Đặt {@code resilience4j.retry.instances.exchange.max-attempts=1}: tắt retry, test đầu nhận fallback ngay.</li>
 *   <li>Đổi {@code retry-exceptions} thành {@code java.lang.Exception}: khi mạch mở, Retry vẫn cố retry CallNotPermittedException
 *       vô ích (xem log), dù client không bị gọi thêm.</li>
 * </ol>
 */
@SpringBootTest(properties = "outbox.relay.enabled=false")
class ResilienceAnnotationTest {

    @Autowired MarketDataService marketData;
    @Autowired ExchangeClient client;
    @Autowired CircuitBreakerRegistry registry;

    CircuitBreaker cb;

    @BeforeEach
    void reset() {
        client.reset();
        cb = registry.circuitBreaker("exchange");
        cb.reset(); // về CLOSED, xoá số liệu của test trước
    }

    @Test
    void loiThoangQua_retryRoiThanhCong() throws IOException {
        client.failNextCalls(2);
        Quote q = marketData.getQuote("VNM");
        System.out.printf("[KẾT QUẢ] %s sau %d lần gọi sàn%n", q, client.calls());
        assertThat(q.stale()).isFalse();
        assertThat(client.calls()).isEqualTo(3);
    }

    @Test
    void loiMai_hetLanThu_traFallback() throws IOException {
        client.failNextCalls(100);
        Quote q = marketData.getQuote("VNM");
        System.out.printf("[KẾT QUẢ] %s sau %d lần gọi sàn%n", q, client.calls());
        assertThat(q.stale()).isTrue();
        assertThat(client.calls()).isEqualTo(3);
    }

    @Test
    void loiLienTuc_machMo_khongGoiSanNua() throws IOException {
        client.failNextCalls(100);
        for (int i = 1; i <= 5; i++) {
            Quote q = marketData.getQuote("FPT");
            System.out.printf("Request #%d -> stale=%s, trạng thái mạch=%s, tổng số lần gọi sàn=%d%n",
                    i, q.stale(), cb.getState(), client.calls());
        }
        // Request 1: 3 lần thử lỗi. Request 2: lần thử thứ 4 lỗi -> đủ 4 call, 100% lỗi -> OPEN; các lần sau bị chặn.
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThat(client.calls()).isEqualTo(4);
    }

    @Test
    void selfInvocation_khongCoRetryKhongFallback() {
        client.failNextCalls(1);
        assertThatThrownBy(() -> marketData.getQuoteForDashboard("HPG"))
                .isInstanceOf(IOException.class);
        System.out.printf("[KẾT QUẢ] self-invocation: client bị gọi %d lần, exception bay thẳng ra (không retry/fallback)%n",
                client.calls());
        assertThat(client.calls()).isEqualTo(1);
    }
}
