package com.tutorial.microservices.outbox;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * Bảng processed_message (dạng đơn giản của Inbox pattern). Xem 02-messaging..., Phần 6.2–6.3.
 *
 * <p>Khoá chính là cặp (consumer_group, message_id): mỗi consumer group tự chống trùng cho riêng mình.
 * Để code ngắn, ví dụ gộp hai cột thành một khoá chuỗi {@code "group|messageId"}; bảng thật nên dùng
 * PRIMARY KEY (consumer_group, message_id). Bảng này phải được dọn định kỳ (TTL).
 */
@Entity
@Table(name = "processed_message")
public class ProcessedMessage {

    @Id
    @Column(length = 120)
    private String id;

    @Column(nullable = false)
    private Instant processedAt;

    protected ProcessedMessage() {
    }

    public ProcessedMessage(String consumerGroup, String messageId) {
        this.id = key(consumerGroup, messageId);
        this.processedAt = Instant.now();
    }

    public static String key(String consumerGroup, String messageId) {
        return consumerGroup + "|" + messageId;
    }

    public String getId() { return id; }
}
