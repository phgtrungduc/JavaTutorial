package com.tutorial.springcore.app.tx.rollback;

/** CHECKED exception (kế thừa Exception, không phải RuntimeException): compiler bắt khai báo {@code throws}. */
public class InsufficientBalanceException extends Exception {
    public InsufficientBalanceException(String message) { super(message); }
}
