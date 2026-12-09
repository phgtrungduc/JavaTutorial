package com.tutorial.testing.web;

import com.tutorial.testing.order.PlaceOrderCommand;
import com.tutorial.testing.order.Side;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record PlaceOrderRequest(
        @NotBlank String accountId,
        @NotBlank @Size(max = 10) String symbol,
        @NotNull Side side,
        @Positive int qty,
        @NotNull @Positive BigDecimal price) {

    public PlaceOrderCommand toCommand() {
        return new PlaceOrderCommand(accountId, symbol, side, qty, price);
    }
}
