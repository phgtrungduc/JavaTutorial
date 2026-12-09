package com.tutorial.dataaccess.repository;

import com.tutorial.dataaccess.domain.AuditEvent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuditEventRepository extends JpaRepository<AuditEvent, Long> {
}
