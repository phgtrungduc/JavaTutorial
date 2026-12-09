package com.tutorial.springboot.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Ứng dụng demo cho {@code 05-spring-boot/01-spring-boot-auto-config.md}.
 *
 * <p>{@code @SpringBootApplication} = {@code @SpringBootConfiguration} + {@code @EnableAutoConfiguration} +
 * {@code @ComponentScan} (Phần 2). Component scan bắt đầu từ package {@code com.tutorial.springboot.app}, nên KHÔNG
 * quét tới {@code com.tutorial.springboot.audit}: auto-config audit chỉ vào được nhờ file {@code .imports}.
 *
 * <p><b>Cách chạy</b> (web server cổng 8080, dừng bằng Ctrl+C):
 * <pre>
 * mvn -q -f 05-spring-boot/examples/pom.xml spring-boot:run
 * mvn -q -f 05-spring-boot/examples/pom.xml spring-boot:run -Dspring-boot.run.arguments="--spring.profiles.active=prod --oms.exchange=HNX"
 * mvn -q -f 05-spring-boot/examples/pom.xml spring-boot:run -Dspring-boot.run.arguments=--debug
 * </pre>
 * Sau khi chạy, mở {@code http://localhost:8080/actuator/health}, {@code /actuator/conditions},
 * {@code /actuator/configprops}, {@code /actuator/env/oms.max-order-qty} (xem nguồn nào thắng).
 *
 * <p><b>Kết quả mong đợi:</b> console in các dòng {@code [RUNNER]} của {@code StartupRunners} (thứ tự theo
 * {@code @Order}) và {@code [CONFIG]} in cấu hình {@code oms.*} đã bind. Với {@code --debug}, Boot in
 * "CONDITIONS EVALUATION REPORT": tìm {@code AuditAutoConfiguration} trong mục "Positive matches", và thử đặt
 * {@code --tutorial.audit.enabled=false} để thấy nó chuyển sang "Negative matches" kèm lý do.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đặt biến môi trường {@code OMS_MAX_ORDER_QTY=42} rồi chạy: giá trị in ra là 42 (env thắng file yml). Thêm
 *       {@code --oms.max-order-qty=7}: ra 7 (tham số dòng lệnh thắng env).</li>
 *   <li>Chạy với {@code --oms.max-order-qty=0}: ứng dụng không khởi động, báo lỗi validation
 *       ({@code must be greater than or equal to 1}) ngay lúc start.</li>
 *   <li>Gắn {@code @SpringBootApplication(exclude = DataSourceAutoConfiguration.class)}: không còn DataSource, và
 *       {@code OrderService} không khởi động được vì thiếu {@code JdbcTemplate} (Phần 2.2).</li>
 * </ol>
 */
@SpringBootApplication
@ConfigurationPropertiesScan   // tìm các @ConfigurationProperties trong package app (OmsProperties)
public class BootDemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(BootDemoApplication.class, args);
    }
}
