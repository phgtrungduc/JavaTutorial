package com.tutorial.microservices.saga;

import jakarta.persistence.*;

import java.math.BigDecimal;

/**
 * Một lần giữ tiền cho một lệnh. Khoá chính = orderId, nên giữ tiền hai lần cho cùng lệnh là không thể,
 * và hoàn tiền dựa vào status để idempotent (02-messaging..., Phần 8.4: compensation phải idempotent).
 */
@Entity
@Table(name = "cash_holds")
public class CashHold {

    public enum Status { HELD, RELEASED }

    @Id
    @Column(length = 40)
    private String orderId;

    @Column(nullable = false, length = 20)
    private String accountNo;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.HELD;

    protected CashHold() {
    }

    CashHold(String orderId, String accountNo, BigDecimal amount) {
        this.orderId = orderId;
        this.accountNo = accountNo;
        this.amount = amount;
    }

    public String getOrderId() { return orderId; }
    public String getAccountNo() { return accountNo; }
    public BigDecimal getAmount() { return amount; }
    public Status getStatus() { return status; }
    void markReleased() { this.status = Status.RELEASED; }
}
