package com.tutorial.devops;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Actuator liveness/readiness – thứ mà livenessProbe/readinessProbe của Kubernetes gọi vào.
 * Xem 12-build-devops/01-maven-gradle-docker-k8s-cicd.md, Phần 5.4 (và k8s/deployment.yaml trong module này).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 12-build-devops/examples/pom.xml test -Dtest=ProbesTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>{@code /actuator/health/liveness}: 200 UP, chỉ có thành phần {@code livenessState} – không có {@code db}.</li>
 *   <li>{@code /actuator/health/readiness}: 200 UP, có {@code readinessState} và {@code db}.</li>
 *   <li>Sau khi app tự báo REFUSING_TRAFFIC: readiness 503 OUT_OF_SERVICE (K8s gỡ pod khỏi Service),
 *       liveness vẫn 200 (K8s KHÔNG restart). Đúng sự khác biệt "gỡ traffic" vs "restart" hay bị hỏi.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong application.yml, thêm {@code db} vào {@code group.liveness.include}: test đầu fail vì liveness giờ có db.
 *       Hình dung DB chập chờn 30 giây → liveness của mọi pod cùng fail → K8s restart cả cụm cùng lúc.</li>
 *   <li>Đặt {@code management.endpoint.health.probes.add-additional-paths=true}: có thêm {@code /livez} và {@code /readyz}
 *       trên port chính – hữu ích khi tách port management mà probe vẫn muốn đi qua port app.</li>
 *   <li>Đặt {@code management.server.port=8081}: actuator chuyển sang port riêng; nhớ sửa port của probe trong deployment.yaml.</li>
 * </ol>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ProbesTest {

    @Autowired TestRestTemplate http;

    @AfterEach
    void backToReady() {
        http.postForEntity("/ops/readiness/accept", null, String.class);
    }

    @Test
    void liveness_khongPhuThuocDb_readiness_coDb() {
        ResponseEntity<String> liveness = http.getForEntity("/actuator/health/liveness", String.class);
        ResponseEntity<String> readiness = http.getForEntity("/actuator/health/readiness", String.class);
        System.out.println("[KẾT QUẢ] liveness  " + liveness.getStatusCode() + " " + liveness.getBody());
        System.out.println("[KẾT QUẢ] readiness " + readiness.getStatusCode() + " " + readiness.getBody());

        assertThat(liveness.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(liveness.getBody()).contains("livenessState").doesNotContain("\"db\"");
        assertThat(readiness.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(readiness.getBody()).contains("readinessState", "\"db\"");
    }

    @Test
    void appTuBaoRefusingTraffic_readiness503_livenessVan200() {
        http.postForEntity("/ops/readiness/refuse", null, String.class);

        ResponseEntity<String> readiness = http.getForEntity("/actuator/health/readiness", String.class);
        ResponseEntity<String> liveness = http.getForEntity("/actuator/health/liveness", String.class);
        System.out.println("[KẾT QUẢ] sau REFUSING_TRAFFIC: readiness " + readiness.getStatusCode() + " " + readiness.getBody());
        System.out.println("[KẾT QUẢ] sau REFUSING_TRAFFIC: liveness  " + liveness.getStatusCode());

        assertThat(readiness.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(readiness.getBody()).contains("OUT_OF_SERVICE");
        assertThat(liveness.getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}
