package com.tutorial.springboot.app.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.List;

/**
 * Cấu hình nghiệp vụ OMS, prefix {@code oms}. So với rải {@code @Value("${oms.max-order-qty}")} khắp nơi:
 * gom một chỗ, an toàn kiểu ({@code Duration}, {@code List}), có validation lúc khởi động, IDE gợi ý được.
 * Xem {@code 05-spring-boot/01-spring-boot-auto-config.md}, Phần 7 (@Value vs @ConfigurationProperties).
 *
 * <p>Tests: {@code OmsPropertiesTest}, {@code PropertyPrecedenceTest}.
 */
@ConfigurationProperties(prefix = "oms")
@Validated
public record OmsProperties(
        @NotBlank String exchange,
        @Min(1) @Max(1_000_000) int maxOrderQty,
        Duration orderTimeout,
        @NotEmpty List<String> symbols) {
}
