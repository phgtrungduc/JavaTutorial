package com.tutorial.dataaccess.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;

/**
 * Một lần khớp lệnh (fill) của {@link TradeOrder}. Một lệnh 1.000 cổ có thể khớp làm nhiều lần.
 * Đây là owning side của quan hệ: bảng {@code executions} giữ cột khoá ngoại {@code order_id}.
 */
@Entity
@Table(name = "executions")
public class Execution {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "execution_seq")
    @SequenceGenerator(name = "execution_seq", sequenceName = "execution_seq", allocationSize = 50)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private TradeOrder order;

    @Column(nullable = false)
    private int quantity;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal price;

    protected Execution() {
    }

    Execution(TradeOrder order, int quantity, BigDecimal price) {
        this.order = order;
        this.quantity = quantity;
        this.price = price;
    }

    public Long getId() { return id; }
    public TradeOrder getOrder() { return order; }
    public int getQuantity() { return quantity; }
    public BigDecimal getPrice() { return price; }
}
