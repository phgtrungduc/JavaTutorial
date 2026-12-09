package com.tutorial.web.order;

/**
 * Cùng {@code Idempotency-Key} nhưng body khác lần đầu: client dùng sai key -> 422
 * (01-spring-mvc-rest-api.md, Phần 7.3).
 */
public class IdempotencyKeyReusedException extends RuntimeException {
    public IdempotencyKeyReusedException(String key) {
        super("Idempotency-Key '" + key + "' was already used with a different request body");
    }
}
