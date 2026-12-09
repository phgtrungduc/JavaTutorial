package com.tutorial.concurrency.virtualthreads;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.IntStream;

/**
 * VIRTUAL THREADS (JAVA 21): 10.000 TÁC VỤ I/O CHẶN — PLATFORM POOL VS VIRTUAL THREAD; VÀ PINNING VỚI {@code synchronized}.
 *
 * <p><b>Minh họa điều gì</b>:
 * <ol>
 *   <li>10.000 "lời gọi sàn" mỗi cái chặn 100 ms. Pool 200 platform thread phải chạy 50 đợt → ~5 giây.
 *       Virtual thread: mỗi task một virtual thread, khi {@code sleep} (hay I/O) nó UNMOUNT khỏi carrier, carrier đi chạy
 *       virtual thread khác → dưới 1 giây dù chỉ có 2 carrier thread. Virtual thread không làm CPU nhanh hơn, nó
 *       chỉ giúp CHỜ rẻ hơn.</li>
 *   <li>Pinning: 8 virtual thread, mỗi cái chặn 200 ms BÊN TRONG {@code synchronized} (mỗi cái một khóa riêng, nên
 *       không có tranh chấp khóa), chạy trên 2 carrier. Trên JDK 21–23, chặn trong synchronized GHIM virtual thread vào
 *       carrier → chỉ 2 cái chạy một lúc → ~800 ms. Từ JDK 24 (JEP 491) synchronized không còn ghim → ~200 ms.
 *       Bản dùng {@code ReentrantLock} thì ~200 ms trên mọi JDK — đó là lời khuyên kinh điển cho JDK 21.</li>
 * </ol>
 * Xem {@code 03-concurrency/04-concurrent-collections-virtual-threads.md}, Phần 5.2–5.6 (đặc biệt 5.5 Pinning) và 5.8.
 * Lưu ý: Scoped Values chỉ final từ JDK 25 (preview ở 21) và Structured Concurrency vẫn preview, nên module này
 * (viết cho Java 21, không bật preview) không có ví dụ chạy cho hai API đó — xem Phần 6 của file .md.
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 03-concurrency/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.concurrency.virtualthreads.VirtualThreadsDemo}
 * hoặc {@code java .../virtualthreads/VirtualThreadsDemo.java}. Demo tự đặt số carrier = 2 qua system property
 * {@code jdk.virtualThreadScheduler.parallelism} TRƯỚC khi tạo virtual thread đầu tiên.
 *
 * <p><b>Kết quả mong đợi</b>: phần 1 virtual nhanh hơn platform nhiều lần (máy tác giả: ~5,8 s so với ~0,7 s). Phần 2 phụ thuộc phiên bản JDK đang chạy:
 * demo in {@code Runtime.version()} và kết luận tương ứng (máy JDK 26 sẽ thấy synchronized ≈ ReentrantLock).
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Thay {@code Thread.sleep(100)} trong phần 1 bằng vòng lặp tính toán CPU ~100 ms: virtual thread KHÔNG còn nhanh
 *       hơn — CPU-bound thì số core mới là giới hạn.</li>
 *   <li>Chạy phần 2 trên JDK 21 ({@code java -Djdk.tracePinnedThreads=full ...}): thấy ~800 ms và stack trace chỗ bị pin.
 *       (Thuộc tính này đã bị gỡ ở JDK 24; dùng sự kiện JFR {@code jdk.VirtualThreadPinned} thay thế.)</li>
 *   <li>Bọc {@code Executors.newVirtualThreadPerTaskExecutor()} trong một fixed pool "để giới hạn": sai tư duy — không pool
 *       virtual thread; muốn giới hạn tài nguyên downstream thì dùng {@code Semaphore} (Phần 5.6).</li>
 * </ol>
 */
public class VirtualThreadsDemo {

    static final int TASKS = 10_000;

    public static void main(String[] args) throws Exception {
        // Phải đặt trước khi virtual thread đầu tiên được tạo (scheduler đọc property lúc khởi tạo).
        if (System.getProperty("jdk.virtualThreadScheduler.parallelism") == null) {
            System.setProperty("jdk.virtualThreadScheduler.parallelism", "2");
        }
        System.out.println("JDK đang chạy: " + Runtime.version() + ", số core: " + Runtime.getRuntime().availableProcessors());

        System.out.println("\n=== 1. " + TASKS + " tác vụ chặn 100 ms ===");
        long platformMs = time(() -> {
            try (ExecutorService pool = Executors.newFixedThreadPool(200)) {
                IntStream.range(0, TASKS).forEach(i -> pool.submit(() -> sleep(100)));
            } // close() chờ tất cả xong
        });
        System.out.printf("[KẾT QUẢ] FixedThreadPool(200 platform thread): %,d ms%n", platformMs);

        long virtualMs = time(() -> {
            try (ExecutorService vexec = Executors.newVirtualThreadPerTaskExecutor()) {
                IntStream.range(0, TASKS).forEach(i -> vexec.submit(() -> sleep(100)));
            }
        });
        System.out.printf("[KẾT QUẢ] newVirtualThreadPerTaskExecutor:     %,d ms (nhanh hơn ~%dx)%n",
                virtualMs, Math.max(1, platformMs / Math.max(1, virtualMs)));

        System.out.println("\n=== 2. Pinning: 8 virtual thread chặn 200 ms trong vùng khóa, 2 carrier ===");
        long syncMs = time(() -> runBlockingInLock(true));
        long lockMs = time(() -> runBlockingInLock(false));
        System.out.printf("[KẾT QUẢ] chặn trong synchronized : %,d ms%n", syncMs);
        System.out.printf("[KẾT QUẢ] chặn trong ReentrantLock: %,d ms%n", lockMs);
        if (syncMs > lockMs * 2) {
            System.out.println("-> synchronized bị PIN: virtual thread không unmount được, chỉ 2 cái chạy một lúc (hành vi JDK 21–23).");
        } else {
            System.out.println("-> Không thấy pinning với synchronized: JDK " + Runtime.version().feature()
                    + (Runtime.version().feature() >= 24 ? " đã có JEP 491." : " — có thể property parallelism không áp dụng, kiểm tra lại."));
        }
    }

    /** 8 virtual thread, mỗi cái giữ một khóa RIÊNG và ngủ 200 ms trong khóa. */
    static void runBlockingInLock(boolean useSynchronized) {
        try (ExecutorService vexec = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 8; i++) {
                Object monitor = new Object();
                ReentrantLock lock = new ReentrantLock();
                vexec.submit(() -> {
                    if (useSynchronized) {
                        synchronized (monitor) { sleep(200); }   // JDK 21–23: pin carrier trong suốt 200 ms
                    } else {
                        lock.lock();
                        try { sleep(200); } finally { lock.unlock(); } // j.u.c lock: virtual thread unmount bình thường
                    }
                });
            }
        }
    }

    static long time(Runnable r) {
        long start = System.nanoTime();
        r.run();
        return Duration.ofNanos(System.nanoTime() - start).toMillis();
    }

    static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
