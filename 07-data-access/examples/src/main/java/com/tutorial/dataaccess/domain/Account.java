package com.tutorial.dataaccess.domain;

import jakarta.persistence.*;

import java.math.BigDecimal;

/**
 * Tài khoản tiền của nhà đầu tư, CÓ {@code @Version} để bật optimistic locking.
 * Xem 07-data-access/01-jpa-hibernate.md, Phần 10.2.
 *
 * <p>Id dùng SEQUENCE + pooled optimizer ({@code allocationSize = 50}, Phần 9.4): Hibernate gọi
 * {@code next value for account_seq} một lần là "giữ chỗ" được 50 id, và INSERT được để dành tới lúc flush.
 */
@Entity
@Table(name = "accounts")
public class Account {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "account_seq")
    @SequenceGenerator(name = "account_seq", sequenceName = "account_seq", allocationSize = 50)
    private Long id;

    @Column(name = "account_no", nullable = false, unique = true, length = 20)
    private String accountNo;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    /**
     * Hibernate tự tăng cột này mỗi lần UPDATE và thêm "where version = ?" vào câu UPDATE.
     * Dùng wrapper Long (null = entity mới) để Spring Data phân biệt persist/merge (Phần 4.3).
     * Thử chọc ngoáy: comment annotation này rồi chạy OptimisticLockingTest -> lost update xuất hiện.
     */
    @Version
    private Long version;

    protected Account() {
        // JPA bắt buộc có constructor không tham số (Hibernate dùng reflection để tạo object khi load)
    }

    public Account(String accountNo, BigDecimal balance) {
        this.accountNo = accountNo;
        this.balance = balance;
    }

    public void deposit(BigDecimal amount) {
        balance = balance.add(amount);
    }

    public void withdraw(BigDecimal amount) {
        if (balance.compareTo(amount) < 0) {
            throw new IllegalStateException("Số dư không đủ: " + balance + " < " + amount);
        }
        balance = balance.subtract(amount);
    }

    public Long getId() { return id; }
    public String getAccountNo() { return accountNo; }
    public BigDecimal getBalance() { return balance; }
    public Long getVersion() { return version; }

    @Override
    public String toString() {
        return "Account{id=" + id + ", no=" + accountNo + ", balance=" + balance + ", version=" + version + "}";
    }
}
