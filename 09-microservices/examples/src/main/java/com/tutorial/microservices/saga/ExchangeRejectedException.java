package com.tutorial.microservices.saga;

public class ExchangeRejectedException extends RuntimeException {
    public ExchangeRejectedException(String message) { super(message); }
}
