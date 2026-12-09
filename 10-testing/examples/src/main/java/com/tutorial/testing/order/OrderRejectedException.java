package com.tutorial.testing.order;

/** Lệnh bị từ chối vì lý do nghiệp vụ (HTTP 422). */
public class OrderRejectedException extends RuntimeException {
    public OrderRejectedException(String reason) { super(reason); }
}
