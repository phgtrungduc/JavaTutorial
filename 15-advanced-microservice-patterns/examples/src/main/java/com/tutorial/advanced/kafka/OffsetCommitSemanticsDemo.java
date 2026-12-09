package com.tutorial.advanced.kafka;

import java.util.HashSet;
import java.util.Set;

/**
 * COMMIT OFFSET TRƯỚC hay SAU khi xử lý: mất message hay trùng message. Và rebalance giữa batch gây trùng.
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/03-kafka-nang-cao-van-hanh.md}:
 * Phần 2 (2.3 "Vòng lặp chết người": vượt {@code max.poll.interval.ms} → bị đá → commit thất bại → consumer
 * mới đọc lại từ offset cũ; 2.4 "Ngây thơ 3": offset commit trước khi xử lý xong thì crash là mất),
 * Phần 5 (5.1: commit SAU khi xử lý, pod chết trước commit ⇒ xử lý lại, hạ nguồn thấy trùng).
 *
 * <p>Mô phỏng một partition có 10 message "OrderFilled" (offset 0..9) và một consumer group lưu committed
 * offset. Hiệu ứng nghiệp vụ là mảng {@code applied[offset]} = số lần message đó được áp dụng (vd cộng tiền).
 * Crash được tiêm tại offset 5. Không có thread thật nên kết quả tất định.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.kafka.OffsetCommitSemanticsDemo} hoặc {@code java .../OffsetCommitSemanticsDemo.java}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>COMMIT_BEFORE (at-most-once): offset 5 có applied = 0 ⇒ MẤT một lần khớp lệnh.</li>
 *   <li>COMMIT_AFTER (at-least-once): offset 5 có applied = 2 ⇒ cộng tiền HAI lần.</li>
 *   <li>COMMIT_AFTER + idempotent consumer (dedup theo messageId, lưu cùng transaction với hiệu ứng): mọi offset = 1.</li>
 *   <li>Rebalance giữa batch (commit theo batch 5 message): consumer A xử lý 5,6,7 rồi bị đá, commit thất bại;
 *       consumer B đọc lại từ 5 ⇒ 5,6,7 bị áp dụng hai lần.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi {@code CRASH_AT} thành 9 với COMMIT_AFTER: trùng vẫn chỉ 1 message — số message trùng tối đa bằng số
 *       message giữa hai lần commit. Commit theo batch 500 ⇒ có thể trùng 500.</li>
 *   <li>Trong {@code rebalanceMidBatch}, đổi {@code batchSize} thành 1 (commit từng message): số trùng về 0 trong mô phỏng
 *       (thực tế vẫn còn tối đa 1 — message đang xử lý dở lúc bị đá), đổi lại tốn một round-trip commit cho mỗi message.</li>
 * </ol>
 */
public class OffsetCommitSemanticsDemo {

    enum Mode { COMMIT_BEFORE, COMMIT_AFTER, COMMIT_AFTER_IDEMPOTENT }

    static final int TOTAL = 10, CRASH_AT = 5;

    /** Trả applied[offset]: số lần hiệu ứng nghiệp vụ của từng message được áp dụng. */
    static int[] run(Mode mode, int crashAt) {
        int[] applied = new int[TOTAL];
        Set<Integer> processedIds = new HashSet<>();      // bảng processed_message trong DB (chỉ dùng cho IDEMPOTENT)
        int committed = 0;
        boolean crashed = false;
        while (committed < TOTAL) {                       // mỗi vòng while = một "đời" consumer (sau restart)
            boolean crashedNow = false;
            for (int off = committed; off < TOTAL; off++) {
                if (mode == Mode.COMMIT_BEFORE) committed = off + 1;          // commit trước
                if (mode == Mode.COMMIT_BEFORE && off == crashAt && !crashed) { crashed = crashedNow = true; break; }

                if (mode != Mode.COMMIT_AFTER_IDEMPOTENT || processedIds.add(off)) applied[off]++;   // xử lý

                if (mode != Mode.COMMIT_BEFORE && off == crashAt && !crashed) { crashed = crashedNow = true; break; }
                if (mode != Mode.COMMIT_BEFORE) committed = off + 1;          // commit sau
            }
            if (crashedNow) System.out.println("  ... consumer crash tại offset " + crashAt + ", restart từ committed=" + committed);
        }
        return applied;
    }

    /** Consumer A commit theo batch 5 message, bị đá khỏi group khi đang ở giữa batch thứ hai. */
    static int[] rebalanceMidBatch(int batchSize) {
        int[] applied = new int[TOTAL];
        int committed = 0;
        // Consumer A: batch [0..4] xong, commit 5. Batch [5..9]: xử lý 5,6,7 thì vượt max.poll.interval.ms.
        for (int off = 0; off < TOTAL; off++) {
            if (off == 8) break;                          // bị coordinator đá; commit tiếp theo sẽ CommitFailedException
            applied[off]++;
            if ((off + 1) % batchSize == 0) committed = off + 1;
        }
        // Rebalance: partition giao cho consumer B, đọc từ committed offset của group.
        for (int off = committed; off < TOTAL; off++) applied[off]++;
        return applied;
    }

    static String describe(int[] applied) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < applied.length; i++) sb.append(i).append('=').append(applied[i]).append(' ');
        return sb.toString().trim();
    }

    public static void main(String[] args) {
        for (Mode m : Mode.values()) {
            int[] a = run(m, CRASH_AT);
            System.out.printf("[KẾT QUẢ] %-24s applied: %s%n", m, describe(a));
        }
        System.out.println("[KẾT QUẢ] Rebalance giữa batch (batch=5) applied: " + describe(rebalanceMidBatch(5)));
        System.out.println("=> BEFORE: offset 5 = 0 (mất). AFTER: offset 5 = 2 (trùng). Idempotent: tất cả = 1.");
    }
}
