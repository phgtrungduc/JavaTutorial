package com.tutorial.microservices.saga;

import jakarta.persistence.*;

import java.math.BigDecimal;

/**
 * Trạng thái của một saga đặt lệnh, LƯU TRONG DB: orchestrator chết giữa chừng thì khởi động lại vẫn biết
 * saga đang ở bước nào để chạy tiếp hoặc chạy bù. Xem 02-messaging..., Phần 8.3 và 8.6.
 */
@Entity
@Table(name = "order_sagas")
public class OrderSaga {

    public enum State { STARTED, CASH_HELD, SUBMITTED, COMPENSATING, CANCELLED, REJECTED }

    @Id
    @Column(length = 40)
    private String orderId;

    @Column(nullable = false, length = 20)
    private String accountNo;

    @Column(nullable = false, length = 10)
    private String symbol;

    private int quantity;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal price;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private State state = State.STARTED;

    @Column(length = 200)
    private String reason;

    @Column(length = 20)
    private String exchangeOrderId;

    /** Optimistic lock: hai reply xử lý đồng thời không thể cùng ghi đè trạng thái saga. */
    @Version
    private Long version;

    protected OrderSaga() {
    }

    public OrderSaga(String orderId, String accountNo, String symbol, int quantity, BigDecimal price) {
        this.orderId = orderId;
        this.accountNo = accountNo;
        this.symbol = symbol;
        this.quantity = quantity;
        this.price = price;
    }

    public BigDecimal amount() { return price.multiply(BigDecimal.valueOf(quantity)); }

    void moveTo(State next, String reason) {
        System.out.printf("   [SAGA %s] %s -> %s%s%n", orderId, state, next, reason == null ? "" : " (" + reason + ")");
        this.state = next;
        if (reason != null) this.reason = reason;
    }

    void setExchangeOrderId(String id) { this.exchangeOrderId = id; }

    public String getOrderId() { return orderId; }
    public String getAccountNo() { return accountNo; }
    public String getSymbol() { return symbol; }
    public int getQuantity() { return quantity; }
    public State getState() { return state; }
    public String getReason() { return reason; }
    public String getExchangeOrderId() { return exchangeOrderId; }
}
