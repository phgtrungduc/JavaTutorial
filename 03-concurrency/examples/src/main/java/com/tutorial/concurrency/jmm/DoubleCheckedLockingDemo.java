package com.tutorial.concurrency.jmm;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * LAZY SINGLETON: BẢN KHÔNG ĐỒNG BỘ, DOUBLE-CHECKED LOCKING (CÓ volatile) VÀ HOLDER IDIOM.
 *
 * <p><b>Minh họa điều gì</b>: một {@code ExchangeConnection} tốn kém (giả lập 50 ms khởi tạo) cần đúng MỘT instance.
 * <ol>
 *   <li>{@code NaiveHolder}: {@code if (instance == null) instance = new ...} không đồng bộ → nhiều thread cùng thấy
 *       null và tạo NHIỀU instance. Demo này tái hiện được gần như mỗi lần (nhờ CountDownLatch "bắn súng xuất phát").</li>
 *   <li>{@code DclHolder}: kiểm tra hai lần, lần hai trong synchronized, field là {@code volatile}. Đúng từ Java 5.</li>
 *   <li>{@code LazyHolder}: holder class idiom — JVM đảm bảo khởi tạo class chỉ một lần và thread-safe,
 *       không cần volatile hay synchronized. Đây là phương án nên dùng (hoặc enum singleton, xem module 11).</li>
 * </ol>
 * Lỗi KHÓ thấy hơn của DCL thiếu volatile (thread khác thấy object "nửa khởi tạo" do reordering) gần như không
 * tái hiện được trên x86 — vì vậy demo chỉ giải thích trong comment, không giả vờ chứng minh.
 * Xem {@code 03-concurrency/02-java-memory-model-locks-atomic.md}, Phần 4.1–4.4 và Phần 5 (safe publication).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 03-concurrency/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.concurrency.jmm.DoubleCheckedLockingDemo}
 *
 * <p><b>Kết quả mong đợi</b>: Naive tạo &gt; 1 instance (thường bằng số thread), DCL và Holder đúng 1.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Bỏ dòng kiểm tra lần hai bên trong synchronized của {@code DclHolder}: lại tạo nhiều instance —
 *       các thread đã lọt qua lần kiểm tra thứ nhất sẽ lần lượt vào khối synchronized và mỗi người tạo một cái.</li>
 *   <li>Bỏ {@code volatile} ở {@code DclHolder.instance}: demo vẫn ra 1 (trên x86 hầu như luôn vậy), nhưng code đã SAI
 *       theo JMM: {@code instance = new X()} có thể bị sắp xếp lại thành "gán tham chiếu trước, chạy constructor sau",
 *       thread khác đi qua lần kiểm tra thứ nhất (không khóa) sẽ dùng object chưa khởi tạo xong. "Chạy thử thấy đúng"
 *       không chứng minh được code concurrency đúng.</li>
 *   <li>Đổi {@code Thread.sleep(50)} trong constructor thành 0: Naive vẫn thường tạo &gt; 1 instance, nhưng ít hơn.</li>
 * </ol>
 */
public class DoubleCheckedLockingDemo {

    static final AtomicInteger CREATED = new AtomicInteger();

    static class ExchangeConnection {
        final String endpoint;
        ExchangeConnection() {
            CREATED.incrementAndGet();
            try { Thread.sleep(50); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            endpoint = "tcp://hose-gateway:9000";
        }
    }

    static class NaiveHolder {
        private static ExchangeConnection instance;
        static ExchangeConnection get() {
            if (instance == null) instance = new ExchangeConnection(); // check-then-act không nguyên tử
            return instance;
        }
    }

    static class DclHolder {
        private static volatile ExchangeConnection instance;      // volatile là BẮT BUỘC
        static ExchangeConnection get() {
            ExchangeConnection local = instance;                    // đọc volatile một lần vào biến cục bộ (tối ưu nhỏ)
            if (local == null) {                                    // kiểm tra 1: không khóa, đường nhanh
                synchronized (DclHolder.class) {
                    local = instance;
                    if (local == null) {                            // kiểm tra 2: trong khóa, chắc chắn
                        instance = local = new ExchangeConnection();
                    }
                }
            }
            return local;
        }
    }

    static class LazyHolder {
        private static class Holder {                              // chỉ được nạp khi get() được gọi lần đầu
            static final ExchangeConnection INSTANCE = new ExchangeConnection();
        }
        static ExchangeConnection get() { return Holder.INSTANCE; }
    }

    public static void main(String[] args) throws InterruptedException {
        test("Naive (không đồng bộ)", NaiveHolder::get);
        test("Double-checked + volatile", DclHolder::get);
        test("Holder class idiom", LazyHolder::get);
    }

    interface Getter { ExchangeConnection get(); }

    static void test(String label, Getter getter) throws InterruptedException {
        CREATED.set(0);
        int threads = 16;
        CountDownLatch startGun = new CountDownLatch(1);
        Set<ExchangeConnection> seen = ConcurrentHashMap.newKeySet();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    startGun.await();          // mọi thread cùng xuất phát một lúc để tối đa xác suất xen kẽ
                    seen.add(getter.get());
                    return null;
                });
            }
            startGun.countDown();
        }
        System.out.printf("[KẾT QUẢ] %-27s constructor chạy %2d lần, %2d instance khác nhau %s%n",
                label, CREATED.get(), seen.size(), seen.size() == 1 ? "-> ĐÚNG singleton" : "-> SAI");
    }
}
