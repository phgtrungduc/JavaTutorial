package com.tutorial.springcore.app.aop;

import java.math.BigDecimal;

/** Interface để quan sát: Spring Boot VẪN dùng CGLIB dù bean có interface (spring.aop.proxy-target-class=true). */
public interface PricingEngine {
    BigDecimal fee(BigDecimal tradeValue);
}
