package com.tutorial.web;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * App Spring MVC nhỏ: API đặt lệnh chứng khoán (Order Management System thu nhỏ).
 *
 * <p>Minh họa các phần của {@code 06-spring-web/01-spring-mvc-rest-api.md}:
 * <ul>
 *   <li>Phần 1.5 content negotiation, Phần 2 Filter vs Interceptor ({@code pipeline/}),</li>
 *   <li>Phần 3-4 controller + ResponseEntity ({@code order/OrderController}),</li>
 *   <li>Phần 5 Bean Validation + custom constraint ({@code validation/LotSize}),</li>
 *   <li>Phần 6 ProblemDetail ({@code error/GlobalExceptionHandler}),</li>
 *   <li>Phần 7.3 Idempotency-Key, 7.5 pagination ({@code order/OrderService}).</li>
 * </ul>
 * Phần Reactor/WebClient (file {@code 02-webflux-reactive.md}) nằm trong {@code src/test/java/.../reactor}.
 *
 * <p><b>Cách chạy</b>: {@code mvn -f 06-spring-web/examples/pom.xml spring-boot:run}, rồi dùng các lệnh curl
 * trong README.md. Log console sẽ in thứ tự [FILTER] -> [INTERCEPTOR] -> [CONTROLLER] cho mỗi request.
 */
@SpringBootApplication
public class WebExamplesApplication {
    public static void main(String[] args) {
        SpringApplication.run(WebExamplesApplication.class, args);
    }
}
