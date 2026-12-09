package com.tutorial.testing.order;

import java.math.BigDecimal;

public record PlaceOrderCommand(String accountId, String symbol, Side side, int qty, BigDecimal price) {
}
