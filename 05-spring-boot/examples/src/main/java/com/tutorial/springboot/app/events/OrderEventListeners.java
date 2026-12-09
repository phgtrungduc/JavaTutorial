package com.tutorial.springboot.app.events;

import com.tutorial.springboot.audit.AuditClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Ba loại listener cho cùng một event, để so sánh:
 * <ul>
 *   <li>{@code @EventListener}: chạy NGAY khi publish, ĐỒNG BỘ, cùng thread, BÊN TRONG transaction của publisher.
 *       Nếu sau đó transaction rollback, listener đã chạy rồi (email đã gửi cho một lệnh không tồn tại!).</li>
 *   <li>{@code @TransactionalEventListener(AFTER_COMMIT)} (mặc định): chỉ chạy nếu transaction COMMIT thành công.
 *       Đây là chỗ đúng để gửi thông báo, đẩy message ra ngoài.</li>
 *   <li>{@code @TransactionalEventListener(AFTER_ROLLBACK)}: chỉ chạy khi rollback.</li>
 * </ul>
 * Xem {@code 04-spring-core/01-ioc-di-bean.md}, Phần 11 (11.2, 11.3).
 *
 * <p>Lưu ý: ở pha AFTER_COMMIT transaction đã commit; muốn GHI DB trong listener phải dùng
 * {@code @Transactional(propagation = REQUIRES_NEW)}, nếu không thay đổi sẽ không được commit.
 *
 * <p>Listener ghi vào {@link #received()} để test assert được. Test: {@code ApplicationEventTest}.
 */
@Component
public class OrderEventListeners {

    private final List<String> received = new CopyOnWriteArrayList<>();
    private final ObjectProvider<AuditClient> audit;   // audit có thể bị tắt bằng property → dùng ObjectProvider

    public OrderEventListeners(ObjectProvider<AuditClient> audit) {
        this.audit = audit;
    }

    @EventListener
    public void onPlacedSync(OrderPlacedEvent e) {
        boolean inTx = TransactionSynchronizationManager.isActualTransactionActive();
        received.add("sync#" + e.orderId());
        System.out.println("[LISTENER] @EventListener #" + e.orderId() + " (trong transaction = " + inTx + ")");
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCommitted(OrderPlacedEvent e) {
        received.add("afterCommit#" + e.orderId());
        System.out.println("[LISTENER] AFTER_COMMIT #" + e.orderId() + " -> gửi thông báo khớp lệnh an toàn");
        audit.ifAvailable(client -> client.send("ORDER_PLACED " + e.symbol() + " x" + e.qty()));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_ROLLBACK)
    public void onRolledBack(OrderPlacedEvent e) {
        received.add("afterRollback#" + e.orderId());
        System.out.println("[LISTENER] AFTER_ROLLBACK #" + e.orderId());
    }

    public List<String> received() { return received; }
}
