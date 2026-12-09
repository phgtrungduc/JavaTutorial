package com.tutorial.springboot.app;

import com.tutorial.springboot.app.events.OrderEventListeners;
import com.tutorial.springboot.app.events.OrderService;
import com.tutorial.springboot.audit.AuditClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@code @EventListener} vs {@code @TransactionalEventListener}: listener nào chạy khi transaction commit/rollback?
 *
 * <p>Xem {@code 04-spring-core/01-ioc-di-bean.md}, Phần 11 (11.2 publish/listen, 11.3 chỉ chạy sau commit).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=ApplicationEventTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <pre>
 * commit   : [sync#1, afterCommit#1]       (sync chạy ngay lúc publish, afterCommit chạy sau commit)
 * rollback : [sync#2, afterRollback#2]     (sync ĐÃ chạy dù lệnh bị rollback → đó là lý do không gửi email ở đây)
 * </pre>
 * Console cho thấy thứ tự: {@code [LISTENER] @EventListener} → {@code [SERVICE] đã publish ... CHƯA commit} →
 * {@code [LISTENER] AFTER_COMMIT}. Tức là {@code @EventListener} chạy đồng bộ ngay trong {@code publishEvent}.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Bỏ {@code @Transactional} trên {@code OrderService.placeOrder}: listener AFTER_COMMIT KHÔNG BAO GIỜ chạy
 *       (không có transaction thì event bị bỏ qua), trừ khi đặt {@code fallbackExecution = true}.</li>
 *   <li>Thêm {@code @Async} (và {@code @EnableAsync}) vào listener AFTER_COMMIT: nó chạy trên thread khác, test cần
 *       Awaitility để chờ (xem {@code 10-testing}).</li>
 *   <li>Ném exception trong {@code onPlacedSync}: exception lan về {@code placeOrder} và làm rollback cả lệnh, vì
 *       listener đồng bộ chạy chung transaction.</li>
 * </ol>
 */
@SpringBootTest
class ApplicationEventTest {

    @Autowired OrderService orderService;
    @Autowired OrderEventListeners listeners;
    @Autowired AuditClient auditClient;

    @BeforeEach
    void reset() {
        listeners.received().clear();
        auditClient.sent().clear();
    }

    @Test
    void commit_thiAfterCommitChay() {
        long id = orderService.placeOrder("VNM", 100, false);

        System.out.println("[KẾT QUẢ] commit: " + listeners.received());
        assertThat(listeners.received()).containsExactly("sync#" + id, "afterCommit#" + id);
        assertThat(auditClient.sent()).containsExactly("ORDER_PLACED VNM x100");   // bean từ auto-config tự viết
    }

    @Test
    void rollback_thiAfterCommitKhongChay_nhungSyncListenerDaChayRoi() {
        assertThatThrownBy(() -> orderService.placeOrder("FPT", 50, true)).isInstanceOf(IllegalStateException.class);

        System.out.println("[KẾT QUẢ] rollback: " + listeners.received());
        assertThat(listeners.received()).hasSize(2)
                .first().asString().startsWith("sync#");
        assertThat(listeners.received().get(1)).startsWith("afterRollback#");
        assertThat(auditClient.sent()).isEmpty();
    }
}
