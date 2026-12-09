package com.tutorial.testing.testcontainers;

import com.tutorial.testing.order.Side;
import com.tutorial.testing.order.TradeOrder;
import com.tutorial.testing.order.TradeOrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * (TÙY CHỌN) Cùng repository nhưng chạy trên PostgreSQL THẬT trong Docker, nhờ Testcontainers + {@code @ServiceConnection}.
 *
 * <p>Xem {@code 10-testing/01-testing-junit-mockito-spring.md}, Phần 8 (8.1 bài toán, 8.3 {@code @ServiceConnection}).
 *
 * <p><b>Tự SKIP khi không có Docker</b> nhờ {@code @Testcontainers(disabledWithoutDocker = true)}: {@code mvn test} vẫn
 * xanh trên máy không cài/không bật Docker, báo cáo ghi "Skipped: 1".
 *
 * <p><b>Cách chạy:</b> bật Docker Desktop, rồi
 * {@code mvn -q -f 10-testing/examples/pom.xml test -Dtest=TradeOrderRepositoryPostgresTest}. Lần đầu sẽ kéo image
 * {@code postgres:16-alpine} (vài chục MB).
 *
 * <p><b>Kết quả mong đợi:</b> console in {@code PostgreSQL 16.x ...}, và query tự viết {@code pendingBuyValue} cho kết quả
 * đúng trên Postgres. Đây là điều H2 không đảm bảo được: H2 "giả làm" nhiều DB nhưng khác ở kiểu dữ liệu, hàm, khóa.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Bỏ {@code @AutoConfigureTestDatabase(replace = NONE)}: Boot vẫn dùng container vì có {@code @ServiceConnection}
 *       (từ Boot 3.4 slice không thay DataSource do service connection cung cấp). Trên bản Boot cũ hơn thì bị thay
 *       bằng H2 và test "pass nhầm", nên vẫn nên ghi rõ.</li>
 *   <li>Đổi image thành {@code postgres:17-alpine} để thử trước bản DB mới trước khi nâng cấp production.</li>
 *   <li>Bỏ {@code properties = "...ddl-auto=create"} trên {@code @DataJpaTest} rồi chạy lại: test vẫn pass nhưng JVM
 *       treo thêm khoảng 30 giây lúc tắt (surefire báo "kill self fork JVM"). Lấy thread dump bằng
 *       {@code jcmd <pid> Thread.print} sẽ thấy {@code SpringApplicationShutdownHook} đang chờ trong
 *       {@code HikariPool.getConnection}.</li>
 * </ol>
 */
// ddl-auto=create thay vì create-drop (giá trị trong application.properties): container bị dừng TRƯỚC khi Spring đóng
// context, nên lúc tắt Hibernate cố kết nối để DROP schema và Hikari phải chờ hết 30 giây connection-timeout.
// Container bị xóa luôn sau test nên không cần drop.
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
class TradeOrderRepositoryPostgresTest {

    @Container
    @ServiceConnection   // Boot tự tạo JdbcConnectionDetails từ container, không cần spring.datasource.*
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired TradeOrderRepository repository;
    @Autowired JdbcTemplate jdbc;

    @Test
    void chayTrenPostgresThat() {
        String version = jdbc.queryForObject("select version()", String.class);
        System.out.println("[KẾT QUẢ] DB thật: " + version);
        assertThat(version).startsWith("PostgreSQL 16");

        Instant t = Instant.parse("2025-03-03T03:00:00Z");
        repository.save(new TradeOrder("A1", "VNM", Side.BUY, 100, new BigDecimal("65000"), t));
        repository.save(new TradeOrder("A1", "FPT", Side.BUY, 200, new BigDecimal("50000"), t));

        assertThat(repository.pendingBuyValue("A1")).isEqualByComparingTo("16500000");
    }
}
