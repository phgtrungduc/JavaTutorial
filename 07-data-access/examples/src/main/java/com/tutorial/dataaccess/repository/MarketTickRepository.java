package com.tutorial.dataaccess.repository;

import com.tutorial.dataaccess.domain.MarketTick;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MarketTickRepository extends JpaRepository<MarketTick, Long> {
}
