package com.tutorial.jvm.gc;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * <h2>Xem GC log và so sánh các bộ GC (Serial, Parallel, G1, ZGC) bằng flag</h2>
 *
 * <p>Xem {@code 02-jvm/01-jvm-memory-gc.md}, Phần 6 (generational GC, minor/major/mixed/full), Phần 7 (các bộ GC
 * trong HotSpot) và {@code 02-jvm/02-classloading-jit-tuning.md}, Phần 6.2 (flag GC), Phần 8 (GC logging, 8.2 đọc
 * một dòng GC log của G1).
 *
 * <p>Mô phỏng một service xử lý lệnh: liên tục tạo object "chết trẻ" (request, DTO tạm) và giữ một cửa sổ trượt
 * 20_000 lệnh gần nhất (sống lâu hơn, bị promote lên old gen). Đúng giả thuyết generational: đa số object chết
 * trẻ. Cuối chương trình in thống kê từ {@code GarbageCollectorMXBean}: tên collector, số lần chạy, tổng thời gian.
 *
 * <p><b>Cách chạy</b> (không dùng {@code exec:java} vì cần flag JVM):
 * <pre>
 * mvn -q -f 02-jvm/examples/pom.xml compile
 * java -Xmx256m -Xlog:gc                    -cp 02-jvm/examples/target/classes com.tutorial.jvm.gc.GcLogDemo   (G1, mặc định)
 * java -Xmx256m -Xlog:gc -XX:+UseSerialGC   -cp 02-jvm/examples/target/classes com.tutorial.jvm.gc.GcLogDemo
 * java -Xmx256m -Xlog:gc -XX:+UseParallelGC -cp 02-jvm/examples/target/classes com.tutorial.jvm.gc.GcLogDemo
 * java -Xmx256m -Xlog:gc -XX:+UseZGC        -cp 02-jvm/examples/target/classes com.tutorial.jvm.gc.GcLogDemo   (JDK 21: thêm -XX:+ZGenerational)
 * java -Xmx256m "-Xlog:gc*:file=gc.log:time,uptime,level,tags" -cp 02-jvm/examples/target/classes com.tutorial.jvm.gc.GcLogDemo   (log chi tiết ra file)
 * </pre>
 * Ghi chú ZGC: JDK 21 có hai chế độ, phải bật {@code -XX:+ZGenerational} để dùng bản generational; từ JDK 23 generational
 * là mặc định và JDK 24 đã gỡ bản non-generational.
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>G1: nhiều dòng {@code Pause Young (Normal) (G1 Evacuation Pause) 60M->25M(256M) 3.123ms} — đọc là: heap trước →
 *       sau (tổng), thời gian dừng. Thỉnh thoảng có {@code Pause Young (Concurrent Start)} và {@code Concurrent Mark Cycle}.</li>
 *   <li>Serial/Parallel: {@code Pause Young (Allocation Failure)}; collector tên "Copy"/"MarkSweepCompact" hoặc
 *       "PS Scavenge"/"PS MarkSweep".</li>
 *   <li>ZGC: các pha {@code Major/Minor Collection}, thời gian pause dưới 1ms nhưng tốn CPU hơn cho việc chạy song song.</li>
 *   <li>Dòng tổng kết cuối: tên các GC bean và tổng thời gian GC — so sánh giữa các lần chạy.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Giảm {@code -Xmx64m}: GC chạy dày hơn hẳn, có thể thấy {@code Pause Full} — dấu hiệu heap quá chật.</li>
 *   <li>Tăng {@code WINDOW} lên 200_000: nhiều object sống lâu → old gen đầy nhanh, G1 chạy {@code Pause Young (Mixed)}.</li>
 *   <li>Thêm {@code -XX:MaxGCPauseMillis=10} với G1: G1 thu nhỏ young gen để giữ pause ngắn, đổi lại GC chạy nhiều lần hơn.</li>
 *   <li>Thêm {@code -Xlog:gc+heap=debug} hoặc {@code -Xlog:safepoint} để xem thêm chi tiết từng vùng.</li>
 * </ol>
 */
public class GcLogDemo {

    static final int WINDOW = 20_000;
    static final long DURATION_MS = 3_000;

    record OrderEvent(long id, String symbol, long qty, long price, byte[] raw) {}

    public static void main(String[] args) {
        System.out.println("JVM: " + System.getProperty("java.vm.name") + " " + System.getProperty("java.version")
                + ", max heap = " + Runtime.getRuntime().maxMemory() / 1024 / 1024 + " MB");
        Deque<OrderEvent> recent = new ArrayDeque<>(); // cửa sổ trượt: object sống lâu hơn
        long id = 0, checksum = 0;
        long end = System.currentTimeMillis() + DURATION_MS;
        while (System.currentTimeMillis() < end) {
            for (int i = 0; i < 10_000; i++) {
                OrderEvent e = new OrderEvent(id++, "VNM", 100, 70_000, new byte[256]); // phần lớn chết ngay
                String json = "{\"id\":" + e.id() + ",\"symbol\":\"" + e.symbol() + "\"}"; // rác tạm
                checksum += json.length();
                if (id % 10 == 0) {
                    recent.addLast(e);
                    if (recent.size() > WINDOW) recent.removeFirst();
                }
            }
        }
        System.out.println("Đã xử lý " + id + " sự kiện (checksum " + checksum + ")");

        long totalCount = 0, totalTime = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            System.out.printf("[KẾT QUẢ] GC '%s': %d lần, tổng %d ms%n", gc.getName(), gc.getCollectionCount(), gc.getCollectionTime());
            totalCount += gc.getCollectionCount();
            totalTime += gc.getCollectionTime();
        }
        System.out.println("[KẾT QUẢ] tổng: " + totalCount + " lần GC, " + totalTime + " ms"
                + " (với ZGC, 'Pauses' mới là thời gian dừng; 'Cycles' gồm cả phần chạy song song)");
    }
}
