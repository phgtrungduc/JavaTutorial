package com.tutorial.advanced.resilience;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * TOKEN BUCKET RATE LIMITER theo từng tài khoản: cho phép burst ngắn, chặn tốc độ trung bình, cô lập "khách ồn ào".
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/06-resilience-va-chiu-tai.md}, Phần 6 (6.1 "một khách hàng làm
 * chậm tất cả", 6.3 các thuật toán — token bucket, 6.6 đặt rate limit theo cái gì). Bản phân tán bằng Redis + Lua
 * ở 6.4 dùng đúng công thức nạp token dưới đây, chỉ khác là chạy nguyên tử trong Redis.
 *
 * <p>Thuật toán: bucket chứa tối đa {@code capacity} token, nạp {@code refillPerSec} token/giây (tính lười theo thời
 * gian trôi qua, không cần thread nạp). Mỗi request tiêu 1 token; hết token thì 429. Đồng hồ thủ công ⇒ tất định.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.resilience.TokenBucketRateLimiterDemo} hoặc {@code java .../TokenBucketRateLimiterDemo.java}
 *
 * <p><b>Kết quả mong đợi:</b> bot của tài khoản A bắn 15 lệnh cùng lúc: 10 qua (burst = capacity), 5 bị 429.
 * Sau 1 giây có thêm 5 token. Tài khoản B đặt lệnh bình thường không bị ảnh hưởng vì bucket tách theo tài khoản.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Dùng MỘT bucket chung cho mọi tài khoản (bỏ {@code computeIfAbsent}, dùng một biến): lệnh của B bị 429 vì A
 *       đã tiêu hết token — đúng bài toán 6.1.</li>
 *   <li>Đổi {@code capacity} thành 1: thành "leaky bucket" gần như không cho burst; người dùng bấm 2 lần liền là bị chặn.</li>
 * </ol>
 */
public class TokenBucketRateLimiterDemo {

    static final class ManualClock {
        long nanos;
        void advanceMillis(long ms) { nanos += ms * 1_000_000; }
    }

    static final class TokenBucket {
        private final double capacity, refillPerNano;
        private double tokens;
        private long lastRefill;
        private final ManualClock clock;

        TokenBucket(double capacity, double refillPerSec, ManualClock clock) {
            this.capacity = capacity;
            this.refillPerNano = refillPerSec / 1e9;
            this.tokens = capacity;                             // bắt đầu đầy: cho phép burst ngay
            this.clock = clock;
            this.lastRefill = clock.nanos;
        }

        synchronized boolean tryAcquire() {
            long now = clock.nanos;
            tokens = Math.min(capacity, tokens + (now - lastRefill) * refillPerNano);   // nạp lười
            lastRefill = now;
            if (tokens >= 1) { tokens -= 1; return true; }
            return false;
        }
    }

    static final class PerAccountLimiter {
        final Map<String, TokenBucket> buckets = new ConcurrentHashMap<>();
        final ManualClock clock;
        final double capacity, refillPerSec;
        PerAccountLimiter(double capacity, double refillPerSec, ManualClock clock) {
            this.capacity = capacity; this.refillPerSec = refillPerSec; this.clock = clock;
        }
        boolean allow(String account) {
            return buckets.computeIfAbsent(account, a -> new TokenBucket(capacity, refillPerSec, clock)).tryAcquire();
        }
    }

    static int countAllowed(PerAccountLimiter l, String account, int requests) {
        int ok = 0;
        for (int i = 0; i < requests; i++) if (l.allow(account)) ok++;
        return ok;
    }

    public static void main(String[] args) {
        ManualClock clock = new ManualClock();
        PerAccountLimiter limiter = new PerAccountLimiter(10, 5, clock);
        int burst = countAllowed(limiter, "058C-BOT", 15);
        System.out.println("[KẾT QUẢ] t=0s   bot A bắn 15 lệnh: " + burst + " qua, " + (15 - burst) + " bị 429");
        System.out.println("[KẾT QUẢ] t=0s   tài khoản B đặt 3 lệnh: " + countAllowed(limiter, "058C-NORMAL", 3) + " qua (không bị A ảnh hưởng)");
        clock.advanceMillis(1_000);
        System.out.println("[KẾT QUẢ] t=1s   bot A bắn 15 lệnh: " + countAllowed(limiter, "058C-BOT", 15) + " qua (nạp 5 token/giây)");
        clock.advanceMillis(10_000);
        System.out.println("[KẾT QUẢ] t=11s  bot A bắn 15 lệnh: " + countAllowed(limiter, "058C-BOT", 15) + " qua (bucket đầy lại, tối đa 10)");
    }
}
