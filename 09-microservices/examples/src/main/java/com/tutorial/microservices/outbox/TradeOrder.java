package com.tutorial.microservices.outbox;

import jakarta.persistence.*;

import java.math.BigDecimal;

/** Lệnh đặt của Order Service – dữ liệu nghiệp vụ được ghi CÙNG transaction với dòng outbox. */
@Entity
@Table(name = "trade_orders")
public class TradeOrder {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 20)
    private String accountNo;

    @Column(nullable = false, length = 10)
    private String symbol;

    @Column(nullable = false)
    private int quantity;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal price;

    protected TradeOrder() {
    }

    public TradeOrder(String accountNo, String symbol, int quantity, BigDecimal price) {
        this.accountNo = accountNo;
        this.symbol = symbol;
        this.quantity = quantity;
        this.price = price;
    }

    public Long getId() { return id; }
    public String getAccountNo() { return accountNo; }
    public String getSymbol() { return symbol; }
    public int getQuantity() { return quantity; }
    public BigDecimal getPrice() { return price; }
}
