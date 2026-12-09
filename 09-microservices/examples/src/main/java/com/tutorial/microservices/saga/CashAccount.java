package com.tutorial.microservices.saga;

import jakarta.persistence.*;

import java.math.BigDecimal;

/** Tài khoản tiền ở Cash Service: available = tiền dùng được, held = tiền đang bị giữ cho lệnh chờ khớp. */
@Entity
@Table(name = "cash_accounts")
public class CashAccount {

    @Id
    @Column(length = 20)
    private String accountNo;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal available;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal held = BigDecimal.ZERO;

    @Version
    private Long version;

    protected CashAccount() {
    }

    public CashAccount(String accountNo, BigDecimal available) {
        this.accountNo = accountNo;
        this.available = available;
    }

    void hold(BigDecimal amount) {
        if (available.compareTo(amount) < 0) {
            throw new InsufficientFundsException(accountNo + ": cần " + amount + ", chỉ có " + available);
        }
        available = available.subtract(amount);
        held = held.add(amount);
    }

    void release(BigDecimal amount) {
        held = held.subtract(amount);
        available = available.add(amount);
    }

    public String getAccountNo() { return accountNo; }
    public BigDecimal getAvailable() { return available; }
    public BigDecimal getHeld() { return held; }
}
