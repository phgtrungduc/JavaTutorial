package com.tutorial.dataaccess.domain;

import jakarta.persistence.*;

/**
 * Nhật ký sự kiện, CỐ Ý dùng {@code GenerationType.IDENTITY} (cột tự tăng của DB) để thấy
 * batch insert bị vô hiệu. Xem 07-data-access/01-jpa-hibernate.md, Phần 9.3.
 * So sánh với {@link MarketTick} dùng SEQUENCE trong BatchInsertTest.
 */
@Entity
@Table(name = "audit_events")
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String message;

    protected AuditEvent() {
    }

    public AuditEvent(String message) {
        this.message = message;
    }

    public Long getId() { return id; }
    public String getMessage() { return message; }
}
