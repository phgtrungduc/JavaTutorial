package com.tutorial.jvm.jit;

import java.lang.management.ManagementFactory;

/**
 * <h2>Escape analysis: object không thoát khỏi method có thể không bao giờ được cấp phát</h2>
 *
 * <p>Xem {@code 02-jvm/01-jvm-memory-gc.md}, Phần 4 (4.2 các bước khi {@code new}, TLAB; 4.3 escape analysis,
 * scalar replacement) và {@code 02-jvm/02-classloading-jit-tuning.md}, Phần 4.3 (các tối ưu khác của JIT).
 *
 * <p>Method {@code distance} tạo hai record {@code Point} chỉ để tính khoảng cách Manhattan giữa hai mức giá/khối
 * lượng — chúng không thoát ra ngoài (NoEscape). Sau khi C2 biên dịch, nó thay object bằng các biến local (scalar
 * replacement) → số byte cấp phát gần như bằng 0. Ta đo bằng
 * {@code com.sun.management.ThreadMXBean#getCurrentThreadAllocatedBytes()} trước/sau 10 triệu lần gọi.
 * Để đối chứng, {@code distanceEscaping} lưu một Point vào field static (GlobalEscape) → bắt buộc cấp phát trên heap.
 *
 * <p><b>Cách chạy:</b>
 * <pre>
 * mvn -q -f 02-jvm/examples/pom.xml compile
 * java -cp 02-jvm/examples/target/classes com.tutorial.jvm.jit.EscapeAnalysisDemo
 * java -XX:-DoEscapeAnalysis -cp 02-jvm/examples/target/classes com.tutorial.jvm.jit.EscapeAnalysisDemo
 * java -Xint -cp 02-jvm/examples/target/classes com.tutorial.jvm.jit.EscapeAnalysisDemo
 * </pre>
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>Mặc định: {@code distance} ≈ 0 byte/lần gọi (sau warm-up); {@code distanceEscaping} = 32 byte/lần
 *       (một Point: header 12 byte + 2 field long 16 byte = 28, căn lề lên 32).</li>
 *   <li>{@code -XX:-DoEscapeAnalysis}: {@code distance} thành 64 byte/lần (2 Point × 32 byte).</li>
 *   <li>{@code -Xint}: không có C2 nên không có escape analysis — cũng 64 byte/lần, và chạy chậm hơn nhiều (vài giây).</li>
 * </ul>
 * Kết quả phụ thuộc quyết định của JIT (inlining, thời điểm biên dịch), nên có thể lệch đôi chút giữa các lần chạy.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Bỏ bước warm-up (gọi {@code measure} ngay): con số của {@code distance} sẽ lớn vì code còn chạy interpreter/C1.</li>
 *   <li>Cho {@code distance} trả về chính {@code Point a} thay vì một số: object thoát qua giá trị trả về → phải cấp phát
 *       (trừ khi caller cũng được inline và không để nó thoát tiếp).</li>
 *   <li>Thêm {@code -XX:+UnlockDiagnosticVMOptions -XX:+PrintEliminateAllocations} (chỉ có trên debug build) — trên bản
 *       release dùng JFR hoặc async-profiler chế độ alloc để thấy cấp phát biến mất.</li>
 * </ol>
 */
public class EscapeAnalysisDemo {

    record Point(long price, long qty) {}

    static Point lastSeen; // field static → object gán vào đây là GlobalEscape

    static long distance(long p1, long q1, long p2, long q2) {
        Point a = new Point(p1, q1); // không thoát khỏi method → ứng viên scalar replacement
        Point b = new Point(p2, q2);
        return Math.abs(a.price() - b.price()) + Math.abs(a.qty() - b.qty());
    }

    static long distanceEscaping(long p1, long q1, long p2, long q2) {
        Point a = new Point(p1, q1);
        lastSeen = a; // thoát ra ngoài → buộc phải nằm trên heap
        return Math.abs(a.price() - p2) + Math.abs(a.qty() - q2);
    }

    interface Op {
        long apply(long p1, long q1, long p2, long q2);
    }

    static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    static long run(Op op, int n) {
        long sum = 0;
        for (int i = 0; i < n; i++) {
            sum += op.apply(70_000 + (i & 1023), 100 + (i & 7), 70_500, 200);
        }
        return sum;
    }

    static double measure(String name, Op op) {
        int n = 10_000_000;
        long before = THREADS.getCurrentThreadAllocatedBytes();
        long sum = run(op, n);
        long bytes = THREADS.getCurrentThreadAllocatedBytes() - before;
        double perCall = (double) bytes / n;
        System.out.printf("[KẾT QUẢ] %-18s: %,14d byte cho %,d lần gọi ≈ %.2f byte/lần (sum=%d)%n", name, bytes, n, perCall, sum);
        return perCall;
    }

    public static void main(String[] args) {
        Op noEscape = EscapeAnalysisDemo::distance;
        Op escaping = EscapeAnalysisDemo::distanceEscaping;
        for (int i = 0; i < 5; i++) { // warm-up để C2 kịp biên dịch run/distance
            run(noEscape, 1_000_000);
            run(escaping, 1_000_000);
        }
        measure("distance (NoEscape)", noEscape);
        measure("distanceEscaping", escaping);
        System.out.println("-> nếu NoEscape ≈ 0 byte: C2 đã thay Point bằng biến local (scalar replacement)."
                + " Chạy lại với -XX:-DoEscapeAnalysis hoặc -Xint để thấy 64 byte/lần.");
    }
}
