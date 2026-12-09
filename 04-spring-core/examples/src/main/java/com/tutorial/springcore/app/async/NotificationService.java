package com.tutorial.springcore.app.async;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;

/**
 * {@code @Async} cũng chạy bằng proxy, nên cũng dính self-invocation.
 * Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 4 (cuối mục 4.2) và Phần 10 (mục 10.2).
 *
 * <p>Mỗi method trả về TÊN THREAD đã chạy nó, để test thấy được có thực sự sang thread khác hay không.
 * Test: {@code AsyncSelfInvocationTest}.
 */
@Service
public class NotificationService {

    @Async   // Boot tự cấu hình ThreadPoolTaskExecutor, thread tên "task-1", "task-2"...
    public CompletableFuture<String> sendOrderFilled(String orderId) {
        return CompletableFuture.completedFuture(Thread.currentThread().getName());
    }

    /** Gọi nội bộ method @Async: không qua proxy → chạy ĐỒNG BỘ trên thread của caller. */
    public CompletableFuture<String> sendBatch(String orderId) {
        return sendOrderFilled(orderId);
    }
}
