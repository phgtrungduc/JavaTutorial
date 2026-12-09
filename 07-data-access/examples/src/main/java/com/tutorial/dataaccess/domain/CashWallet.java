package com.tutorial.dataaccess.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;

/**
 * "Ví tiền" giống {@link Account} nhưng CỐ Ý KHÔNG có {@code @Version}, để tái hiện lost update.
 * Xem 07-data-access/01-jpa-hibernate.md, Phần 10.1.
 */
@Entity
@Table(name = "cash_wallets")
public class CashWallet {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "wallet_seq")
    @SequenceGenerator(name = "wallet_seq", sequenceName = "wallet_seq", allocationSize = 50)
    private Long id;

    @Column(nullable = false, length = 50)
    private String owner;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    protected CashWallet() {
    }

    public CashWallet(String owner, BigDecimal balance) {
        this.owner = owner;
        this.balance = balance;
    }

    public void deposit(BigDecimal amount) { balance = balance.add(amount); }
    public void withdraw(BigDecimal amount) { balance = balance.subtract(amount); }

    public Long getId() { return id; }
    public String getOwner() { return owner; }
    public BigDecimal getBalance() { return balance; }
}
