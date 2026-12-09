package com.tutorial.springboot.audit;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Cấu hình của starter audit, prefix {@code tutorial.audit}. Record + constructor binding: bất biến, an toàn kiểu.
 * Xem {@code 05-spring-boot/01-spring-boot-auto-config.md}, Phần 4 (mục 4.3, Bước 1) và Phần 7.
 *
 * <p>{@code @NotBlank endpoint}: thiếu endpoint thì ứng dụng FAIL NGAY LÚC KHỞI ĐỘNG (fail fast) thay vì lỗi lúc
 * gửi audit đầu tiên trên production. {@code timeout} nhận chuỗi kiểu {@code "500ms"}, {@code "5s"}.
 */
@ConfigurationProperties(prefix = "tutorial.audit")
@Validated
public record AuditProperties(
        @NotBlank String endpoint,
        @DefaultValue("5s") Duration timeout,
        @DefaultValue("true") boolean enabled) {
}
