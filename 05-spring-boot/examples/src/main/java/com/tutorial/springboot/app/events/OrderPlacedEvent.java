package com.tutorial.springboot.app.events;

/** Event nghiệp vụ. Từ Spring 4.2 event có thể là object bất kỳ (ở đây là record), không cần kế thừa ApplicationEvent. */
public record OrderPlacedEvent(long orderId, String symbol, int qty) {
}
