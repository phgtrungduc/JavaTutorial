package com.tutorial.testing.order;

/** Đẩy sự kiện ra ngoài (thực tế là Kafka). Tương tác với nó chính là hành vi cần verify trong test. */
public interface OrderEventPublisher {
    void orderPlaced(TradeOrder order);
}
