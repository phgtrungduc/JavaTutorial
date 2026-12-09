package com.tutorial.springboot.app;

import com.tutorial.springboot.app.config.OmsProperties;
import com.tutorial.springboot.audit.AuditClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Profile trong test: {@code @ActiveProfiles("prod")} và {@code @SpringBootTest(properties = ...)}.
 *
 * <p>Xem {@code 05-spring-boot/01-spring-boot-auto-config.md}, Phần 5.2 (dòng #2: properties của
 * {@code @SpringBootTest} đứng gần đầu bảng ưu tiên) và Phần 6.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=ProdProfileTest}
 *
 * <p><b>Kết quả mong đợi:</b> {@code orderTimeout = 1s} và endpoint audit lấy từ {@code application-prod.yml};
 * {@code maxOrderQty = 77} vì {@code properties} của {@code @SpringBootTest} thắng cả file profile.
 *
 * <p><b>Thử chọc ngoáy:</b> bỏ {@code @ActiveProfiles}: timeout thành 3s, endpoint thành {@code http://audit.local/api}.
 * Lưu ý: mỗi tổ hợp profile/properties khác nhau là một context Spring riêng, làm chậm test suite (xem context
 * caching ở {@code 10-testing}).
 */
@SpringBootTest(properties = "oms.max-order-qty=77")
@ActiveProfiles("prod")
class ProdProfileTest {

    @Autowired OmsProperties oms;
    @Autowired AuditClient auditClient;

    @Test
    void profileProd_vaPropertiesCuaTest() {
        System.out.println("[KẾT QUẢ] prod: " + oms + ", audit endpoint = " + auditClient.endpoint());
        assertThat(oms.orderTimeout()).isEqualTo(Duration.ofSeconds(1));
        assertThat(oms.maxOrderQty()).isEqualTo(77);
        assertThat(auditClient.endpoint()).isEqualTo("https://audit.prod.internal/api");
    }
}
