package com.tutorial.testing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.Clock;
import java.time.ZoneId;

/**
 * Ứng dụng OMS tí hon làm "đối tượng bị test" cho module 10-testing. Bản thân code nghiệp vụ đơn giản; cái đáng xem
 * nằm ở {@code src/test/java}.
 *
 * <p>Điểm thiết kế quan trọng cho khả năng test: thời gian được lấy qua bean {@link Clock} (không gọi
 * {@code Instant.now()} trực tiếp), hệ thống rủi ro bên ngoài nằm sau interface {@code RiskClient}. Nhờ vậy test có
 * thể "đóng băng" thời gian và thay hệ thống ngoài bằng mock.
 * Xem {@code 10-testing/01-testing-junit-mockito-spring.md}, Phần 4.8 (inject Clock thay vì mock static).
 *
 * <p>Chạy thật: {@code mvn -q -f 10-testing/examples/pom.xml spring-boot:run} rồi
 * {@code curl -X POST localhost:8080/api/orders -H "Content-Type: application/json"
 * -d "{\"accountId\":\"A1\",\"symbol\":\"VNM\",\"side\":\"BUY\",\"qty\":100,\"price\":65000}"}
 * (ngoài giờ giao dịch sẽ nhận 422, đúng như thiết kế).
 */
@SpringBootApplication
public class TestingDemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(TestingDemoApplication.class, args);
    }

    @Bean
    Clock clock() {
        return Clock.system(ZoneId.of("Asia/Ho_Chi_Minh"));
    }
}
