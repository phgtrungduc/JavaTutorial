package com.tutorial.concurrency.waitnotify;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * PRODUCER–CONSUMER: BOUNDED BUFFER BẰNG {@code wait/notifyAll} VÀ BẰNG {@code ReentrantLock + Condition}.
 *
 * <p><b>Minh họa điều gì</b>: hàng đợi lệnh có sức chứa giới hạn giữa thread nhận lệnh (producer) và thread
 * gửi lệnh lên sàn (consumer). Producer phải CHỜ khi đầy, consumer phải CHỜ khi rỗng.
 * <ul>
 *   <li>Bản 1 — {@code synchronized + wait/notifyAll}: chỉ có MỘT "phòng chờ" (wait set) cho cả hai loại thread,
 *       nên phải dùng {@code notifyAll} và mọi thread tỉnh dậy đều phải kiểm tra lại điều kiện trong {@code while}.</li>
 *   <li>Bản 2 — {@code ReentrantLock} với HAI {@code Condition} {@code notFull}/{@code notEmpty}: đánh thức đúng loại
 *       thread cần đánh thức, nên {@code signal()} là đủ.</li>
 * </ul>
 * Xem {@code 03-concurrency/01-thread-co-ban-va-dong-bo.md}, Phần 6.3–6.5 và
 * {@code 02-java-memory-model-locks-atomic.md}, Phần 6.6. Production thì dùng thẳng {@code ArrayBlockingQueue}
 * ({@code 04-concurrent-collections-virtual-threads.md}, Phần 3).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 03-concurrency/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.concurrency.waitnotify.BoundedBufferDemo}
 * hoặc {@code java .../waitnotify/BoundedBufferDemo.java}.
 *
 * <p><b>Kết quả mong đợi</b>: cả hai bản đều chuyển đủ 3 x 50.000 lệnh, tổng checksum producer = consumer,
 * số phần tử tối đa từng nằm trong buffer không vượt quá CAPACITY.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Trong {@code WaitNotifyBuffer}, đổi {@code while (items.size() == capacity)} thành {@code if (...)}:
 *       có lúc buffer vượt capacity hoặc {@code removeFirst()} ném NoSuchElementException — vì spurious wakeup
 *       và vì thread khác đã "giành" mất phần tử trước khi thread vừa tỉnh lấy lại được monitor.</li>
 *   <li>Đổi {@code notifyAll()} thành {@code notify()} và đặt CAPACITY = 1, PRODUCERS = CONSUMERS = 3:
 *       chương trình có thể TREO (producer đánh thức nhầm một producer khác, mọi người cùng ngủ).
 *       Demo sẽ báo "TREO" sau 10 giây nhờ latch có timeout.</li>
 *   <li>Gọi {@code items.wait()} mà không nằm trong {@code synchronized(items)}: ném
 *       {@code IllegalMonitorStateException} — phải giữ monitor mới được wait/notify.</li>
 * </ol>
 */
public class BoundedBufferDemo {

    static final int CAPACITY = 5;
    static final int PRODUCERS = 3, CONSUMERS = 3, ORDERS_PER_PRODUCER = 50_000;

    public interface Buffer {
        void put(long orderId) throws InterruptedException;
        long take() throws InterruptedException;
    }

    /** Bản 1: monitor + wait/notifyAll. */
    public static class WaitNotifyBuffer implements Buffer {
        private final Deque<Long> items = new ArrayDeque<>();
        private final int capacity;
        int maxObservedSize;

        public WaitNotifyBuffer(int capacity) { this.capacity = capacity; }

        public synchronized void put(long orderId) throws InterruptedException {
            while (items.size() == capacity) wait();      // WHILE, không phải IF: tỉnh dậy phải kiểm tra lại
            items.addLast(orderId);
            maxObservedSize = Math.max(maxObservedSize, items.size());
            notifyAll();                                   // đánh thức cả consumer lẫn producer, ai không hợp thì ngủ lại
        }

        public synchronized long take() throws InterruptedException {
            while (items.isEmpty()) wait();
            long id = items.removeFirst();
            notifyAll();
            return id;
        }
    }

    /** Bản 2: một lock, hai Condition — producer chờ ở notFull, consumer chờ ở notEmpty. */
    public static class ConditionBuffer implements Buffer {
        private final Deque<Long> items = new ArrayDeque<>();
        private final int capacity;
        private final ReentrantLock lock = new ReentrantLock();
        private final Condition notFull = lock.newCondition();
        private final Condition notEmpty = lock.newCondition();
        int maxObservedSize;

        public ConditionBuffer(int capacity) { this.capacity = capacity; }

        public void put(long orderId) throws InterruptedException {
            lock.lock();
            try {
                while (items.size() == capacity) notFull.await();
                items.addLast(orderId);
                maxObservedSize = Math.max(maxObservedSize, items.size());
                notEmpty.signal();                         // chỉ đánh thức MỘT consumer, đúng loại cần đánh thức
            } finally {
                lock.unlock();
            }
        }

        public long take() throws InterruptedException {
            lock.lock();
            try {
                while (items.isEmpty()) notEmpty.await();
                long id = items.removeFirst();
                notFull.signal();
                return id;
            } finally {
                lock.unlock();
            }
        }
    }

    public static void main(String[] args) throws InterruptedException {
        WaitNotifyBuffer b1 = new WaitNotifyBuffer(CAPACITY);
        run("wait/notifyAll", b1);
        System.out.println("   max size từng thấy = " + b1.maxObservedSize + " (capacity " + CAPACITY + ")");

        ConditionBuffer b2 = new ConditionBuffer(CAPACITY);
        run("Lock + 2 Condition", b2);
        System.out.println("   max size từng thấy = " + b2.maxObservedSize + " (capacity " + CAPACITY + ")");
    }

    /** Chạy producer/consumer; trả về true nếu xong trong 10 giây và checksum khớp. */
    public static boolean run(String label, Buffer buffer) throws InterruptedException {
        AtomicLong produced = new AtomicLong(), consumed = new AtomicLong();
        int totalOrders = PRODUCERS * ORDERS_PER_PRODUCER;
        CountDownLatch done = new CountDownLatch(PRODUCERS + CONSUMERS);
        long start = System.nanoTime();

        for (int p = 0; p < PRODUCERS; p++) {
            int base = p * ORDERS_PER_PRODUCER;
            daemon(() -> {
                for (int i = 1; i <= ORDERS_PER_PRODUCER; i++) {
                    buffer.put(base + i);
                    produced.addAndGet(base + i);
                }
            }, done);
        }
        for (int c = 0; c < CONSUMERS; c++) {
            daemon(() -> {
                for (int i = 0; i < totalOrders / CONSUMERS; i++) consumed.addAndGet(buffer.take());
            }, done);
        }

        boolean finished = done.await(10, java.util.concurrent.TimeUnit.SECONDS);
        long ms = (System.nanoTime() - start) / 1_000_000;
        if (!finished) {
            System.out.printf("[KẾT QUẢ] %-20s TREO — quá 10 giây chưa xong (mọi thread đang ngủ chờ nhau?)%n", label);
            return false;
        }
        boolean ok = produced.get() == consumed.get();
        System.out.printf("[KẾT QUẢ] %-20s %,d lệnh trong %d ms, checksum producer=%d consumer=%d -> %s%n",
                label, totalOrders, ms, produced.get(), consumed.get(), ok ? "KHỚP" : "LỆCH");
        return ok;
    }

    interface Body { void run() throws InterruptedException; }

    private static void daemon(Body body, CountDownLatch done) {
        Thread t = new Thread(() -> {
            try { body.run(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            finally { done.countDown(); }
        });
        t.setDaemon(true);
        t.start();
    }
}
