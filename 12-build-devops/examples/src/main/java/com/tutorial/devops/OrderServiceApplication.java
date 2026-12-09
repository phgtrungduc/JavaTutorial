package com.tutorial.devops;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * "order-service" tối giản để thực hành build & vận hành. Xem 12-build-devops/01-maven-gradle-docker-k8s-cicd.md.
 *
 * <p><b>Chạy local:</b> {@code mvn -q -f 12-build-devops/examples/pom.xml spring-boot:run}, rồi mở
 * <ul>
 *   <li>http://localhost:8080/actuator/health/liveness và /actuator/health/readiness (Phần 5.4)</li>
 *   <li>http://localhost:8080/actuator/info – version và thời điểm build (goal build-info trong pom)</li>
 *   <li>http://localhost:8080/api/orders/slow?ms=10000 rồi Ctrl+C ở cửa sổ chạy app: log "Commencing graceful shutdown",
 *       request vẫn trả kết quả trước khi app tắt (Phần 5.5). Lưu ý trên Windows, Ctrl+C qua Maven có thể không chuyển
 *       đúng tín hiệu; chạy jar trực tiếp ({@code java -jar target/order-service.jar}) cho kết quả rõ hơn.</li>
 * </ul>
 *
 * <p><b>Đóng gói:</b> {@code mvn -q -f 12-build-devops/examples/pom.xml package} → {@code target/order-service.jar}
 * (fat jar có layers.idx). Docker, docker-compose, Kubernetes, CI: xem README.md.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class OrderServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderServiceApplication.class, args);
    }
}
