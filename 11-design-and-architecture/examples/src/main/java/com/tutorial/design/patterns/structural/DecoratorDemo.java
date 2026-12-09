package com.tutorial.design.patterns.structural;

import java.util.ArrayList;
import java.util.List;

/**
 * DECORATOR: XẾP CHỒNG LOGGING, ĐO THỜI GIAN, RETRY QUANH VIỆC GỬI LỆNH — KHÔNG SỬA CLASS GỐC, KHÔNG KẾ THỪA.
 *
 * <p><b>Minh họa điều gì</b>: {@code ExchangeSender} gửi lệnh lên sàn, thỉnh thoảng lỗi mạng tạm thời. Ta cần thêm logging,
 * đo thời gian và retry. Nếu dùng kế thừa sẽ bùng nổ tổ hợp class ({@code LoggingRetryingTimedSender}...). Decorator:
 * mỗi tính năng là một class implement CÙNG interface và BỌC một instance khác; ghép theo thứ tự tùy ý lúc chạy.
 * <ul>
 *   <li>Giống {@code new BufferedReader(new InputStreamReader(new FileInputStream(...)))} trong java.io.</li>
 *   <li>Spring AOP proxy ({@code @Transactional}, {@code @Retryable}, {@code @Cacheable}) về ý tưởng là decorator được sinh tự động.</li>
 *   <li>Khác Proxy ở ý định: Decorator THÊM hành vi và thường được client tự ghép; Proxy KIỂM SOÁT truy cập (lazy, bảo mật, remote).</li>
 * </ul>
 * Xem {@code 11-design-and-architecture/01-solid-design-patterns-clean-code.md}, Phần 4.2 (Decorator), 4.3 (Proxy) và 2.4
 * (Composition over Inheritance).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.patterns.structural.DecoratorDemo}
 * hoặc {@code java .../structural/DecoratorDemo.java}. Test: {@code DecoratorDemoTest}.
 *
 * <p><b>Kết quả mong đợi</b>: sender gốc lỗi 2 lần đầu; RetryingSender thử lại tới lần 3 thì thành công; log và thời gian bọc ngoài
 * cùng nên chỉ in MỘT lần cho cả ba lần thử.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Đảo thứ tự: {@code new RetryingSender(new LoggingSender(base), 3)} → log in ra cho TỪNG lần thử. Thứ tự bọc quyết định ngữ
 *       nghĩa (giống thứ tự advice trong AOP: retry nằm ngoài hay trong transaction?).</li>
 *   <li>Giảm {@code maxAttempts} xuống 2: lần gọi thất bại, exception đi xuyên qua các lớp ngoài.</li>
 * </ol>
 */
public class DecoratorDemo {

    public interface OrderSender { String send(String order); }

    /** Thành phần gốc: lỗi {@code failuresBeforeSuccess} lần đầu rồi mới thành công. */
    public static class ExchangeSender implements OrderSender {
        private int remainingFailures;
        public int calls;
        public ExchangeSender(int failuresBeforeSuccess) { this.remainingFailures = failuresBeforeSuccess; }
        public String send(String order) {
            calls++;
            if (remainingFailures-- > 0) throw new IllegalStateException("timeout tới gateway (lần gọi " + calls + ")");
            return "ACK(" + order + ")";
        }
    }

    public static class LoggingSender implements OrderSender {
        private final OrderSender inner;
        public final List<String> log = new ArrayList<>();
        public LoggingSender(OrderSender inner) { this.inner = inner; }
        public String send(String order) {
            log.add("→ gửi " + order);
            System.out.println("   [log] → gửi " + order);
            String ack = inner.send(order);            // ủy quyền cho lớp bên trong
            System.out.println("   [log] ← " + ack);
            return ack;
        }
    }

    public static class TimingSender implements OrderSender {
        private final OrderSender inner;
        public TimingSender(OrderSender inner) { this.inner = inner; }
        public String send(String order) {
            long start = System.nanoTime();
            try {
                return inner.send(order);
            } finally {
                System.out.printf("   [timing] %.2f ms%n", (System.nanoTime() - start) / 1e6);
            }
        }
    }

    public static class RetryingSender implements OrderSender {
        private final OrderSender inner;
        private final int maxAttempts;
        public RetryingSender(OrderSender inner, int maxAttempts) { this.inner = inner; this.maxAttempts = maxAttempts; }
        public String send(String order) {
            for (int attempt = 1; ; attempt++) {
                try {
                    return inner.send(order);
                } catch (IllegalStateException e) {
                    System.out.println("   [retry] lần " + attempt + " lỗi: " + e.getMessage());
                    if (attempt >= maxAttempts) throw e;
                    // Code thật: backoff + jitter, và CHỈ retry khi lệnh có idempotency key (tránh đặt trùng lệnh).
                }
            }
        }
    }

    public static void main(String[] args) {
        ExchangeSender base = new ExchangeSender(2);
        // Ghép lúc chạy: logging(timing(retry(base)))
        OrderSender sender = new LoggingSender(new TimingSender(new RetryingSender(base, 3)));
        String ack = sender.send("BUY FPT 1000@120500");
        System.out.println("[KẾT QUẢ] " + ack + " sau " + base.calls + " lần gọi sàn");
    }
}
