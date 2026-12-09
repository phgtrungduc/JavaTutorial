package com.tutorial.springcore.app.aop;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Service
public class SimplePricingEngine implements PricingEngine {
    @Timed
    @Override
    public BigDecimal fee(BigDecimal tradeValue) {
        return tradeValue.multiply(new BigDecimal("0.0015")).setScale(0, RoundingMode.HALF_UP); // phí 0.15%
    }
}
