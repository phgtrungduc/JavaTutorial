package com.tutorial.microservices.outbox;

import java.math.BigDecimal;

/** Payload của event "OrderPlaced", được serialize thành JSON và ghi vào cột outbox.payload. */
public record OrderPlacedEvent(Long orderId, String accountNo, String symbol, int quantity, BigDecimal price) {
}
