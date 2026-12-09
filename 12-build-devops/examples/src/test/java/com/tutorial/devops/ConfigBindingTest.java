package com.tutorial.devops;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Relaxed binding: biến môi trường kiểu {@code APP_EXCHANGE_BASE_URL} được hiểu là property {@code app.exchange.base-url}.
 * Đây là cơ chế để ConfigMap/Secret (envFrom, secretKeyRef) và {@code environment:} của docker-compose cấu hình app
 * mà không phải sửa image. Xem 12-build-devops/01-...md, Phần 5.3 và Phần 7 (12-Factor: config trong environment).
 *
 * <p>Test thay nguồn "systemEnvironment" của một Environment bằng một Map giả (không cần đặt biến môi trường thật của máy),
 * rồi dùng {@link Binder} – chính công cụ Spring Boot dùng để bind {@code @ConfigurationProperties}. Tên nguồn phải đúng là
 * "systemEnvironment" thì Boot mới áp quy tắc ánh xạ dành riêng cho biến môi trường.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 12-build-devops/examples/pom.xml test -Dtest=ConfigBindingTest}
 *
 * <p><b>Kết quả mong đợi:</b> {@code ExchangeProperties[baseUrl=http://exchange-gw:9090, timeout=PT3S]}.
 *
 * <p><b>Thử chọc ngoáy</b> (đã chạy thử với Boot 3.5):
 * <ol>
 *   <li>Đổi key thành {@code APP_EXCHANGE_BASEURL}: vẫn bind được – đây là dạng tài liệu Boot khuyến nghị
 *       (dấu chấm → "_", bỏ dấu "-", viết hoa). Đổi thành {@code APP_EXCHANGEBASE_URL} hoặc {@code APP_EXCHANGE__BASE_URL}:
 *       baseUrl = null, vì ranh giới giữa các phần của tên property bị sai.</li>
 *   <li>Đổi timeout thành {@code 3000} (không đơn vị): Duration mặc định hiểu là mili giây → PT3S, test vẫn xanh.
 *       Đổi thành {@code 3m} → PT3M, test đỏ.</li>
 *   <li>Chạy app thật với biến môi trường: (PowerShell) {@code $env:APP_EXCHANGE_BASE_URL="http://x:1"; mvn -f 12-build-devops/examples/pom.xml spring-boot:run}
 *       rồi mở http://localhost:8080/api/config.</li>
 * </ol>
 */
class ConfigBindingTest {

    @Test
    void bienMoiTruong_bindVaoConfigurationProperties() {
        StandardEnvironment env = new StandardEnvironment();
        String name = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME; // "systemEnvironment"
        env.getPropertySources().replace(name, new SystemEnvironmentPropertySource(name, Map.of(
                "APP_EXCHANGE_BASE_URL", "http://exchange-gw:9090",   // như một key trong ConfigMap
                "APP_EXCHANGE_TIMEOUT", "3s")));

        ExchangeProperties props = Binder.get(env).bind("app.exchange", ExchangeProperties.class).get();
        System.out.println("[KẾT QUẢ] " + props);

        assertThat(props.baseUrl()).isEqualTo("http://exchange-gw:9090");
        assertThat(props.timeout()).isEqualTo(Duration.ofSeconds(3));
    }
}
