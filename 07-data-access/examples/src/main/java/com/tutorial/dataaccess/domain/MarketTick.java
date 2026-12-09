package com.tutorial.dataaccess.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;

/**
 * Giá khớp theo thời gian thực của một mã. Dùng SEQUENCE + pooled optimizer nên batch insert được.
 * Xem 07-data-access/01-jpa-hibernate.md, Phần 9.4–9.5.
 */
@Entity
@Table(name = "market_ticks")
public class MarketTick {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "tick_seq")
    @SequenceGenerator(name = "tick_seq", sequenceName = "tick_seq", allocationSize = 50)
    private Long id;

    @Column(nullable = false, length = 10)
    private String symbol;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal price;

    protected MarketTick() {
    }

    public MarketTick(String symbol, BigDecimal price) {
        this.symbol = symbol;
        this.price = price;
    }

    public Long getId() { return id; }
    public String getSymbol() { return symbol; }
    public BigDecimal getPrice() { return price; }
}
