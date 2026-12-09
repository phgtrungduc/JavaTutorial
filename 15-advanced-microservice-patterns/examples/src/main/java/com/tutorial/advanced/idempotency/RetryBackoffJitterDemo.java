package com.tutorial.advanced.idempotency;

import java.util.Random;

/**
 * EXPONENTIAL BACKOFF + JITTER và RETRY BUDGET: vì sao retry "cho chắc" lại đánh sập hệ thống.
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/01-idempotency-va-retry-an-toan.md}:
 * Phần 8 (8.3 exponential backoff, 8.4 jitter — công thức của Marc Brooker), Phần 9 (9.1 retry
 * amplification, 9.4 retry budget bằng token bucket).
 *
 * <p>Bối cảnh: 1.000 client (app giao dịch) cùng nhận lỗi từ dịch vụ giá lúc T=0 (vd ATO).
 * Ta tính thời điểm gửi lần thử thứ 5 (sau 4 lần chờ) của từng client theo 3 chiến lược, gom
 * vào từng ô 50ms và in ô đông nhất ("đỉnh sóng"). Random có seed cố định nên kết quả lặp lại được.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.idempotency.RetryBackoffJitterDemo}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>Không jitter: cả 1.000 request rơi vào CÙNG một ô (t=1500ms) — một cơn bão nhân tạo.</li>
 *   <li>Full jitter / decorrelated jitter: đỉnh chỉ còn vài chục request, rải đều theo thời gian.</li>
 *   <li>Dependency sập hẳn: "retry 3 lần" nhân tải x4; qua 3 tầng mỗi tầng 3 lần thử là x27.
 *       Retry budget (10% số thành công, tối đa 100 token) chỉ tăng tải ~10%.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi {@code CLIENTS} lên 10.000: đỉnh không jitter tăng đúng 10 lần, full jitter tăng ít hơn nhiều so với tổng.</li>
 *   <li>Đổi {@code TOKEN_PER_SUCCESS} thành 1.0: budget không còn tác dụng hãm khi sập kéo dài vì token đầy sẵn rất nhiều.</li>
 *   <li>Đổi {@code layers} trong main thành 4: amplification 3^4 = 81 — lý do quy tắc "chỉ retry ở một tầng" (9.3).</li>
 * </ol>
 */
public class RetryBackoffJitterDemo {

    enum Strategy { NO_JITTER, FULL_JITTER, DECORRELATED }

    static final long BASE_MS = 100, CAP_MS = 5_000;
    static final int CLIENTS = 1_000, BUCKET_MS = 50;

    /** Thời gian chờ trước lần thử kế tiếp. attempt bắt đầu từ 0; prev chỉ dùng cho decorrelated. */
    static long sleepMs(Strategy s, int attempt, long prev, Random rnd) {
        long exp = Math.min(CAP_MS, BASE_MS * (1L << Math.min(attempt, 30)));   // chặn để không tràn số
        return switch (s) {
            case NO_JITTER -> exp;
            case FULL_JITTER -> (long) (rnd.nextDouble() * (exp + 1));            // random(0, exp)
            case DECORRELATED -> Math.min(CAP_MS, BASE_MS + (long) (rnd.nextDouble() * (prev * 3 - BASE_MS + 1)));
        };
    }

    /** Số request nhiều nhất trong một ô 50ms tại lần thử thứ 5 của tất cả client. */
    static int peakBucket(Strategy s, int clients, long seed) {
        Random rnd = new Random(seed);
        int[] buckets = new int[(int) (CAP_MS * 5 / BUCKET_MS) + 2];
        for (int c = 0; c < clients; c++) {
            long t = 0, prev = BASE_MS;
            for (int attempt = 0; attempt < 4; attempt++) {
                prev = sleepMs(s, attempt, prev, rnd);
                t += prev;
            }
            buckets[(int) (t / BUCKET_MS)]++;
        }
        int peak = 0;
        for (int b : buckets) peak = Math.max(peak, b);
        return peak;
    }

    /** Retry budget: mỗi thành công nạp 0.1 token, mỗi lần retry tiêu 1 token (giống gRPC retryThrottling). */
    static final class RetryBudget {
        static final double TOKEN_PER_SUCCESS = 0.1, MAX_TOKENS = 100;
        private double tokens = MAX_TOKENS;
        synchronized void onSuccess() { tokens = Math.min(MAX_TOKENS, tokens + TOKEN_PER_SUCCESS); }
        synchronized boolean tryAcquireRetry() {
            if (tokens >= 1) { tokens -= 1; return true; }
            return false;
        }
    }

    /** Dependency lỗi 100%: tổng số lời gọi khi mỗi request được thử tối đa maxAttempts lần. */
    static long callsWithFixedRetry(int requests, int maxAttempts) {
        return (long) requests * maxAttempts;   // lần nào cũng lỗi ⇒ dùng hết số lần thử
    }

    /** Dependency lỗi 100%: tổng số lời gọi khi có retry budget (vẫn tối đa maxAttempts mỗi request). */
    static long callsWithBudget(int requests, int maxAttempts, RetryBudget budget) {
        long calls = 0;
        for (int r = 0; r < requests; r++) {
            calls++;                                          // lần gọi đầu luôn được phép
            for (int a = 1; a < maxAttempts && budget.tryAcquireRetry(); a++) calls++;
        }
        return calls;
    }

    public static void main(String[] args) {
        for (Strategy s : Strategy.values()) {
            System.out.printf("[KẾT QUẢ] %-13s đỉnh sóng = %4d / %d request trong một ô %dms%n",
                    s, peakBucket(s, CLIENTS, 42), CLIENTS, BUCKET_MS);
        }
        int requests = 1_000, attempts = 4, layers = 3;
        System.out.printf("[KẾT QUẢ] Dependency sập, retry 3 lần (4 lần thử): %d lời gọi cho %d request (x%.1f)%n",
                callsWithFixedRetry(requests, attempts), requests, (double) callsWithFixedRetry(requests, attempts) / requests);
        System.out.printf("[KẾT QUẢ] %d tầng, mỗi tầng 3 lần thử: tầng đáy nhận x%d tải%n", layers, (int) Math.pow(3, layers));
        long budgeted = callsWithBudget(requests, attempts, new RetryBudget());
        System.out.printf("[KẾT QUẢ] Có retry budget: %d lời gọi (x%.2f) -> tải gần như không tăng khi sập%n",
                budgeted, (double) budgeted / requests);
    }
}
