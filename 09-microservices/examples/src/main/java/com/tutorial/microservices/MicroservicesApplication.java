package com.tutorial.microservices;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Ứng dụng Spring Boot nhỏ chứa ba nhóm ví dụ "chạy trong Spring" của module 09:
 * Resilience4j bằng annotation (package {@code resilience}), Transactional Outbox + idempotent consumer
 * (package {@code outbox}) và Saga orchestration (package {@code saga}). Các ví dụ được chạy qua test JUnit.
 *
 * <p>Chạy: {@code mvn -q -f 09-microservices/examples/pom.xml test}.
 */
@SpringBootApplication
public class MicroservicesApplication {

    public static void main(String[] args) {
        SpringApplication.run(MicroservicesApplication.class, args);
    }

    /** Chỉ bật scheduler khi outbox.relay.enabled=true, để test có thể tự gọi relay một cách xác định. */
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(name = "outbox.relay.enabled", havingValue = "true")
    static class SchedulingConfig {
    }
}
