package com.tutorial.testing.order;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class LoggingOrderEventPublisher implements OrderEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(LoggingOrderEventPublisher.class);

    @Override
    public void orderPlaced(TradeOrder order) {
        log.info("Publish OrderPlaced {}", order);
    }
}
