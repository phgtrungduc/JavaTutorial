package com.tutorial.springboot.audit;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/**
 * Auto-configuration tự viết, theo đúng các bước trong {@code 05-spring-boot/01-spring-boot-auto-config.md},
 * Phần 3 (3.3 nguyên tắc "lùi lại", 3.4 các condition) và Phần 4 (4.3 viết starter).
 *
 * <p>Được đăng ký trong file
 * {@code src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}.
 * Class này nằm ở package {@code com.tutorial.springboot.audit}, NGOÀI package mà ứng dụng
 * ({@code com.tutorial.springboot.app}) component-scan: auto-config chỉ nên được nạp qua file {@code .imports},
 * nếu bị quét như {@code @Configuration} thường thì nó bị xử lý quá sớm và {@code @ConditionalOnMissingBean} cho
 * kết quả sai.
 *
 * <p>Ba điều kiện:
 * <ul>
 *   <li>{@code @ConditionalOnClass(AuditClient.class)}: chỉ chạy khi thư viện có trên classpath.</li>
 *   <li>{@code @ConditionalOnProperty(... matchIfMissing = true)}: mặc định bật, đặt
 *       {@code tutorial.audit.enabled=false} để tắt.</li>
 *   <li>{@code @ConditionalOnMissingBean} trên {@code @Bean}: service tự định nghĩa {@code AuditClient} thì
 *       auto-config lùi lại.</li>
 * </ul>
 * Test: {@code AuditAutoConfigurationTest} (dùng {@code ApplicationContextRunner}).
 */
@AutoConfiguration   // đã bao gồm @Configuration(proxyBeanMethods = false)
@ConditionalOnClass(AuditClient.class)
@ConditionalOnProperty(prefix = "tutorial.audit", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(AuditProperties.class)
public class AuditAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public AuditClient auditClient(AuditProperties props) {
        return new AuditClient(props.endpoint(), props.timeout());
    }
}
