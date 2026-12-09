package com.tutorial.concurrency.jmm;

/**
 * VISIBILITY: VÒNG LẶP {@code while (!stop)} KHÔNG BAO GIỜ DỪNG KHI THIẾU {@code volatile}.
 *
 * <p><b>Minh họa điều gì</b>: thread "worker quét lệnh" chạy vòng lặp chờ cờ {@code stop}. Thread main
 * đặt {@code stop = true}. Nếu cờ KHÔNG volatile, giữa hai thread không có quan hệ happens-before nên
 * JIT được phép coi {@code stop} là bất biến trong vòng lặp và "kéo" lệnh đọc ra ngoài (hoisting):
 * {@code if (!stop) while (true) {...}}. Kết quả: worker không bao giờ thấy giá trị mới.
 * Xem {@code 03-concurrency/02-java-memory-model-locks-atomic.md}, Phần 1.1 (chương trình không bao giờ dừng),
 * Phần 2 (happens-before) và Phần 3 (volatile).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 03-concurrency/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.concurrency.jmm.VisibilityDemo}
 * hoặc {@code java 03-concurrency/examples/src/main/java/com/tutorial/concurrency/jmm/VisibilityDemo.java}.
 *
 * <p><b>Kết quả mong đợi</b> (trên HotSpot, chế độ JIT mặc định):
 * <ul>
 *   <li>Bản KHÔNG volatile: sau 3 giây worker vẫn còn sống → in "[KẾT QUẢ] TREO". Demo không treo thật vì
 *       worker là daemon thread và main chỉ chờ có hạn (join có timeout).</li>
 *   <li>Bản volatile: worker dừng gần như ngay lập tức.</li>
 * </ul>
 * <b>Lưu ý</b>: đây là hành vi PHỤ THUỘC JIT, JLS không bắt buộc nó phải xảy ra — nó chỉ "được phép" xảy ra.
 * Hầu hết lần chạy trên HotSpot sẽ thấy treo vì vòng lặp được biên dịch (OSR) trong vài trăm ms đầu.
 * Nếu máy bạn ra "dừng được" ở cả hai bản, tăng {@code WARMUP_MS} lên 2000 rồi chạy lại.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Chạy với {@code java -Xint ...VisibilityDemo.java} (tắt JIT, chỉ thông dịch): bản không volatile
 *       thường lại DỪNG được — chứng tỏ thủ phạm là tối ưu của JIT, không phải "cache CPU chưa flush".</li>
 *   <li>Thêm {@code System.out.println()} hoặc {@code Thread.onSpinWait()} vào thân vòng lặp bản không volatile:
 *       có thể lại dừng được (println có synchronized bên trong, cản JIT hoisting). Đây là may mắn,
 *       KHÔNG phải cách sửa — đừng dựa vào nó.</li>
 *   <li>Thay {@code volatile boolean} bằng {@code AtomicBoolean}: cũng đúng, vì get()/set() có ngữ nghĩa volatile.</li>
 *   <li>Dùng {@code Thread.interrupt()} + {@code isInterrupted()} thay cờ tự chế — cách dừng thread chuẩn
 *       (01-thread-co-ban, Phần 4.6).</li>
 * </ol>
 */
public class VisibilityDemo {

    static final long WARMUP_MS = 500;      // để vòng lặp đủ "nóng" cho JIT biên dịch
    static final long JOIN_TIMEOUT_MS = 3000;

    static boolean plainStop;               // KHÔNG volatile
    static volatile boolean volatileStop;   // có volatile

    public static void main(String[] args) throws InterruptedException {
        System.out.println("JVM: " + System.getProperty("java.vm.name") + " " + Runtime.version());

        // ---- Bản 1: không volatile ----
        Thread plain = new Thread(() -> {
            long spins = 0;
            while (!plainStop) {            // JIT có thể biến thành: if (!plainStop) while (true) spins++;
                spins++;
            }
            System.out.println("   worker (không volatile) đã dừng sau " + spins + " vòng");
        }, "scanner-plain");
        runAndReport("Không volatile", plain, () -> plainStop = true);

        // ---- Bản 2: có volatile ----
        Thread vol = new Thread(() -> {
            long spins = 0;
            while (!volatileStop) {         // mỗi vòng đều phải đọc lại volatileStop từ bộ nhớ chung
                spins++;
            }
            System.out.println("   worker (volatile) đã dừng sau " + spins + " vòng");
        }, "scanner-volatile");
        runAndReport("volatile", vol, () -> volatileStop = true);
    }

    private static void runAndReport(String label, Thread worker, Runnable stopAction) throws InterruptedException {
        worker.setDaemon(true);             // nếu worker treo thì JVM vẫn thoát được khi main kết thúc
        worker.start();
        Thread.sleep(WARMUP_MS);
        stopAction.run();
        System.out.println("main: đã đặt stop = true cho bản " + label);

        worker.join(JOIN_TIMEOUT_MS);       // chờ có giới hạn, không chờ mãi
        if (worker.isAlive()) {
            System.out.printf("[KẾT QUẢ] %-15s: TREO — sau %d ms worker vẫn chưa thấy stop = true (lỗi visibility)%n",
                    label, JOIN_TIMEOUT_MS);
        } else {
            System.out.printf("[KẾT QUẢ] %-15s: worker dừng bình thường%n", label);
        }
    }
}
