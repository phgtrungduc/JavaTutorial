package com.tutorial.concurrency.deadlock;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * DEADLOCK KHI CHUYỂN TIỀN GIỮA HAI TÀI KHOẢN — VÀ HAI CÁCH SỬA.
 *
 * <p><b>Minh họa điều gì</b>: thread T1 chuyển A → B (khóa A rồi khóa B), thread T2 chuyển B → A
 * (khóa B rồi khóa A). Đủ bốn điều kiện Coffman (loại trừ tương hỗ, giữ và chờ, không tước đoạt,
 * chờ vòng tròn) → deadlock. Chương trình phát hiện deadlock bằng {@code ThreadMXBean} (đúng cái mà
 * {@code jstack} in ra ở cuối: "Found one Java-level deadlock"), rồi chạy lại với hai cách sửa:
 * <ol>
 *   <li><b>Thứ tự khóa toàn cục</b>: luôn khóa tài khoản có id nhỏ hơn trước → phá điều kiện "chờ vòng tròn".</li>
 *   <li><b>tryLock có timeout</b>: không lấy được khóa thứ hai thì nhả khóa thứ nhất, lùi lại ngẫu nhiên rồi thử lại
 *       → phá điều kiện "giữ và chờ". Lùi ngẫu nhiên (jitter) để tránh livelock.</li>
 * </ol>
 * Xem {@code 03-concurrency/01-thread-co-ban-va-dong-bo.md}, Phần 7.1 (deadlock), 7.2 (livelock);
 * {@code 02-java-memory-model-locks-atomic.md}, Phần 6.5 (tryLock).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 03-concurrency/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.concurrency.deadlock.TransferDeadlockDemo}
 *
 * <p><b>Kết quả mong đợi</b>: phần 1 in "[KẾT QUẢ] DEADLOCK" kèm hai thread BLOCKED, mỗi thread giữ một
 * monitor và chờ monitor của thread kia (xác suất rất cao vì mỗi thread chuyển hàng triệu lần).
 * Phần 2 và 3 chạy xong, tổng tiền hai tài khoản vẫn bảo toàn.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Trong lúc phần 1 đang chờ, mở terminal khác chạy {@code jps -l} rồi {@code jstack <pid>}: kéo xuống cuối
 *       sẽ thấy "Found one Java-level deadlock" — kỹ năng hay được hỏi khi điều tra sự cố production.
 *       (Tăng {@code DETECT_AFTER_MS} lên 30000 để kịp gõ lệnh.)</li>
 *   <li>Trong {@code transferOrdered}, đảo điều kiện thành {@code from.id > to.id}: vẫn đúng! Quan trọng là
 *       MỌI thread dùng CÙNG một thứ tự, không quan trọng tăng hay giảm.</li>
 *   <li>Trong {@code transferWithTryLock}, bỏ dòng {@code Thread.sleep(...)} lùi ngẫu nhiên: vẫn không deadlock
 *       nhưng số lần retry tăng vọt — đó là mầm của livelock.</li>
 * </ol>
 */
public class TransferDeadlockDemo {

    static final long DETECT_AFTER_MS = 2000;
    static final int TRANSFERS_PER_THREAD = 200_000;

    public static final class Account {
        final long id;
        long balance;
        final ReentrantLock lock = new ReentrantLock(); // chỉ dùng cho cách sửa tryLock

        public Account(long id, long balance) { this.id = id; this.balance = balance; }
        public long balance() { return balance; }
    }

    /** SAI: thứ tự khóa phụ thuộc vào chiều chuyển tiền → hai chiều ngược nhau sẽ chờ vòng tròn. */
    static void transferNaive(Account from, Account to, long amount) {
        synchronized (from) {
            synchronized (to) {
                from.balance -= amount;
                to.balance += amount;
            }
        }
    }

    /** SỬA 1: luôn khóa theo thứ tự id tăng dần, bất kể chiều chuyển. */
    public static void transferOrdered(Account from, Account to, long amount) {
        Account first = from.id < to.id ? from : to;
        Account second = first == from ? to : from;
        synchronized (first) {
            synchronized (second) {
                from.balance -= amount;
                to.balance += amount;
            }
        }
    }

    /** SỬA 2: tryLock có timeout; thất bại thì nhả hết, lùi ngẫu nhiên, thử lại. Trả về số lần retry. */
    public static int transferWithTryLock(Account from, Account to, long amount) throws InterruptedException {
        int retries = 0;
        while (true) {
            if (from.lock.tryLock(10, TimeUnit.MILLISECONDS)) {
                try {
                    if (to.lock.tryLock()) {   // khóa thứ hai: thử ngay, không chờ — đang giữ khóa thì đừng ngồi đợi
                        try {
                            from.balance -= amount;
                            to.balance += amount;
                            return retries;
                        } finally {
                            to.lock.unlock();
                        }
                    }
                } finally {
                    from.lock.unlock();        // không lấy được khóa thứ hai → nhả khóa thứ nhất (phá "giữ và chờ")
                }
            }
            retries++;
            Thread.sleep(0, ThreadLocalRandom.current().nextInt(1, 100_000)); // lùi ngẫu nhiên để tránh livelock
        }
    }

    interface Transfer { void run(Account from, Account to, long amount) throws InterruptedException; }

    public static void main(String[] args) throws InterruptedException {
        System.out.println("=== 1. Bản ngây thơ: synchronized(from) rồi synchronized(to) ===");
        runScenario("naive", TransferDeadlockDemo::transferNaive, true);

        System.out.println("\n=== 2. Sửa bằng thứ tự khóa theo id ===");
        runScenario("ordered", TransferDeadlockDemo::transferOrdered, false);

        System.out.println("\n=== 3. Sửa bằng tryLock + timeout + lùi ngẫu nhiên ===");
        runScenario("tryLock", TransferDeadlockDemo::transferWithTryLock, false);
    }

    private static void runScenario(String name, Transfer transfer, boolean expectDeadlock) throws InterruptedException {
        Account a = new Account(1, 1_000_000);
        Account b = new Account(2, 1_000_000);
        Thread t1 = worker(name + "-T1(A->B)", () -> transfer.run(a, b, 1));
        Thread t2 = worker(name + "-T2(B->A)", () -> transfer.run(b, a, 1));
        t1.start();
        t2.start();

        ThreadMXBean mx = ManagementFactory.getThreadMXBean();
        long deadline = System.currentTimeMillis() + DETECT_AFTER_MS;
        while (t1.isAlive() || t2.isAlive()) {
            t1.join(100);
            if (System.currentTimeMillis() < deadline) continue;  // cho chạy một lúc rồi mới kiểm tra
            long[] deadlocked = mx.findDeadlockedThreads();       // phát hiện cả monitor (synchronized) lẫn ReentrantLock
            if (deadlocked != null) {
                System.out.println("[KẾT QUẢ] DEADLOCK — " + deadlocked.length + " thread chờ vòng tròn. Trích thread dump:");
                for (ThreadInfo info : mx.getThreadInfo(deadlocked, true, true)) {
                    System.out.printf("   \"%s\" %s, đang chờ khóa %s do \"%s\" giữ%n",
                            info.getThreadName(), info.getThreadState(), info.getLockName(), info.getLockOwnerName());
                }
                System.out.println("   (Gợi ý: jps -l để lấy pid, rồi jstack <pid> để xem đầy đủ.)");
                return; // hai thread kẹt là daemon nên không giữ JVM lại khi main kết thúc
            }
        }
        report(a, b, expectDeadlock);
    }

    private static void report(Account a, Account b, boolean expectDeadlock) {
        System.out.printf("[KẾT QUẢ] Hoàn tất. A = %,d, B = %,d, tổng = %,d (mong đợi 2,000,000)%s%n",
                a.balance, b.balance, a.balance + b.balance,
                expectDeadlock ? " — lần này may mắn không deadlock, chạy lại thử" : "");
    }

    interface Step { void run() throws InterruptedException; }

    private static Thread worker(String name, Step body) {
        Thread t = new Thread(() -> {
            try {
                for (int i = 0; i < TRANSFERS_PER_THREAD; i++) body.run();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, name);
        t.setDaemon(true);
        return t;
    }
}
