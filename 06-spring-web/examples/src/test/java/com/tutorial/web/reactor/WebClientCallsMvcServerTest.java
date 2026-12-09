package com.tutorial.web.reactor;

import com.tutorial.web.order.Order;
import com.tutorial.web.order.PlaceOrderRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * WebClient (client reactive, non-blocking) gọi chính server MVC đang chạy trên Tomcat ở cổng ngẫu nhiên.
 * Xem 06-spring-web/02-webflux-reactive.md, Phần 10.3 (WebClient) và 01-spring-mvc-rest-api.md, Phần 11
 * (chọn HTTP client).
 *
 * <p>Điểm cần thấy: WebClient dùng được trong app MVC (chỉ cần spring-webflux trên classpath); server vẫn là
 * Tomcat + DispatcherServlet. WebClient trả {@code Mono}, chưa gọi HTTP cho tới khi subscribe.
 * Trong test thì block()/StepVerifier được; trong code server reactive thì KHÔNG block.
 *
 * <p>Cách chạy: {@code mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=WebClientCallsMvcServerTest}
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Trong {@link #zip_goiSongSong}, thêm {@code Thread.sleep(500)} vào OrderController#place rồi so thời gian
 *       {@code Mono.zip(a, b)} (~0.5s, song song) với {@code a.flatMap(x -> b)} (~1s, tuần tự).</li>
 *   <li>Xóa {@code .timeout(...)}: trong production, thiếu timeout là nguyên nhân số 1 làm cạn tài nguyên khi
 *       service phía sau treo (01-spring-mvc-rest-api.md, Phần 11.4).</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WebClientCallsMvcServerTest {

    @LocalServerPort
    int port;

    @Autowired
    WebClient.Builder builder; // Boot cấu hình sẵn codec Jackson, nên dùng builder thay vì WebClient.create()

    WebClient client;

    @BeforeEach
    void setUp() {
        client = builder.baseUrl("http://localhost:" + port).build();
    }

    Mono<ResponseEntity<Order>> placeOrder(String symbol) {
        return client.post().uri("/api/v1/orders")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .bodyValue(new PlaceOrderRequest(symbol, Order.Side.BUY, 100, new BigDecimal("15000")))
                .retrieve()
                .toEntity(Order.class)
                .timeout(Duration.ofSeconds(5));
    }

    @Test
    void post_roiGetTheoLocation() {
        Mono<Order> flow = placeOrder("SHB")
                .doOnNext(resp -> assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.CREATED))
                .map(resp -> resp.getHeaders().getLocation())
                // flatMap vì bước sau lại là một lời gọi HTTP bất đồng bộ (trả Mono)
                .flatMap(location -> client.get().uri(location).accept(MediaType.APPLICATION_JSON)
                        .retrieve().bodyToMono(Order.class));

        StepVerifier.create(flow)
                .assertNext(o -> {
                    System.out.println("[KẾT QUẢ] WebClient đọc lại lệnh vừa tạo: " + o);
                    assertThat(o.symbol()).isEqualTo("SHB");
                    assertThat(o.status()).isEqualTo(Order.Status.NEW);
                })
                .verifyComplete();
    }

    @Test
    void get404_retrieveBienThanhException() {
        Mono<Order> missing = client.get().uri("/api/v1/orders/{id}", 987654)
                .retrieve().bodyToMono(Order.class);

        StepVerifier.create(missing)
                .expectErrorSatisfies(e -> {
                    assertThat(e).isInstanceOf(WebClientResponseException.NotFound.class);
                    // Body là ProblemDetail do GlobalExceptionHandler của server trả về
                    assertThat(((WebClientResponseException) e).getResponseBodyAsString()).contains("Order not found");
                })
                .verify();
    }

    @Test
    void zip_goiSongSong() {
        // Hai lời gọi độc lập chạy đồng thời, zip đợi cả hai xong rồi gộp kết quả
        Mono<String> both = Mono.zip(placeOrder("STB"), placeOrder("EIB"))
                .map(t -> t.getT1().getBody().symbol() + "+" + t.getT2().getBody().symbol());

        StepVerifier.create(both).expectNext("STB+EIB").verifyComplete();
    }
}
