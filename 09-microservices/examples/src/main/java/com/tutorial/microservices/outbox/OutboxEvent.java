package com.tutorial.microservices.outbox;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * Một dòng trong bảng outbox. Xem 09-microservices/02-messaging-distributed-transaction.md, Phần 9.2.
 *
 * <p>{@code id} (UUID do PRODUCER sinh) chính là eventId mà consumer dùng để chống trùng – không dùng offset
 * của broker, vì cùng một event có thể bị relay gửi lại và nằm ở hai offset khác nhau (Phần 6.3).
 * {@code aggregateId} dùng làm key của message để giữ thứ tự theo từng lệnh/tài khoản.
 */
@Entity
@Table(name = "outbox")
public class OutboxEvent {

    @Id
    private UUID id;

    @Column(nullable = false, length = 50)
    private String aggregateType;

    @Column(nullable = false, length = 50)
    private String aggregateId;

    @Column(nullable = false, length = 50)
    private String eventType;

    @Column(nullable = false, length = 2000)
    private String payload;

    @Column(nullable = false)
    private Instant createdAt;

    /** null = chưa gửi. Relay đánh dấu sau khi broker xác nhận đã nhận. */
    private Instant publishedAt;

    protected OutboxEvent() {
    }

    public OutboxEvent(String aggregateType, String aggregateId, String eventType, String payload) {
        this.id = UUID.randomUUID();
        this.aggregateType = aggregateType;
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.payload = payload;
        this.createdAt = Instant.now();
    }

    public void markPublished() { this.publishedAt = Instant.now(); }

    public UUID getId() { return id; }
    public String getAggregateType() { return aggregateType; }
    public String getAggregateId() { return aggregateId; }
    public String getEventType() { return eventType; }
    public String getPayload() { return payload; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getPublishedAt() { return publishedAt; }
}
