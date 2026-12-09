package com.tutorial.advanced.resilience;

import java.util.ArrayList;
import java.util.List;

/**
 * TIMEOUT BUDGET và DEADLINE PROPAGATION: tầng trong retry lâu hơn tầng ngoài chờ ⇒ đốt tài nguyên cho kết quả
 * không còn ai cần.
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/06-resilience-va-chiu-tai.md}, Phần 2, mục 2.4 "Timeout budget:
 * tầng ngoài phải lớn hơn tổng tầng trong" (quy tắc 1 và quy tắc 3 — truyền deadline xuống).
 *
 * <p>Chuỗi gọi: CoreGW (chờ tối đa 3000ms) → order-service → pretrade-service (đang treo, mọi lời gọi đều timeout).
 * order-service cấu hình "timeout 2000ms, thử 3 lần". Thời gian là ảo (biến {@code now}), không sleep ⇒ tất định.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.resilience.TimeoutBudgetDemo} hoặc {@code java .../TimeoutBudgetDemo.java}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>Không truyền deadline: order-service bận tới t=6000ms, 3000ms cuối là công cốc (CoreGW đã trả 504 lúc 3000),
 *       lần thử thứ 3 bắt đầu khi CoreGW đã bỏ cuộc từ lâu.</li>
 *   <li>Truyền deadline (header {@code X-Request-Deadline}): lần 2 chỉ được timeout {@code 3000 - 2000 - 50 = 950ms},
 *       sau đó hết ngân sách nên dừng ⇒ 0ms công cốc. Pretrade nhận request khi còn ≤ 0ms thì từ chối ngay, không chạm DB.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi {@code GATEWAY_TIMEOUT_MS} thành 7000 (≥ 3 × 2000 + biên): bản không deadline hết lãng phí — đó là quy tắc 1.</li>
 *   <li>Đặt {@code SAFETY_MARGIN_MS = 0}: lời gọi cuối có thể kết thúc đúng lúc deadline, response về tới CoreGW thì
 *       đã muộn vài ms (do mạng). Biên an toàn tồn tại vì thế.</li>
 * </ol>
 */
public class TimeoutBudgetDemo {

    static final long GATEWAY_TIMEOUT_MS = 3_000, PER_CALL_TIMEOUT_MS = 2_000, SAFETY_MARGIN_MS = 50;
    static final int MAX_ATTEMPTS = 3;

    record Outcome(long busyUntilMs, long wastedMs, int callsStarted, int callsStartedAfterDeadline, List<String> log) {}

    static Outcome orderServiceCall(boolean propagateDeadline) {
        long deadline = GATEWAY_TIMEOUT_MS;                  // CoreGW nhận request lúc t=0
        long now = 0;
        int started = 0, startedLate = 0;
        List<String> log = new ArrayList<>();
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            long timeout = PER_CALL_TIMEOUT_MS;
            if (propagateDeadline) {
                long remaining = deadline - now - SAFETY_MARGIN_MS;
                if (remaining <= 0) { log.add("t=" + now + " hết ngân sách, dừng retry"); break; }
                timeout = Math.min(timeout, remaining);      // min(timeout riêng, thời gian còn lại - biên)
            }
            started++;
            if (now >= deadline) startedLate++;
            log.add("t=" + now + " gọi pretrade lần " + attempt + " (timeout " + timeout + "ms)");
            now += timeout;                                  // pretrade treo ⇒ chờ đủ timeout
        }
        long wasted = Math.max(0, now - deadline);
        return new Outcome(now, wasted, started, startedLate, log);
    }

    /** Phía pretrade: kiểm tra deadline TRƯỚC khi làm việc tốn kém (chương Handling Overload, Google SRE). */
    static String pretradeHandle(long nowMs, long deadlineMs) {
        if (nowMs >= deadlineMs) return "REJECT_NGAY (caller đã bỏ cuộc, không truy vấn DB)";
        return "XỬ LÝ (còn " + (deadlineMs - nowMs) + "ms)";
    }

    public static void main(String[] args) {
        Outcome naive = orderServiceCall(false);
        naive.log().forEach(l -> System.out.println("  [không deadline] " + l));
        System.out.println("[KẾT QUẢ] Không truyền deadline: bận tới t=" + naive.busyUntilMs() + "ms, công cốc " + naive.wastedMs()
                + "ms, " + naive.callsStartedAfterDeadline() + " lời gọi bắt đầu SAU khi CoreGW đã trả 504");
        Outcome budget = orderServiceCall(true);
        budget.log().forEach(l -> System.out.println("  [có deadline]    " + l));
        System.out.println("[KẾT QUẢ] Truyền deadline: bận tới t=" + budget.busyUntilMs() + "ms, công cốc " + budget.wastedMs() + "ms");
        System.out.println("[KẾT QUẢ] Pretrade nhận request lúc t=3100, deadline 3000: " + pretradeHandle(3_100, 3_000));
    }
}
