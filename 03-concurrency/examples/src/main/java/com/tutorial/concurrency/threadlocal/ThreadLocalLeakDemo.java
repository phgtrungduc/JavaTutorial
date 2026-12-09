package com.tutorial.concurrency.threadlocal;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * THREADLOCAL TRONG THREAD POOL: DỮ LIỆU "RÒ" SANG REQUEST SAU VÀ CÁCH DỌN ĐÚNG.
 *
 * <p><b>Minh họa điều gì</b>: {@code UserContext} lưu tài khoản đang đăng nhập trong ThreadLocal (giống
 * {@code SecurityContextHolder} của Spring Security hay MDC của logging). Thread trong pool KHÔNG chết sau mỗi
 * request, nên giá trị ThreadLocal còn nằm lại trên thread đó:
 * <ol>
 *   <li>Request 1 (khách hàng A) set context nhưng quên {@code remove()}.</li>
 *   <li>Request 2 (request ẩn danh, không set gì) chạy trên CÙNG thread → đọc được tài khoản của A.
 *       Trong hệ thống giao dịch, đây là lỗi bảo mật: đặt lệnh nhầm tài khoản.</li>
 *   <li>Cách sửa: luôn {@code try { set } finally { remove() }}. Ngoài lỗi lẫn dữ liệu còn là memory leak: value bị
 *       giữ bởi ThreadLocalMap của thread sống lâu (trong app server còn giữ cả ClassLoader của webapp cũ).</li>
 * </ol>
 * Xem {@code 03-concurrency/01-thread-co-ban-va-dong-bo.md}, Phần 8.1–8.4.
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 03-concurrency/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.concurrency.threadlocal.ThreadLocalLeakDemo}
 * hoặc {@code java .../threadlocal/ThreadLocalLeakDemo.java}.
 *
 * <p><b>Kết quả mong đợi</b>: bản quên remove: request ẩn danh thấy "ACC-A" (RÒ DỮ LIỆU). Bản có finally: thấy null.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Đổi pool thành {@code Executors.newFixedThreadPool(2)}: request 2 có thể rơi vào thread khác và "có vẻ" không lỗi
 *       — lỗi kiểu này chập chờn, chỉ lộ ra dưới tải. Pool 1 thread giúp tái hiện chắc chắn.</li>
 *   <li>Đổi sang {@code InheritableThreadLocal} và tạo thread con trong request: thread con thấy giá trị của cha lúc
 *       TẠO thread — nhưng với pool, thread được tạo một lần nên giá trị "kế thừa" bị cũ (Phần 8.4).</li>
 *   <li>Đổi executor thành {@code Executors.newVirtualThreadPerTaskExecutor()}: bản quên remove không còn rò vì mỗi task
 *       một thread mới — nhưng đừng vì thế mà bỏ finally; và hàng triệu virtual thread mỗi cái một bản ThreadLocal nặng
 *       là tốn bộ nhớ.</li>
 * </ol>
 */
public class ThreadLocalLeakDemo {

    /** Ngữ cảnh người dùng theo thread — giống SecurityContextHolder. */
    public static final class UserContext {
        private static final ThreadLocal<String> CURRENT_ACCOUNT = new ThreadLocal<>();
        public static void set(String accountId) { CURRENT_ACCOUNT.set(accountId); }
        public static String get() { return CURRENT_ACCOUNT.get(); }
        public static void clear() { CURRENT_ACCOUNT.remove(); }   // remove(), không phải set(null): xóa hẳn entry
    }

    /** Request đã đăng nhập — bản QUÊN dọn. */
    static String handleLoggedInLeaky(String accountId) {
        UserContext.set(accountId);
        return "đặt lệnh cho " + UserContext.get();
        // quên UserContext.clear()
    }

    /** Request đã đăng nhập — bản ĐÚNG. */
    static String handleLoggedInSafe(String accountId) {
        UserContext.set(accountId);
        try {
            return "đặt lệnh cho " + UserContext.get();
        } finally {
            UserContext.clear();
        }
    }

    /** Request ẩn danh: lẽ ra không có tài khoản nào. */
    static String handleAnonymous() {
        return "request ẩn danh thấy tài khoản = " + UserContext.get();
    }

    public static void main(String[] args) throws Exception {
        try (ExecutorService pool = Executors.newSingleThreadExecutor()) {   // 1 thread → request sau chắc chắn tái sử dụng thread
            System.out.println("=== Bản quên remove() ===");
            System.out.println("   req1: " + pool.submit(() -> handleLoggedInLeaky("ACC-A")).get());
            Future<String> leak = pool.submit(ThreadLocalLeakDemo::handleAnonymous);
            System.out.println("[KẾT QUẢ] req2: " + leak.get() + "  <- RÒ DỮ LIỆU của request trước!");

            pool.submit(UserContext::clear).get(); // dọn thread cho phần sau

            System.out.println("\n=== Bản try/finally remove() ===");
            System.out.println("   req1: " + pool.submit(() -> handleLoggedInSafe("ACC-A")).get());
            System.out.println("[KẾT QUẢ] req2: " + pool.submit(ThreadLocalLeakDemo::handleAnonymous).get() + "  <- sạch");
        }
    }
}
