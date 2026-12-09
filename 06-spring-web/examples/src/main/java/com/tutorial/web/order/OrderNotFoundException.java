package com.tutorial.web.order;

/** Không tìm thấy lệnh -> GlobalExceptionHandler map thành 404 + ProblemDetail. */
public class OrderNotFoundException extends RuntimeException {
    private final long orderId;

    public OrderNotFoundException(long orderId) {
        super("Order " + orderId + " does not exist");
        this.orderId = orderId;
    }

    public long getOrderId() {
        return orderId;
    }
}
