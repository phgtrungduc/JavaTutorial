package com.tutorial.testing.order;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

import java.math.BigDecimal;
import java.time.Instant;

/** Lệnh giao dịch. Entity JPA viết tay (không Lombok). */
@Entity
public class TradeOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String accountId;
    private String symbol;
    @Enumerated(EnumType.STRING)
    private Side side;
    private int qty;
    private BigDecimal price;
    @Enumerated(EnumType.STRING)
    private OrderStatus status;
    private Instant createdAt;

    protected TradeOrder() { }

    public TradeOrder(String accountId, String symbol, Side side, int qty, BigDecimal price, Instant createdAt) {
        this.accountId = accountId;
        this.symbol = symbol;
        this.side = side;
        this.qty = qty;
        this.price = price;
        this.status = OrderStatus.NEW;
        this.createdAt = createdAt;
    }

    public BigDecimal value() { return price.multiply(BigDecimal.valueOf(qty)); }

    public void cancel() { this.status = OrderStatus.CANCELLED; }

    public Long getId() { return id; }
    public String getAccountId() { return accountId; }
    public String getSymbol() { return symbol; }
    public Side getSide() { return side; }
    public int getQty() { return qty; }
    public BigDecimal getPrice() { return price; }
    public OrderStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }

    @Override
    public String toString() {
        return "TradeOrder[id=" + id + ", " + side + " " + symbol + " " + qty + "@" + price + ", " + status + "]";
    }
}
