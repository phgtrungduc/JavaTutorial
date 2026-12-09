package com.tutorial.springcore.app;

import com.tutorial.springcore.app.async.NotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code @Async} self-invocation: gọi nội bộ thì method chạy ĐỒNG BỘ trên thread của caller.
 *
 * <p>Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 4 (cuối 4.2: mọi annotation chạy bằng proxy đều
 * bị) và Phần 10.2 (transaction không đi theo sang thread khác).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=AsyncSelfInvocationTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <pre>
 * gọi qua proxy   : caller = main, method chạy trên = task-1   (bất đồng bộ thật)
 * gọi nội bộ      : caller = main, method chạy trên = main     (@Async bị bỏ qua)
 * </pre>
 * (Tên thread caller có thể khác "main" tùy cách IDE/Surefire chạy test, nhưng hai giá trị ở dòng 2 luôn trùng nhau.)
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Bỏ {@code @EnableAsync} trên {@code SpringCoreDemoApplication}: cả hai trường hợp đều chạy trên thread caller.</li>
 *   <li>Đặt {@code spring.task.execution.thread-name-prefix=notify-} trong application.properties: tên thread đổi
 *       thành {@code notify-1}.</li>
 *   <li>Gắn thêm {@code @Transactional} lên {@code sendOrderFilled} và in {@code TxProbe.describe()} bên trong: có
 *       transaction, nhưng là transaction MỚI trên thread {@code task-N}, độc lập với caller (mục 10.2 ý 4).</li>
 * </ol>
 */
@SpringBootTest
class AsyncSelfInvocationTest {

    @Autowired NotificationService notificationService;

    @Test
    void goiQuaProxy_chaySangThreadKhac() throws Exception {
        String caller = Thread.currentThread().getName();
        String worker = notificationService.sendOrderFilled("ORD-1").get();
        System.out.println("[KẾT QUẢ] qua proxy: caller = " + caller + ", method chạy trên = " + worker);
        assertThat(worker).isNotEqualTo(caller).startsWith("task-");
    }

    @Test
    void selfInvocation_chayDongBoTrenThreadCaller() throws Exception {
        String caller = Thread.currentThread().getName();
        String worker = notificationService.sendBatch("ORD-2").get();
        System.out.println("[KẾT QUẢ] gọi nội bộ: caller = " + caller + ", method chạy trên = " + worker);
        assertThat(worker).isEqualTo(caller);
    }
}
