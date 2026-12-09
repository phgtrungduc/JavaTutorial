package com.tutorial.dataaccess.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Lệnh đặt mua/bán chứng khoán. Bảng tên {@code trade_orders} vì ORDER là từ khoá SQL.
 *
 * <p>Hai quan hệ dùng cho các demo fetch (07-data-access/01-jpa-hibernate.md, Phần 5, 6, 7):
 * <ul>
 *   <li>{@code account}: {@code @ManyToOne} – mặc định của JPA là EAGER, ở đây chủ động đổi sang LAZY
 *       (thói quen tốt nên có, Phần 6.2).</li>
 *   <li>{@code executions}: {@code @OneToMany} – mặc định LAZY. Đây là "con" gây ra N+1.</li>
 * </ul>
 */
@Entity
@Table(name = "trade_orders")
public class TradeOrder {

    public enum Side { BUY, SELL }

    public enum Status { NEW, PARTIALLY_FILLED, FILLED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "order_seq")
    @SequenceGenerator(name = "order_seq", sequenceName = "order_seq", allocationSize = 50)
    private Long id;

    @Column(nullable = false, length = 10)
    private String symbol;

    @Enumerated(EnumType.STRING) // luôn dùng STRING: ORDINAL sẽ hỏng dữ liệu khi ai đó chèn thêm giá trị enum
    @Column(nullable = false, length = 4)
    private Side side;

    @Column(nullable = false)
    private int quantity;

    @Column(precision = 19, scale = 2)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Status status = Status.NEW;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "account_id")
    private Account account;

    /** mappedBy: phía Execution.order mới là owning side giữ cột khoá ngoại order_id (Phần 5.2). */
    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Execution> executions = new ArrayList<>();

    protected TradeOrder() {
    }

    public TradeOrder(String symbol, Side side, int quantity, BigDecimal price) {
        this.symbol = symbol;
        this.side = side;
        this.quantity = quantity;
        this.price = price;
    }

    /** Helper giữ đồng bộ HAI phía của quan hệ hai chiều (Phần 5.2). */
    public Execution addExecution(int qty, BigDecimal px) {
        Execution e = new Execution(this, qty, px);
        executions.add(e);
        return e;
    }

    public Long getId() { return id; }
    public String getSymbol() { return symbol; }
    public Side getSide() { return side; }
    public int getQuantity() { return quantity; }
    public BigDecimal getPrice() { return price; }
    public Status getStatus() { return status; }
    public Account getAccount() { return account; }
    public List<Execution> getExecutions() { return executions; }

    public void setPrice(BigDecimal price) { this.price = price; }
    public void setStatus(Status status) { this.status = status; }
    public void setAccount(Account account) { this.account = account; }
}
