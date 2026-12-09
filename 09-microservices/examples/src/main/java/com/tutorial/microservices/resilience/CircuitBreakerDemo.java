package com.tutorial.microservices.resilience;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Circuit breaker đi qua đủ vòng CLOSED → OPEN → HALF_OPEN → CLOSED, in từng bước.
 * Xem 09-microservices/01-microservices-spring-cloud.md, Phần 8.1–8.2.
 *
 * <p>Tình huống: OMS gửi lệnh sang "cổng sàn" (exchange gateway). Cổng sàn đang chạy tốt thì sập,
 * vài giây sau hồi phục. Dùng thư viện lõi resilience4j-circuitbreaker, không cần Spring, để thấy rõ cơ chế.
 *
 * <p><b>Cách chạy:</b>
 * {@code mvn -q -f 09-microservices/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.microservices.resilience.CircuitBreakerDemo}
 * (hoặc bấm Run cạnh {@code main} trong IntelliJ).
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ol>
 *   <li>Lệnh 1–3: cổng sàn khỏe, CLOSED. Lệnh 3 bị từ chối vì sai bước giá – lỗi NGHIỆP VỤ, được cấu hình
 *       {@code ignoreExceptions} nên không tính vào tỉ lệ lỗi (số call trong window không tăng).</li>
 *   <li>Cổng sàn sập. Tới call thứ 5 trong window (minimumNumberOfCalls = 5), tỉ lệ lỗi 3/5 = 60% ≥ 50% → OPEN.</li>
 *   <li>Trong lúc OPEN: call bị từ chối ngay bằng {@code CallNotPermittedException}, cổng sàn KHÔNG bị gọi
 *       (bộ đếm "số lần thật sự gọi sàn" đứng yên) – đó là fail fast, cho downstream thời gian hồi phục.</li>
 *   <li>Cột failureRate = -1.0% nghĩa là "chưa đủ minimumNumberOfCalls, chưa tính". Sau khi mạch về CLOSED, window được làm mới (0 call).</li>
 *   <li>Sau 2 giây ({@code waitDurationInOpenState}), call kế tiếp chuyển mạch sang HALF_OPEN; 3 call thử thành công → CLOSED.</li>
 * </ol>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi {@code minimumNumberOfCalls(5)} thành {@code 1}: mạch mở ngay ở lỗi đầu tiên (1/1 = 100%) – lý do tham số này tồn tại.</li>
 *   <li>Cho cổng sàn vẫn sập trong giai đoạn HALF_OPEN (bỏ dòng {@code exchangeHealthy = true}): mạch quay lại OPEN.</li>
 *   <li>Xoá {@code .ignoreExceptions(...)}: lỗi nghiệp vụ cũng bị tính, mạch mở sớm hơn dù cổng sàn không hề hỏng.</li>
 *   <li>Bật {@code automaticTransitionFromOpenToHalfOpenEnabled(true)}: dòng "OPEN -> HALF_OPEN" xuất hiện ngay khi hết 2 giây,
 *       không cần đợi có call tới (Resilience4j dùng một scheduler nội bộ).</li>
 * </ol>
 */
public class CircuitBreakerDemo {

    static class ExchangeUnavailableException extends RuntimeException {
        ExchangeUnavailableException(String msg) { super(msg); }
    }

    static class InvalidPriceStepException extends RuntimeException {
        InvalidPriceStepException(String msg) { super(msg); }
    }

    static volatile boolean exchangeHealthy = true;
    static final AtomicInteger realExchangeCalls = new AtomicInteger();

    /** Giả lập cổng sàn: khỏe thì trả mã xác nhận, sập thì ném lỗi hạ tầng. */
    static String sendToExchange(String order) {
        realExchangeCalls.incrementAndGet();
        if (!exchangeHealthy) throw new ExchangeUnavailableException("connection refused");
        if (order.contains("@27.05")) throw new InvalidPriceStepException("giá không đúng bước giá 50đ");
        return "ACK(" + order + ")";
    }

    public static void main(String[] args) throws InterruptedException {
        CircuitBreakerConfig config = CircuitBreakerConfig.custom()
                .slidingWindowType(CircuitBreakerConfig.SlidingWindowType.COUNT_BASED)
                .slidingWindowSize(10)                       // xét 10 call gần nhất
                .minimumNumberOfCalls(5)                     // chưa đủ 5 call thì chưa tính tỉ lệ
                .failureRateThreshold(50)                    // >= 50% lỗi thì mở mạch
                .waitDurationInOpenState(Duration.ofSeconds(2))
                .permittedNumberOfCallsInHalfOpenState(3)
                .automaticTransitionFromOpenToHalfOpenEnabled(false)
                .recordExceptions(ExchangeUnavailableException.class) // chỉ lỗi hạ tầng mới tính
                .ignoreExceptions(InvalidPriceStepException.class)    // lỗi nghiệp vụ: không phải sàn hỏng
                .build();
        CircuitBreaker cb = CircuitBreaker.of("exchange", config);
        cb.getEventPublisher().onStateTransition(e ->
                System.out.println("   >>> [CHUYỂN TRẠNG THÁI] " + e.getStateTransition()));

        System.out.println("== Giai đoạn 1: cổng sàn khỏe ==");
        call(cb, 1, "BUY VNM 100@70.00");
        call(cb, 2, "BUY FPT 100@120.00");
        call(cb, 3, "BUY HPG 100@27.05");

        System.out.println("== Giai đoạn 2: cổng sàn sập ==");
        exchangeHealthy = false;
        for (int i = 4; i <= 9; i++) call(cb, i, "BUY VNM 100@70.00");

        System.out.println("== Giai đoạn 3: chờ 2,1 giây, cổng sàn đã hồi phục ==");
        Thread.sleep(2100);
        exchangeHealthy = true;
        for (int i = 10; i <= 12; i++) call(cb, i, "BUY VNM 100@70.00");

        System.out.printf("[KẾT QUẢ] 12 lệnh được gửi, nhưng cổng sàn chỉ thật sự bị gọi %d lần; trạng thái cuối = %s%n",
                realExchangeCalls.get(), cb.getState());
    }

    private static void call(CircuitBreaker cb, int n, String order) {
        String result;
        try {
            result = cb.executeSupplier(() -> sendToExchange(order));
        } catch (CallNotPermittedException e) {
            result = "TỪ CHỐI NGAY (mạch đang mở, không gọi sàn)";
        } catch (RuntimeException e) {
            result = "LỖI " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        CircuitBreaker.Metrics m = cb.getMetrics();
        System.out.printf("Lệnh #%-2d state=%-9s calls-in-window=%d failureRate=%5.1f%% gọi-sàn-thật=%d | %s%n",
                n, cb.getState(), m.getNumberOfBufferedCalls(), m.getFailureRate(), realExchangeCalls.get(), result);
    }
}
