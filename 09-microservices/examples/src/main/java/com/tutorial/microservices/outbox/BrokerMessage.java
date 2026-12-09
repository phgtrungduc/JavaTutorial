package com.tutorial.microservices.outbox;

/** Một message trong broker giả lập. {@code offset} là vị trí trong "log" của topic, giống Kafka. */
public record BrokerMessage(String topic, String key, String eventId, String eventType, String payload, int offset) {
}
