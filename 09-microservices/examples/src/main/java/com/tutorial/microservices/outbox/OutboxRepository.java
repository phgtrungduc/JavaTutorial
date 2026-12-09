package com.tutorial.microservices.outbox;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {

    /**
     * Lấy lô event chưa gửi, cũ nhất trước. Trên PostgreSQL thật, khi chạy nhiều instance relay, câu này nên là
     * "... order by created_at limit 100 for update skip locked" (hoặc dùng ShedLock để chỉ một instance chạy).
     */
    List<OutboxEvent> findTop100ByPublishedAtIsNullOrderByCreatedAtAsc();

    long countByPublishedAtIsNull();
}
