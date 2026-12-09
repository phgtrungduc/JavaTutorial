package com.tutorial.design.systemdesign;

import java.util.function.LongSupplier;

/**
 * RATE LIMITER: THUẬT TOÁN TOKEN BUCKET (CHO PHÉP BURST, GIỮ TỐC ĐỘ TRUNG BÌNH).
 *
 * <p><b>Minh họa điều gì</b>: giới hạn mỗi tài khoản đặt tối đa {@code refillPerSecond} lệnh/giây trung bình, nhưng cho phép
 * dồn tối đa {@code capacity} lệnh một lúc (burst). Cơ chế:
 * <ol>
 *   <li>Thùng chứa tối đa {@code capacity} token, ban đầu đầy.</li>
 *   <li>Token được nạp lại liên tục với tốc độ {@code refillPerSecond}. Không cần thread nền: mỗi lần gọi ta tính
 *       "lazy refill" = thời gian trôi qua x tốc độ, cộng vào rồi cắt ở capacity.</li>
 *   <li>Mỗi request lấy 1 token; hết token → từ chối (HTTP 429 + header {@code Retry-After}).</li>
 * </ol>
 * Bộ nhớ O(1) mỗi key, đó là lý do token bucket phổ biến nhất (Bucket4j, Spring Cloud Gateway {@code RedisRateLimiter}).
 * Bản này chạy trong MỘT JVM; nhiều instance thì trạng thái phải nằm ở Redis và đọc-tính-ghi nguyên tử bằng Lua script.
 * Đồng hồ được TIÊM VÀO ({@code LongSupplier} nano giây) để test không phải {@code sleep} — kỹ thuật nên nói khi phỏng vấn.
 * Xem {@code 11-design-and-architecture/02-system-design.md}, Phần 7.2 (thuật toán), 7.3 (phân tán với Redis), 9.2.
 * Bản dùng Semaphore/ScheduledExecutor có ở {@code 03-concurrency/04-...md}, Phần 7.2.
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.systemdesign.TokenBucketRateLimiter}
 * hoặc {@code java .../systemdesign/TokenBucketRateLimiter.java}. Test: {@code TokenBucketRateLimiterTest} (dùng đồng hồ giả).
 *
 * <p><b>Kết quả mong đợi</b>: capacity 5, nạp 2 token/giây: 8 request dồn dập → 5 được, 3 bị từ chối; chờ 1 giây → được thêm 2.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Đặt capacity = 1: không còn burst, thành giới hạn đều đặn (gần với leaky bucket).</li>
 *   <li>Bỏ {@code Math.min(capacity, ...)} trong {@code refill}: để lâu không gọi, token tích vô hạn → burst khổng lồ phá tác dụng giới hạn.</li>
 *   <li>Bỏ {@code synchronized} và gọi từ 8 thread: hai thread cùng thấy còn 1 token, cùng được cho qua (race check-then-act).</li>
 * </ol>
 */
public class TokenBucketRateLimiter {

    private final long capacity;
    private final double refillPerNano;
    private final LongSupplier nanoClock;
    private double tokens;
    private long lastRefillNanos;

    public TokenBucketRateLimiter(long capacity, double refillPerSecond, LongSupplier nanoClock) {
        if (capacity <= 0 || refillPerSecond <= 0) throw new IllegalArgumentException("capacity và refill phải > 0");
        this.capacity = capacity;
        this.refillPerNano = refillPerSecond / 1_000_000_000.0;
        this.nanoClock = nanoClock;
        this.tokens = capacity;                       // ban đầu đầy thùng
        this.lastRefillNanos = nanoClock.getAsLong();
    }

    public TokenBucketRateLimiter(long capacity, double refillPerSecond) {
        this(capacity, refillPerSecond, System::nanoTime);
    }

    /** Lấy 1 token nếu có. synchronized vì refill + kiểm tra + trừ phải nguyên tử. */
    public synchronized boolean tryAcquire() {
        refill();
        if (tokens >= 1) {
            tokens -= 1;
            return true;
        }
        return false;
    }

    /** Bao lâu nữa (ms) thì có 1 token — dùng cho header Retry-After. */
    public synchronized long millisUntilNextToken() {
        refill();
        return tokens >= 1 ? 0 : (long) Math.ceil((1 - tokens) / refillPerNano / 1_000_000);
    }

    private void refill() {
        long now = nanoClock.getAsLong();
        tokens = Math.min(capacity, tokens + (now - lastRefillNanos) * refillPerNano); // lazy refill, cắt ở capacity
        lastRefillNanos = now;
    }

    public static void main(String[] args) throws InterruptedException {
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(5, 2);
        StringBuilder burst = new StringBuilder();
        for (int i = 1; i <= 8; i++) burst.append(limiter.tryAcquire() ? "✔" : "✘");
        System.out.println("[KẾT QUẢ] 8 lệnh dồn dập (capacity 5): " + burst
                + " — lệnh bị từ chối nhận 429, Retry-After ≈ " + limiter.millisUntilNextToken() + " ms");

        Thread.sleep(1_000);
        StringBuilder after = new StringBuilder();
        for (int i = 1; i <= 4; i++) after.append(limiter.tryAcquire() ? "✔" : "✘");
        System.out.println("[KẾT QUẢ] sau 1 giây (nạp 2 token/giây): " + after);
    }
}
