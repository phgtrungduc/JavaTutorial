package com.tutorial.devops;

import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Graceful shutdown: tắt app trong lúc có request đang chạy, request vẫn hoàn tất. Xem 12-build-devops/01-...md, Phần 5.5.
 *
 * <p>{@code ctx.close()} ở đây đóng vai SIGTERM mà Kubernetes gửi (sau preStop) khi xoá pod lúc rolling update.
 * Với {@code server.shutdown=graceful}, Tomcat ngừng nhận request mới nhưng chờ request đang xử lý xong
 * (tối đa {@code spring.lifecycle.timeout-per-shutdown-phase}) rồi mới dừng hẳn.
 *
 * <p>Test tự khởi động app bằng {@link SpringApplicationBuilder} (thay vì {@code @SpringBootTest}) để được quyền tắt nó.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 12-build-devops/examples/pom.xml test -Dtest=GracefulShutdownTest}
 *
 * <p><b>Kết quả mong đợi:</b> request 1,5 giây bắt đầu trước khi tắt vẫn trả 200; {@code close()} mất khoảng 1–1,6 giây
 * (chờ request đó). Log có "Commencing graceful shutdown. Waiting for active requests to complete" và
 * "Graceful shutdown complete". Thời gian có thể lệch chút ít mỗi lần chạy.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi {@code --server.shutdown=graceful} thành {@code immediate}: {@code close()} trả về gần như ngay lập tức và request
 *       đang chạy bị cắt (client nhận lỗi kết nối) – test fail. Đây là lỗi 502 mà người dùng thấy mỗi lần deploy.</li>
 *   <li>Đổi {@code timeout-per-shutdown-phase} thành {@code 500ms}: Spring hết kiên nhẫn trước khi request xong, log
 *       "Graceful shutdown aborted with one or more requests still active", request bị cắt.</li>
 * </ol>
 */
class GracefulShutdownTest {

    @Test
    void tatAppKhiCoRequestDangChay_requestVanHoanTat() throws Exception {
        ConfigurableApplicationContext ctx = new SpringApplicationBuilder(OrderServiceApplication.class).run(
                "--server.port=0",
                "--server.shutdown=graceful",
                "--spring.lifecycle.timeout-per-shutdown-phase=10s");
        int port = ctx.getEnvironment().getRequiredProperty("local.server.port", Integer.class);

        HttpClient client = HttpClient.newHttpClient();
        CompletableFuture<HttpResponse<String>> inFlight = client.sendAsync(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/orders/slow?ms=1500")).build(),
                HttpResponse.BodyHandlers.ofString());
        Thread.sleep(300); // đảm bảo request đã vào tới controller

        long start = System.nanoTime();
        System.out.println("[INFO] gửi tín hiệu tắt (giống SIGTERM) trong lúc request đang chạy...");
        ctx.close();
        long closeMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        HttpResponse<String> response = inFlight.get(5, TimeUnit.SECONDS);
        System.out.printf("[KẾT QUẢ] close() mất %d ms; request đang chạy nhận HTTP %d %s%n",
                closeMs, response.statusCode(), response.body());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(closeMs).isGreaterThanOrEqualTo(800); // đã thực sự chờ request
    }
}
