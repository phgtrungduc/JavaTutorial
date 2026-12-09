package com.tutorial.advanced.resilience;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * LOAD SHEDDING: nhận hết thì chết hết. Hàng đợi vô hạn vs giới hạn số request trong hệ thống + từ chối sớm (503).
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/06-resilience-va-chiu-tai.md}:
 * Phần 1 (1.2 Little's Law {@code L = λ × W}, 1.5 "giới hạn W và giới hạn L"),
 * Phần 5 (5.1 "nhận hết thì chết hết", 5.3 từ chối sớm với 503 + Retry-After, 5.6 queue có giới hạn).
 *
 * <p>Mô phỏng sự kiện rời rạc (không thread, không sleep ⇒ tất định): ORS có 4 worker, mỗi lệnh mất 50ms
 * ⇒ năng lực 80 lệnh/s. Giờ ATO, lệnh đến 160 lệnh/s trong 2 giây (gấp đôi năng lực). Client (CoreGW) timeout 300ms:
 * lệnh nào xong sau 300ms coi như vô ích — client đã bỏ đi, nhưng server vẫn tốn công xử lý.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.resilience.LoadSheddingDemo} hoặc {@code java .../LoadSheddingDemo.java}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>Queue vô hạn: latency tăng tuyến tính theo thời gian (tới hơn 1 giây), phần lớn lệnh xong SAU khi client đã
 *       timeout ⇒ goodput (lệnh hữu ích) rất thấp, toàn bộ công sức thành vô ích.</li>
 *   <li>Giới hạn 8 lệnh trong hệ thống (4 đang chạy + 4 chờ): lệnh vượt bị trả 503 NGAY (client có thể retry có jitter
 *       hoặc báo người dùng), lệnh được nhận đều xong trong ≤ 100ms ⇒ goodput ≈ năng lực 80 lệnh/s.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi {@code ARRIVAL_INTERVAL_MS} thành 15 (≈ 67 lệnh/s, dưới năng lực): hai chiến lược cho kết quả như nhau —
 *       load shedding chỉ "kích hoạt" khi quá tải.</li>
 *   <li>Đổi limit 8 thành 40: lệnh được nhận chờ tới 40/4 × 50 = 500ms &gt; timeout ⇒ lại có lệnh vô ích. Dùng Little's
 *       Law chọn limit: L = λ × W = 80/s × 0,3s ≈ 24 là trần, nên chọn thấp hơn khá nhiều.</li>
 * </ol>
 */
public class LoadSheddingDemo {

    static final int WORKERS = 4;
    static final long SERVICE_MS = 50, CLIENT_TIMEOUT_MS = 300, DURATION_MS = 2_000;
    static final double ARRIVAL_INTERVAL_MS = 6.25;          // 160 lệnh/s

    record Result(int arrived, int rejected, int goodput, int wasted, long p99LatencyMs) {}

    /** maxInSystem <= 0 nghĩa là queue vô hạn. */
    static Result simulate(int maxInSystem) {
        long[] workerFreeAt = new long[WORKERS];
        List<Long> finishTimes = new ArrayList<>();          // thời điểm xong của các lệnh đã nhận
        List<Long> latencies = new ArrayList<>();
        int arrived = 0, rejected = 0, goodput = 0, wasted = 0;
        for (double t = 0; t < DURATION_MS; t += ARRIVAL_INTERVAL_MS) {
            long now = (long) t;
            arrived++;
            final long nowF = now;
            finishTimes.removeIf(f -> f <= nowF);            // lệnh đã xong rời hệ thống
            if (maxInSystem > 0 && finishTimes.size() >= maxInSystem) { rejected++; continue; }  // 503 ngay, tốn ~0ms
            int w = 0;                                       // FIFO: lệnh vào worker rảnh sớm nhất
            for (int i = 1; i < WORKERS; i++) if (workerFreeAt[i] < workerFreeAt[w]) w = i;
            long start = Math.max(now, workerFreeAt[w]);
            long finish = start + SERVICE_MS;
            workerFreeAt[w] = finish;
            finishTimes.add(finish);
            long latency = finish - now;
            latencies.add(latency);
            if (latency <= CLIENT_TIMEOUT_MS) goodput++; else wasted++;   // xong sau timeout = công cốc
        }
        Collections.sort(latencies);
        long p99 = latencies.isEmpty() ? 0 : latencies.get((int) Math.ceil(latencies.size() * 0.99) - 1);
        return new Result(arrived, rejected, goodput, wasted, p99);
    }

    public static void main(String[] args) {
        System.out.printf("Năng lực = %d worker / %dms = %.0f lệnh/s; tải đến = %.0f lệnh/s%n",
                WORKERS, SERVICE_MS, WORKERS * 1000.0 / SERVICE_MS, 1000 / ARRIVAL_INTERVAL_MS);
        Result unbounded = simulate(0);
        Result bounded = simulate(8);
        System.out.println("[KẾT QUẢ] Queue vô hạn   : " + unbounded + " -> phần lớn là công cốc");
        System.out.println("[KẾT QUẢ] Giới hạn L = 8 : " + bounded + " -> từ chối sớm, phần nhận được đều hữu ích");
        System.out.printf("Little's Law: với L = 8 và λ_nhận = 80/s thì W = L/λ = %.0f ms%n", 8 / 80.0 * 1000);
    }
}
