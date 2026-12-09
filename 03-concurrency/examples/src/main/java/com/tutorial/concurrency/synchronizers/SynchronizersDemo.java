package com.tutorial.concurrency.synchronizers;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

/**
 * BA SYNCHRONIZER HAY HỎI NHẤT: {@code CountDownLatch}, {@code CyclicBarrier}, {@code Semaphore}.
 *
 * <p><b>Minh họa điều gì</b>:
 * <ol>
 *   <li><b>CountDownLatch</b> — "chờ N sự kiện, dùng một lần": hệ thống chỉ mở phiên khi 3 nguồn dữ liệu
 *       (giá HOSE, giá HNX, danh mục tài khoản) đều nạp xong. Main {@code await()}, mỗi loader {@code countDown()}.</li>
 *   <li><b>CyclicBarrier</b> — "N thread chờ NHAU, dùng lại được": 3 worker tính P&amp;L theo từng lô tài khoản;
 *       hết mỗi vòng, barrier action (chạy đúng một lần mỗi vòng) cộng tổng rồi cả nhóm sang vòng tiếp theo.</li>
 *   <li><b>Semaphore</b> — "giới hạn số truy cập đồng thời": gateway sàn chỉ cho 3 phiên gửi lệnh song song,
 *       20 thread muốn gửi; đếm số thread đồng thời tối đa thực tế.</li>
 * </ol>
 * Xem {@code 03-concurrency/04-concurrent-collections-virtual-threads.md}, Phần 4.1, 4.2, 4.3 và bảng tóm tắt 4.6.
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 03-concurrency/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.concurrency.synchronizers.SynchronizersDemo}
 *
 * <p><b>Kết quả mong đợi</b>: "MỞ PHIÊN" chỉ in sau khi cả 3 loader xong; barrier action in 2 dòng tổng vòng 1, vòng 2;
 * Semaphore: số đồng thời tối đa = 3.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Đổi {@code new CountDownLatch(3)} thành 4: main chờ mãi — demo dùng {@code await(5, SECONDS)} nên sẽ in
 *       "HẾT GIỜ chờ" thay vì treo. Luôn đặt timeout cho await trong code thật.</li>
 *   <li>Đổi {@code new Semaphore(3)} thành {@code new Semaphore(3, true)} (fair): kết quả như nhau nhưng thứ tự vào
 *       theo FIFO; bỏ {@code release()} trong finally: sau 3 lượt đầu mọi thread khác bị chặn vĩnh viễn (rò permit).</li>
 *   <li>Tạo CyclicBarrier với 4 bên nhưng chỉ chạy 3 worker: cả ba chờ mãi; nếu một thread bị interrupt/timeout,
 *       những thread khác nhận {@code BrokenBarrierException}.</li>
 * </ol>
 */
public class SynchronizersDemo {

    public static void main(String[] args) throws Exception {
        countDownLatch();
        cyclicBarrier();
        semaphore();
    }

    static void countDownLatch() throws InterruptedException {
        System.out.println("=== CountDownLatch ===");
        CountDownLatch ready = new CountDownLatch(3);
        String[] sources = {"giá HOSE", "giá HNX", "danh mục tài khoản"};
        for (int i = 0; i < sources.length; i++) {
            String src = sources[i];
            long delay = 100L * (i + 1);
            Thread.ofPlatform().daemon().start(() -> {
                sleep(delay);
                System.out.println("   nạp xong " + src);
                ready.countDown();                 // giảm bộ đếm; không chặn
            });
        }
        if (ready.await(5, TimeUnit.SECONDS)) {    // chặn đến khi bộ đếm về 0
            System.out.println("[KẾT QUẢ] MỞ PHIÊN: cả 3 nguồn đã sẵn sàng");
        } else {
            System.out.println("[KẾT QUẢ] HẾT GIỜ chờ, còn thiếu " + ready.getCount() + " nguồn");
        }
    }

    static void cyclicBarrier() throws InterruptedException {
        System.out.println("\n=== CyclicBarrier ===");
        int workers = 3, rounds = 2;
        LongAdder roundPnl = new LongAdder();
        AtomicInteger round = new AtomicInteger(1);
        // Barrier action: chạy bởi thread CUỐI CÙNG tới barrier, trước khi thả cả nhóm đi tiếp
        CyclicBarrier barrier = new CyclicBarrier(workers, () -> {
            System.out.printf("[KẾT QUẢ] vòng %d: tổng P&L = %,d%n", round.getAndIncrement(), roundPnl.sumThenReset());
        });
        try (ExecutorService pool = Executors.newFixedThreadPool(workers)) {
            for (int w = 0; w < workers; w++) {
                int id = w;
                pool.submit(() -> {
                    for (int r = 1; r <= rounds; r++) {
                        long pnl = (id + 1) * 1_000_000L * r;       // giả lập tính P&L lô tài khoản của worker này
                        roundPnl.add(pnl);
                        System.out.printf("   worker-%d xong vòng %d (P&L %,d), chờ các worker khác%n", id, r, pnl);
                        barrier.await(5, TimeUnit.SECONDS);          // dùng lại barrier cho vòng sau
                    }
                    return null;
                });
            }
        } // close() chờ các worker xong
    }

    static void semaphore() throws InterruptedException {
        System.out.println("\n=== Semaphore ===");
        Semaphore gatewaySessions = new Semaphore(3);
        AtomicInteger inFlight = new AtomicInteger(), maxInFlight = new AtomicInteger();
        try (ExecutorService pool = Executors.newFixedThreadPool(20)) {
            for (int i = 0; i < 20; i++) {
                pool.submit(() -> {
                    gatewaySessions.acquire();                       // hết permit thì chặn ở đây
                    try {
                        int now = inFlight.incrementAndGet();
                        maxInFlight.accumulateAndGet(now, Math::max);
                        sleep(50);                                   // giả lập gửi lệnh lên sàn
                        inFlight.decrementAndGet();
                    } finally {
                        gatewaySessions.release();                   // LUÔN trả permit trong finally
                    }
                    return null;
                });
            }
        }
        System.out.println("[KẾT QUẢ] 20 thread gửi lệnh, số phiên đồng thời tối đa = " + maxInFlight.get() + " (giới hạn 3)");
    }

    static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
