package com.tutorial.testing.web;

import com.tutorial.testing.order.TradeOrder;

import java.math.BigDecimal;
import java.time.Instant;

public record OrderResponse(Long id, String accountId, String symbol, String side, int qty, BigDecimal price,
                            String status, Instant createdAt) {

    public static OrderResponse from(TradeOrder o) {
        return new OrderResponse(o.getId(), o.getAccountId(), o.getSymbol(), o.getSide().name(), o.getQty(),
                o.getPrice(), o.getStatus().name(), o.getCreatedAt());
    }
}
