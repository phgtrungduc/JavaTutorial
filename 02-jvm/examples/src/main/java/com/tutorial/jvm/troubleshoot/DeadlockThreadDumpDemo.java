package com.tutorial.jvm.troubleshoot;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;

/**
 * <h2>Tạo deadlock có chủ đích rồi chẩn đoán bằng thread dump / ThreadMXBean</h2>
 *
 * <p>Xem {@code 02-jvm/02-classloading-jit-tuning.md}, Phần 9.1 (công cụ dòng lệnh: jcmd, jstack), Phần 10
 * (10.1 cấu trúc thông tin một thread, 10.2 trạng thái thread, 10.3 phát hiện deadlock) và Phần 12.4 (ứng dụng "treo"
 * nhưng CPU thấp). Cơ chế lock và cách phòng deadlock nằm ở {@code 03-concurrency}.
 *
 * <p>Hai lệnh chuyển tiền chạy song song: T1 khóa tài khoản A rồi xin B, T2 khóa B rồi xin A → kẹt vĩnh viễn, CPU
 * gần 0%, trạng thái {@code BLOCKED}. Chương trình tự phát hiện bằng {@code ThreadMXBean.findDeadlockedThreads()}
 * (đúng thứ mà jstack dùng để in "Found one Java-level deadlock"), in ra ai giữ lock nào, chờ lock nào.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 02-jvm/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.jvm.troubleshoot.DeadlockThreadDumpDemo}
 * hoặc {@code java -cp 02-jvm/examples/target/classes com.tutorial.jvm.troubleshoot.DeadlockThreadDumpDemo 60}
 * (tham số = số giây chờ trước khi thoát, để bạn kịp lấy thread dump). Hai thread là daemon nên chương trình vẫn thoát được.
 * Nên dùng {@code java -cp}: với {@code exec:java}, plugin cố "dọn" daemon thread còn sống và chờ thêm khoảng 15 giây
 * (thread đang BLOCKED trên monitor không phản ứng với interrupt) rồi mới in cảnh báo và thoát.
 *
 * <p><b>Kết quả mong đợi:</b> in "[KẾT QUẢ] phát hiện 2 thread deadlock", mỗi thread {@code BLOCKED}, chờ lock của
 * {@code Account} do thread kia giữ, kèm stack trace dừng ở {@code transfer}.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong lúc chương trình chờ, mở terminal khác: {@code jps -l} lấy pid, rồi {@code jcmd <pid> Thread.print}
 *       (hoặc {@code jstack <pid>}) → cuối dump có mục "Found one Java-level deadlock" kèm "waiting to lock ... which is
 *       held by ...". Hoặc mở JDK Mission Control / VisualVM → tab Threads.</li>
 *   <li>Sửa {@code transfer} để luôn khóa tài khoản có id nhỏ hơn trước (lock ordering): deadlock biến mất.</li>
 *   <li>Đổi {@code synchronized} sang {@code ReentrantLock.tryLock(timeout)}: thread bỏ cuộc sau timeout thay vì kẹt mãi.</li>
 * </ol>
 */
public class DeadlockThreadDumpDemo {

    record Account(String id) {}

    static void transfer(Account from, Account to, String threadName) {
        synchronized (from) {
            sleepQuietly(100); // đủ lâu để thread kia kịp khóa tài khoản còn lại
            synchronized (to) {
                System.out.println(threadName + " chuyển xong " + from.id() + " -> " + to.id());
            }
        }
    }

    static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public static void main(String[] args) {
        int waitSeconds = args.length > 0 ? Integer.parseInt(args[0]) : 3;
        Account a = new Account("ACC-A");
        Account b = new Account("ACC-B");

        Thread t1 = new Thread(() -> transfer(a, b, "T1"), "transfer-A-to-B");
        Thread t2 = new Thread(() -> transfer(b, a, "T2"), "transfer-B-to-A");
        t1.setDaemon(true); // daemon: JVM không chờ chúng khi main kết thúc
        t2.setDaemon(true);
        t1.start();
        t2.start();
        sleepQuietly(500);

        ThreadMXBean mx = ManagementFactory.getThreadMXBean();
        long[] ids = mx.findDeadlockedThreads();
        if (ids == null) {
            System.out.println("[KẾT QUẢ] không phát hiện deadlock (đã sửa lock ordering?)");
            return;
        }
        System.out.println("[KẾT QUẢ] phát hiện " + ids.length + " thread deadlock:");
        for (ThreadInfo info : mx.getThreadInfo(ids, true, true)) {
            System.out.printf("   \"%s\" %s, chờ lock %s do \"%s\" giữ%n",
                    info.getThreadName(), info.getThreadState(), info.getLockName(), info.getLockOwnerName());
            for (StackTraceElement frame : info.getStackTrace()) {
                if (frame.getClassName().startsWith("com.tutorial")) {
                    System.out.println("        at " + frame);
                }
            }
        }
        System.out.println("PID = " + ProcessHandle.current().pid() + " — chạy 'jcmd " + ProcessHandle.current().pid()
                + " Thread.print' trong " + waitSeconds + " giây tới để xem thread dump thật.");
        sleepQuietly(waitSeconds * 1000L);
    }
}
