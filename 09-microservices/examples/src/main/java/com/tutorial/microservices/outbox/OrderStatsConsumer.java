package com.tutorial.microservices.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Consumer idempotent (bảng processed_message). Xem 09-microservices/02-messaging-distributed-transaction.md, Phần 6.
 *
 * <p>Với mỗi message: trong MỘT transaction DB, kiểm tra eventId đã xử lý chưa → nếu chưa thì ghi processed_message
 * và cập nhật nghiệp vụ. Sau khi commit DB mới commit offset với broker. Thứ tự này cho at-least-once:
 * chết giữa hai bước thì message được giao lại, và nhờ processed_message nên lần giao lại bị bỏ qua.
 *
 * <p>Vì sao kiểm tra {@code existsById} trước thay vì insert rồi bắt {@code DataIntegrityViolationException}?
 * Sau một exception, session Hibernate không dùng tiếp được, và PostgreSQL đánh dấu cả transaction là aborted (cảnh báo
 * ⚠️ trong Phần 6.2). Khoá chính của processed_message vẫn là lưới an toàn khi hai consumer cùng xử lý một lúc.
 * Trên PostgreSQL có thể dùng {@code INSERT ... ON CONFLICT DO NOTHING} và xem số dòng bị ảnh hưởng.
 */
@Component
public class OrderStatsConsumer {

    public static final String GROUP = "analytics-service";

    private final InMemoryBroker broker;
    private final ProcessedMessageRepository processed;
    private final SymbolStatsRepository stats;
    private final ObjectMapper mapper;
    private final TransactionTemplate tx;

    private volatile boolean idempotent = true;
    private volatile boolean crashBeforeOffsetCommitOnce = false;

    public OrderStatsConsumer(InMemoryBroker broker, ProcessedMessageRepository processed, SymbolStatsRepository stats,
                              ObjectMapper mapper, PlatformTransactionManager txManager) {
        this.broker = broker;
        this.processed = processed;
        this.stats = stats;
        this.mapper = mapper;
        this.tx = new TransactionTemplate(txManager);
    }

    /** Một vòng poll giống @KafkaListener: lấy lô message từ committed offset, xử lý từng cái, commit offset. */
    public int pollOnce() {
        List<BrokerMessage> records = broker.poll(GROUP, OutboxRelay.TOPIC, 50);
        int applied = 0;
        for (BrokerMessage m : records) {
            Boolean didApply = tx.execute(status -> handle(m));
            if (Boolean.TRUE.equals(didApply)) applied++;
            if (crashBeforeOffsetCommitOnce) {
                crashBeforeOffsetCommitOnce = false;
                // DB đã commit, nhưng offset chưa commit → lần poll sau broker giao lại message này
                throw new IllegalStateException("consumer chết trước khi commit offset " + m.offset());
            }
            broker.commit(GROUP, m);
        }
        return applied;
    }

    /** @return true nếu message được áp dụng vào nghiệp vụ, false nếu bị bỏ qua vì trùng. */
    private boolean handle(BrokerMessage m) {
        String key = ProcessedMessage.key(GROUP, m.eventId());
        if (idempotent && processed.existsById(key)) {
            System.out.println("[CONSUMER] offset " + m.offset() + ": event " + m.eventId() + " đã xử lý rồi -> BỎ QUA");
            return false;
        }
        OrderPlacedEvent event = parse(m.payload());
        SymbolStats s = stats.findById(event.symbol()).orElseGet(() -> stats.save(new SymbolStats(event.symbol())));
        s.add(event.quantity());
        if (idempotent) processed.save(new ProcessedMessage(GROUP, m.eventId())); // cùng transaction với nghiệp vụ
        System.out.println("[CONSUMER] offset " + m.offset() + ": áp dụng event " + m.eventId() + " -> " + event.symbol()
                + " orderCount=" + s.getOrderCount());
        return true;
    }

    private OrderPlacedEvent parse(String json) {
        try {
            return mapper.readValue(json, OrderPlacedEvent.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Dùng trong test để thấy hậu quả khi consumer KHÔNG idempotent. */
    public void setIdempotent(boolean idempotent) { this.idempotent = idempotent; }

    public void simulateCrashBeforeOffsetCommitOnce() { this.crashBeforeOffsetCommitOnce = true; }
}
