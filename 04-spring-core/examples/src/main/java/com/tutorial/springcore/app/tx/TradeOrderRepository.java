package com.tutorial.springcore.app.tx;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TradeOrderRepository extends JpaRepository<TradeOrder, Long> {
    List<TradeOrder> findAllByOrderBySymbol();
}
