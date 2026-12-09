package com.tutorial.testing.order;

public class OrderNotFoundException extends RuntimeException {
    public OrderNotFoundException(long id) { super("Không tìm thấy lệnh " + id); }
}
