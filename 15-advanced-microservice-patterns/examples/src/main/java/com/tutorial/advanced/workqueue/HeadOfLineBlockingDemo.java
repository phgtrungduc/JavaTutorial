package com.tutorial.advanced.workqueue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * HEAD-OF-LINE BLOCKING: một lệnh chậm chặn cả hàng đợi; sửa bằng lane theo key và timeout trên lane.
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/04-work-queue-va-head-of-line-blocking.md}:
 * Phần 2 (2.1, 2.3 "Mô phỏng bằng số: một job chậm duy nhất"), Phần 3 (3.2 mỗi key dính một thread,
 * 3.3 "HOL xuất hiện: nhiều key dùng chung một thread", 3.4 cách giảm HOL: tăng lane, timeout, đo queue từng lane).
 *
 * <p>Bối cảnh: worker xử lý sự kiện lệnh theo custody (giống WorkerFactory của ORS). Một tác vụ của custody
 * "058C-SLOW" mất 500ms (vd gọi RMS bị chậm); 12 tác vụ nhanh (5ms) của 12 custody khác đến ngay sau nó.
 * Lane = {@code Executors.newSingleThreadExecutor()}: một thread + một FIFO queue, chọn lane bằng
 * {@code floorMod(key.hashCode(), n)} ⇒ cùng key luôn cùng lane ⇒ giữ thứ tự theo key.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.workqueue.HeadOfLineBlockingDemo} hoặc {@code java .../HeadOfLineBlockingDemo.java}
 *
 * <p><b>Kết quả mong đợi</b> (số ms dao động theo máy):
 * <ul>
 *   <li>1 queue: MỌI tác vụ nhanh chờ ≥ 500ms — trễ do xếp hàng, không phải do chính nó chậm.</li>
 *   <li>8 lane: đa số tác vụ nhanh xong trong vài chục ms; chỉ những custody RƠI CHUNG lane với key chậm vẫn bị chặn
 *       (HOL không biến mất, chỉ thu hẹp phạm vi — câu trả lời đúng khi bị hỏi về WorkerFactory 4 thread).</li>
 *   <li>8 lane + timeout 50ms cho thao tác chậm: không tác vụ nào chờ quá ~60ms; thao tác chậm bị hủy và
 *       phải được xử lý như kết quả UNKNOWN/thử lại sau.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi số lane 8 → 64: số custody chung lane với key chậm giảm (xác suất ~1/64 mỗi key).</li>
 *   <li>Đổi {@code Thread.sleep(SLOW_MS)} thành vòng lặp bận CPU không kiểm tra interrupt: {@code cancel(true)}
 *       không dừng được nó — timeout chỉ giải phóng lane, còn thread I/O vẫn bị chiếm (cần pool I/O có giới hạn).</li>
 *   <li>Thay lane bằng {@code Executors.newFixedThreadPool(8)} (không theo key): hết HOL nhưng hai sự kiện cùng custody
 *       có thể chạy song song và đảo thứ tự — mất bất biến single-writer.</li>
 * </ol>
 */
public class HeadOfLineBlockingDemo {

    static final long SLOW_MS = 500, FAST_MS = 5;
    static final String SLOW_KEY = "058C-SLOW";

    static final class LaneExecutor implements AutoCloseable {
        final ExecutorService[] lanes;
        final ExecutorService ioPool = Executors.newCachedThreadPool();   // nơi chạy I/O chậm khi có timeout
        final long laneTimeoutMs;                                       // <= 0: không timeout

        LaneExecutor(int n, long laneTimeoutMs) {
            this.laneTimeoutMs = laneTimeoutMs;
            lanes = new ExecutorService[n];
            for (int i = 0; i < n; i++) lanes[i] = Executors.newSingleThreadExecutor();
        }

        int laneOf(String key) { return Math.floorMod(key.hashCode(), lanes.length); }  // floorMod: không bao giờ âm

        CompletableFuture<Void> submit(String key, Runnable work) {
            return CompletableFuture.runAsync(() -> runOnLane(work), lanes[laneOf(key)]);
        }

        private void runOnLane(Runnable work) {
            if (laneTimeoutMs <= 0) { work.run(); return; }
            Future<?> f = ioPool.submit(work);
            try {
                f.get(laneTimeoutMs, TimeUnit.MILLISECONDS);
            } catch (TimeoutException te) {
                f.cancel(true);                                         // giải phóng lane; kết quả = UNKNOWN
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        @Override public void close() {
            for (ExecutorService l : lanes) l.shutdownNow();
            ioPool.shutdownNow();
        }
    }

    static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    static List<String> fastKeys() {
        List<String> keys = new ArrayList<>();
        for (int i = 1; i <= 12; i++) keys.add(String.format("058C%06d", i));
        return keys;
    }

    static void scenario(String name, int lanes, long timeoutMs) {
        try (LaneExecutor ex = new LaneExecutor(lanes, timeoutMs)) {
            long start = System.nanoTime();
            ex.submit(SLOW_KEY, () -> sleep(SLOW_MS));
            List<CompletableFuture<Long>> lat = new ArrayList<>();
            int sameLane = 0;
            for (String k : fastKeys()) {
                if (ex.laneOf(k) == ex.laneOf(SLOW_KEY)) sameLane++;
                lat.add(ex.submit(k, () -> sleep(FAST_MS)).thenApply(v -> (System.nanoTime() - start) / 1_000_000));
            }
            long max = 0, sum = 0;
            for (CompletableFuture<Long> f : lat) { long ms = f.join(); max = Math.max(max, ms); sum += ms; }
            System.out.printf("[KẾT QUẢ] %-22s tác vụ nhanh: trung bình %4d ms, chậm nhất %4d ms (%d custody chung lane với key chậm)%n",
                    name, sum / lat.size(), max, sameLane);
        }
    }

    public static void main(String[] args) {
        scenario("1 queue FIFO", 1, 0);
        scenario("8 lane theo key", 8, 0);
        scenario("8 lane + timeout 50ms", 8, 50);
    }
}
