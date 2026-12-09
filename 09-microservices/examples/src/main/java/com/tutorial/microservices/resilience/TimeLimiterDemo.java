package com.tutorial.microservices.resilience;

import io.github.resilience4j.timelimiter.TimeLimiter;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeoutException;

/**
 * Time limiter: không bao giờ chờ vô hạn. Xem 09-microservices/01-microservices-spring-cloud.md, Phần 8.5–8.6.
 *
 * <p>Time limiter làm việc với {@code Future}: hết {@code timeoutDuration} thì ném {@code TimeoutException} cho người gọi
 * và (nếu {@code cancelRunningFuture = true}) gọi {@code future.cancel(true)} để interrupt luồng đang chạy.
 * Đó cũng là lý do annotation {@code @TimeLimiter} chỉ áp dụng cho method trả về {@code CompletableFuture}/reactive.
 *
 * <p><b>Cách chạy:</b>
 * {@code mvn -q -f 09-microservices/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.microservices.resilience.TimeLimiterDemo}
 *
 * <p><b>Kết quả mong đợi:</b> call nhanh (100 ms) trả kết quả; call chậm (3 giây) bị cắt ở 500 ms với
 * {@code TimeoutException}, và luồng nền in "bị interrupt" – công việc thật sự dừng, không chạy ngầm tốn tài nguyên.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi {@code cancelRunningFuture(true)} thành {@code false}: người gọi vẫn nhận TimeoutException ở 500 ms, nhưng luồng nền
 *       chạy tiếp tới 3 giây rồi in "xong" – kết quả bị bỏ đi, tài nguyên vẫn bị chiếm.</li>
 *   <li>Thay {@code pool.submit(...)} bằng {@code CompletableFuture.supplyAsync(...)}: {@code cancel(true)} của CompletableFuture
 *       KHÔNG interrupt thread đang chạy – luồng nền cũng chạy tới cùng. Một bẫy ít người biết.</li>
 * </ol>
 */
public class TimeLimiterDemo {

    public static void main(String[] args) throws Exception {
        TimeLimiter limiter = TimeLimiter.of(TimeLimiterConfig.custom()
                .timeoutDuration(Duration.ofMillis(500))
                .cancelRunningFuture(true)
                .build());
        ExecutorService pool = Executors.newFixedThreadPool(2);

        String fast = limiter.executeFutureSupplier(() -> pool.submit(() -> queryExchange("VNM", 100)));
        System.out.println("[KẾT QUẢ] call nhanh: " + fast);

        long start = System.currentTimeMillis();
        try {
            limiter.executeFutureSupplier(() -> pool.submit(() -> queryExchange("FPT", 3000)));
        } catch (TimeoutException e) {
            System.out.printf("[KẾT QUẢ] call chậm bị cắt sau %d ms: %s%n",
                    System.currentTimeMillis() - start, e.getClass().getSimpleName());
        }

        Thread.sleep(3200); // đợi để thấy luồng nền có chạy tiếp hay không
        pool.shutdownNow();
    }

    private static String queryExchange(String symbol, long latencyMs) {
        try {
            Thread.sleep(latencyMs);
            System.out.println("   [luồng nền] truy vấn trạng thái lệnh " + symbol + " xong sau " + latencyMs + " ms");
            return "Trạng thái lệnh " + symbol + ": FILLED";
        } catch (InterruptedException e) {
            System.out.println("   [luồng nền] truy vấn " + symbol + " bị interrupt -> dừng, giải phóng thread");
            Thread.currentThread().interrupt();
            return null;
        }
    }
}
