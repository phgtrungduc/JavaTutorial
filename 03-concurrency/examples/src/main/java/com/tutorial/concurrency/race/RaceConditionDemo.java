package com.tutorial.concurrency.race;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;
import java.util.concurrent.locks.ReentrantLock;

/**
 * RACE CONDITION VỚI {@code count++} VÀ BỐN CÁCH SỬA.
 *
 * <p><b>Minh họa điều gì</b>: bộ đếm "số lệnh đã khớp" bị nhiều thread cùng tăng. {@code count++}
 * thực chất là ba bước đọc → cộng → ghi, nên hai thread xen kẽ nhau sẽ ghi đè kết quả của nhau
 * (mất cập nhật — lost update). Sau đó so sánh bốn cách sửa: {@code synchronized},
 * {@code ReentrantLock}, {@code AtomicLong} (CAS) và {@code LongAdder} (chia nhỏ bộ đếm).
 * <ul>
 *   <li>Xem {@code 03-concurrency/01-thread-co-ban-va-dong-bo.md}, Phần 5.1 (race condition) và 5.2–5.4 (synchronized).</li>
 *   <li>Xem {@code 03-concurrency/02-java-memory-model-locks-atomic.md}, Phần 6 (ReentrantLock),
 *       Phần 8.2 (CAS) và 8.4 (LongAdder vs AtomicLong).</li>
 * </ul>
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 03-concurrency/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.concurrency.race.RaceConditionDemo}
 * hoặc {@code java 03-concurrency/examples/src/main/java/com/tutorial/concurrency/race/RaceConditionDemo.java}.
 *
 * <p><b>Kết quả mong đợi</b>: dòng "không đồng bộ" ra một số NHỎ HƠN 8.000.000 và khác nhau mỗi lần chạy
 * (kết quả mang tính xác suất — trên máy ít core hiếm khi có thể ra đúng). Bốn dòng còn lại luôn đúng
 * 8.000.000. Thời gian chỉ để tham khảo (không phải benchmark chuẩn, không có warm-up/JMH), nhưng
 * thường thấy LongAdder nhanh nhất khi nhiều thread cùng ghi, vì mỗi thread cộng vào một "ô" riêng
 * (Cell) thay vì tranh nhau CAS trên cùng một biến.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Đổi {@code THREADS} thành 1: bản không đồng bộ cũng ra đúng — race chỉ xảy ra khi có ≥ 2 thread
 *       cùng ghi dữ liệu chung.</li>
 *   <li>Thêm {@code volatile} vào {@code UnsafeCounter.count}: vẫn SAI. volatile chỉ đảm bảo visibility,
 *       không biến đọc-cộng-ghi thành nguyên tử (02-java-memory-model, Phần 3.2).</li>
 *   <li>Trong {@code SyncCounter}, đổi {@code synchronized} trên method thành
 *       {@code synchronized (new Object()) { count++; }}: lại sai, vì mỗi lần một khóa mới — các thread
 *       không loại trừ nhau. Khóa phải là CÙNG một object.</li>
 *   <li>Tăng {@code THREADS} lên 32: khoảng cách thời gian giữa AtomicLong và LongAdder thường rõ hơn.</li>
 * </ol>
 */
public class RaceConditionDemo {

    static final int THREADS = 8;
    static final int INCREMENTS_PER_THREAD = 1_000_000;

    /** Giao diện chung để chạy cùng một bài test với nhiều cách cài đặt. */
    interface Counter {
        void increment();
        long get();
    }

    /** SAI: count++ không nguyên tử. */
    static class UnsafeCounter implements Counter {
        private long count;
        public void increment() { count++; }          // đọc count → cộng 1 → ghi count: 3 bước, có thể bị xen ngang
        public long get() { return count; }
    }

    /** Sửa 1: synchronized — khóa monitor của chính object này (this). */
    static class SyncCounter implements Counter {
        private long count;
        public synchronized void increment() { count++; }
        public synchronized long get() { return count; } // get cũng phải synchronized để thấy giá trị mới nhất
    }

    /** Sửa 2: ReentrantLock — luôn unlock trong finally. */
    static class LockCounter implements Counter {
        private final ReentrantLock lock = new ReentrantLock();
        private long count;
        public void increment() {
            lock.lock();
            try { count++; } finally { lock.unlock(); }
        }
        public long get() {
            lock.lock();
            try { return count; } finally { lock.unlock(); }
        }
    }

    /** Sửa 3: AtomicLong — vòng lặp CAS, không khóa. */
    static class AtomicCounter implements Counter {
        private final AtomicLong count = new AtomicLong();
        public void increment() { count.incrementAndGet(); }
        public long get() { return count.get(); }
    }

    /** Sửa 4: LongAdder — mỗi thread cộng vào một Cell riêng, sum() mới cộng dồn. Hợp cho metrics. */
    static class AdderCounter implements Counter {
        private final LongAdder count = new LongAdder();
        public void increment() { count.increment(); }
        public long get() { return count.sum(); }      // sum() không phải snapshot nguyên tử nếu vẫn đang có thread ghi
    }

    /** Chạy THREADS thread, mỗi thread tăng INCREMENTS_PER_THREAD lần, trả về giá trị cuối. */
    public static long runConcurrently(Counter counter, int threads, int incrementsPerThread) throws InterruptedException {
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int t = 0; t < threads; t++) {
                pool.submit(() -> {
                    for (int i = 0; i < incrementsPerThread; i++) counter.increment();
                });
            }
            pool.shutdown();
            pool.awaitTermination(1, TimeUnit.MINUTES);
        } // ExecutorService là AutoCloseable từ Java 19: close() chờ các task chạy xong
        return counter.get();
    }

    public static void main(String[] args) throws InterruptedException {
        long expected = (long) THREADS * INCREMENTS_PER_THREAD;
        System.out.printf("%d thread x %,d lần tăng, mong đợi = %,d%n%n", THREADS, INCREMENTS_PER_THREAD, expected);

        run("Không đồng bộ (count++)", new UnsafeCounter(), expected);
        run("synchronized", new SyncCounter(), expected);
        run("ReentrantLock", new LockCounter(), expected);
        run("AtomicLong (CAS)", new AtomicCounter(), expected);
        run("LongAdder", new AdderCounter(), expected);
    }

    private static void run(String label, Counter counter, long expected) throws InterruptedException {
        long start = System.nanoTime();
        long actual = runConcurrently(counter, THREADS, INCREMENTS_PER_THREAD);
        long ms = (System.nanoTime() - start) / 1_000_000;
        String verdict = actual == expected
                ? "ĐÚNG"
                : "SAI -> mất " + String.format("%,d", expected - actual) + " lần cập nhật do race";
        System.out.printf("[KẾT QUẢ] %-25s count = %,11d  (%4d ms)  %s%n", label, actual, ms, verdict);
    }
}
