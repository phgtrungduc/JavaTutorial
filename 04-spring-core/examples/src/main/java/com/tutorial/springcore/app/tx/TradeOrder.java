package com.tutorial.springcore.app.tx;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/** Lệnh giao dịch tối giản dùng chung cho các demo transaction. */
@Entity
public class TradeOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String symbol;
    private int qty;

    protected TradeOrder() { }  // JPA cần constructor rỗng

    public TradeOrder(String symbol, int qty) {
        this.symbol = symbol;
        this.qty = qty;
    }

    public Long getId() { return id; }
    public String getSymbol() { return symbol; }
    public int getQty() { return qty; }

    @Override
    public String toString() { return symbol + " x" + qty; }
}
