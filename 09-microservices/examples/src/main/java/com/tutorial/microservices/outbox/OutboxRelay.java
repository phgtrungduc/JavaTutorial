package com.tutorial.microservices.outbox;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Message relay kiểu polling publisher. Xem 09-microservices/02-messaging-distributed-transaction.md, Phần 9.3.
 *
 * <p>Mỗi chu kỳ: đọc các dòng outbox chưa gửi → gửi lên broker → đánh dấu publishedAt → commit.
 * Nếu chết sau khi gửi nhưng trước khi commit, dòng outbox vẫn "chưa gửi" và chu kỳ sau gửi LẠI → at-least-once.
 * Vì vậy consumer phải idempotent ({@link OrderStatsConsumer}).
 *
 * <p>Chú ý kỹ thuật: {@code publishPending()} dùng {@link TransactionTemplate} thay vì {@code @Transactional}.
 * Lý do: {@code scheduledPublish()} gọi {@code publishPending()} trong CÙNG class – self-invocation không đi qua proxy,
 * nên {@code @Transactional} trên publishPending sẽ bị bỏ qua lặng lẽ (04-spring-core, Phần self-invocation).
 */
@Component
public class OutboxRelay {

    public static final String TOPIC = "oms.order-events";

    private final OutboxRepository outbox;
    private final InMemoryBroker broker;
    private final TransactionTemplate tx;
    private volatile boolean crashAfterSendOnce = false;

    public OutboxRelay(OutboxRepository outbox, InMemoryBroker broker, PlatformTransactionManager txManager) {
        this.outbox = outbox;
        this.broker = broker;
        this.tx = new TransactionTemplate(txManager);
    }

    @Scheduled(fixedDelayString = "${outbox.relay.fixed-delay-ms:200}")
    public void scheduledPublish() {
        try {
            publishPending();
        } catch (RuntimeException e) {
            System.out.println("[RELAY] chu kỳ này lỗi, sẽ thử lại ở chu kỳ sau: " + e.getMessage());
        }
    }

    /** @return số event đã gửi thành công trong chu kỳ này. */
    public int publishPending() {
        Integer sent = tx.execute(status -> {
            List<OutboxEvent> batch = outbox.findTop100ByPublishedAtIsNullOrderByCreatedAtAsc();
            for (OutboxEvent e : batch) {
                broker.send(TOPIC, e.getAggregateId(), e.getId().toString(), e.getEventType(), e.getPayload());
                System.out.println("[RELAY] đã gửi event " + e.getId() + " (" + e.getEventType() + ")");
                if (crashAfterSendOnce) {
                    crashAfterSendOnce = false;
                    // Broker ĐÃ nhận message, nhưng transaction sắp rollback → publishedAt không được ghi.
                    throw new IllegalStateException("relay chết sau khi gửi, trước khi đánh dấu publishedAt");
                }
                e.markPublished(); // dirty checking → UPDATE outbox lúc commit
            }
            return batch.size();
        });
        return sent == null ? 0 : sent;
    }

    /** Dùng trong test: lần gửi kế tiếp sẽ "chết" ngay sau khi broker nhận message. */
    public void simulateCrashAfterSendOnce() {
        this.crashAfterSendOnce = true;
    }
}
