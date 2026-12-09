package com.tutorial.microservices.outbox;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SymbolStatsRepository extends JpaRepository<SymbolStats, String> {
}
