package com.tutorial.devops;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Cấu hình kết nối cổng sàn, bind từ prefix {@code app.exchange}. Record + constructor binding: bất biến, không setter.
 *
 * <p>Relaxed binding (Phần 5.3): cùng một property có thể đến từ
 * {@code app.exchange.base-url} (application.yml), {@code --app.exchange.base-url=...} (tham số dòng lệnh) hoặc
 * biến môi trường {@code APP_EXCHANGE_BASE_URL} (ConfigMap của K8s, environment của docker-compose).
 * Xem {@code ConfigBindingTest}.
 */
@ConfigurationProperties(prefix = "app.exchange")
public record ExchangeProperties(String baseUrl, Duration timeout) {
}
