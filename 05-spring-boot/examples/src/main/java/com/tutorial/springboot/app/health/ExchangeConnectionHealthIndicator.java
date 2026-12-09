package com.tutorial.springboot.app.health;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Health indicator tùy biến. Tên hiển thị trong {@code /actuator/health} lấy từ tên bean bỏ hậu tố
 * {@code HealthIndicator}: {@code exchangeConnection}. Nếu nó DOWN thì trạng thái tổng hợp cũng DOWN và HTTP trả 503.
 * Xem {@code 05-spring-boot/01-spring-boot-auto-config.md}, Phần 8 (8.3, 8.4).
 *
 * <p>Cân nhắc (mục 8.4): KHÔNG nên đưa indicator phụ thuộc hệ thống ngoài vào liveness probe của Kubernetes, nếu
 * không sàn mất kết nối là K8s restart cả loạt pod, chẳng giải quyết được gì.
 * Test: {@code ActuatorHealthTest}.
 */
@Component
public class ExchangeConnectionHealthIndicator implements HealthIndicator {

    private final ExchangeGateway gateway;

    public ExchangeConnectionHealthIndicator(ExchangeGateway gateway) {
        this.gateway = gateway;
    }

    @Override
    public Health health() {
        if (gateway.isConnected()) {
            return Health.up().withDetail("exchange", gateway.exchange()).build();
        }
        return Health.down().withDetail("exchange", gateway.exchange()).withDetail("reason", "FIX session lost").build();
    }
}
