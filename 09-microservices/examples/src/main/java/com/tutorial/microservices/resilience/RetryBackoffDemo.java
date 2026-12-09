package com.tutorial.microservices.resilience;

import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Retry với exponential backoff + jitter; chỉ retry lỗi transient, không retry lỗi nghiệp vụ.
 * Xem 09-microservices/01-microservices-spring-cloud.md, Phần 8.4.
 *
 * <p><b>Cách chạy:</b>
 * {@code mvn -q -f 09-microservices/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.microservices.resilience.RetryBackoffDemo}
 *
 * <p><b>Kết quả mong đợi</b> (thời gian chờ có ngẫu nhiên nên khác mỗi lần chạy):
 * <ul>
 *   <li>Bảng mẫu khoảng chờ: lần 1 quanh 200 ms (100–300), lần 2 quanh 400 ms (200–600), lần 3 quanh 800 ms...
 *       Base × 2^n là exponential backoff; dao động ±50% là jitter – rải đều để 1000 client không retry cùng một mili giây
 *       (thundering herd).</li>
 *   <li>Kịch bản A: timeout 2 lần rồi thành công ở lần 3.</li>
 *   <li>Kịch bản B: sàn từ chối vì vượt room ngoại – lỗi nghiệp vụ, KHÔNG retry (1 lần gọi duy nhất).</li>
 *   <li>Kịch bản C: lỗi mãi → hết 4 lần thử thì ném exception ra ngoài.</li>
 * </ul>
 * Lưu ý nghiệp vụ: chỉ retry được thao tác idempotent. "Đặt lệnh" là POST, retry an toàn chỉ khi gửi kèm
 * idempotency key (ở đây là clientOrderId) để phía nhận bỏ qua lần trùng.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi {@code ofExponentialRandomBackoff(...)} thành {@code IntervalFunction.of(Duration.ofMillis(200))}: chờ cố định 200 ms mỗi lần.</li>
 *   <li>Đổi {@code randomizationFactor} 0.5 thành 0: hết jitter, các mẫu trong bảng giống hệt nhau.</li>
 *   <li>Xoá {@code .ignoreExceptions(...)} và đổi {@code retryExceptions} thành {@code retryExceptions(RuntimeException.class)}:
 *       kịch bản B bị retry 4 lần vô ích – lỗi nghiệp vụ thử lại bao nhiêu lần cũng vẫn sai.</li>
 * </ol>
 */
public class RetryBackoffDemo {

    static class ExchangeTimeoutException extends RuntimeException {
        ExchangeTimeoutException(String m) { super(m); }
    }

    static class ForeignRoomExceededException extends RuntimeException {
        ForeignRoomExceededException(String m) { super(m); }
    }

    public static void main(String[] args) {
        IntervalFunction backoff = IntervalFunction.ofExponentialRandomBackoff(Duration.ofMillis(200), 2.0, 0.5);

        System.out.println("== Bảng mẫu khoảng chờ (ms) – mỗi dòng 5 lần lấy mẫu ==");
        for (int attempt = 1; attempt <= 3; attempt++) {
            StringBuilder sb = new StringBuilder();
            for (int s = 0; s < 5; s++) sb.append(backoff.apply(attempt)).append(" ");
            System.out.println("chờ trước lần thử thứ " + (attempt + 1) + ": " + sb);
        }

        RetryConfig config = RetryConfig.custom()
                .maxAttempts(4)                                    // tính cả lần gọi đầu
                .intervalFunction(backoff)
                .retryExceptions(ExchangeTimeoutException.class)   // chỉ lỗi transient
                .ignoreExceptions(ForeignRoomExceededException.class)
                .build();
        Retry retry = Retry.of("exchange", config);
        Instant[] start = {Instant.now()};
        retry.getEventPublisher().onRetry(e -> System.out.printf("   [RETRY] lần thử %d lỗi (%s), chờ %d ms rồi thử lại%n",
                e.getNumberOfRetryAttempts(), e.getLastThrowable().getMessage(), e.getWaitInterval().toMillis()));

        System.out.println("\n== Kịch bản A: timeout 2 lần rồi thành công ==");
        AtomicInteger calls = new AtomicInteger();
        start[0] = Instant.now();
        String ack = retry.executeSupplier(() -> {
            int n = calls.incrementAndGet();
            log(start[0], "gọi sàn lần " + n + " (clientOrderId=OMS-0001)");
            if (n <= 2) throw new ExchangeTimeoutException("read timeout 1s");
            return "ACK OMS-0001";
        });
        System.out.println("[KẾT QUẢ] A: " + ack + " sau " + calls.get() + " lần gọi");

        System.out.println("\n== Kịch bản B: lỗi nghiệp vụ -> không retry ==");
        calls.set(0);
        start[0] = Instant.now();
        try {
            retry.executeSupplier(() -> {
                calls.incrementAndGet();
                log(start[0], "gọi sàn: BUY VNM 1.000.000 cổ (khách nước ngoài)");
                throw new ForeignRoomExceededException("vượt room ngoại");
            });
        } catch (ForeignRoomExceededException e) {
            System.out.println("[KẾT QUẢ] B: " + e.getMessage() + " – chỉ " + calls.get() + " lần gọi");
        }

        System.out.println("\n== Kịch bản C: sàn timeout mãi ==");
        calls.set(0);
        start[0] = Instant.now();
        try {
            retry.executeSupplier(() -> {
                calls.incrementAndGet();
                log(start[0], "gọi sàn lần " + calls.get());
                throw new ExchangeTimeoutException("read timeout 1s");
            });
        } catch (ExchangeTimeoutException e) {
            System.out.println("[KẾT QUẢ] C: bỏ cuộc sau " + calls.get() + " lần, ném " + e.getClass().getSimpleName()
                    + " cho tầng trên (circuit breaker / fallback xử lý tiếp)");
        }
    }

    private static void log(Instant start, String msg) {
        System.out.printf("   t=+%4d ms  %s%n", Duration.between(start, Instant.now()).toMillis(), msg);
    }
}
