package com.tutorial.microservices;

import com.tutorial.microservices.outbox.OrderService;
import com.tutorial.microservices.outbox.OrderStatsConsumer;
import com.tutorial.microservices.outbox.OutboxRepository;
import com.tutorial.microservices.outbox.SymbolStatsRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Outbox relay chạy TỰ ĐỘNG bằng {@code @Scheduled(fixedDelay = 200 ms)} – giống production.
 * Xem 09-microservices/02-messaging-distributed-transaction.md, Phần 9.3.
 *
 * <p>Test chỉ đặt lệnh rồi chờ (bằng Awaitility, không sleep cứng) cho tới khi relay tự đẩy hết outbox.
 * Consumer vẫn được gọi bằng tay vì ở đây nó không phải bean có @Scheduled.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 09-microservices/examples/pom.xml test -Dtest=OutboxSchedulerTest}
 *
 * <p><b>Kết quả mong đợi:</b> trong vòng vài trăm mili giây, outbox không còn dòng chưa gửi; consumer áp dụng 3 event.
 * Độ trễ này chính là nhược điểm của polling publisher so với CDC/Debezium.
 *
 * <p><b>Thử chọc ngoáy:</b> đặt {@code outbox.relay.fixed-delay-ms=3000} trong {@code @SpringBootTest(properties=...)}:
 * test vẫn xanh nhưng chậm hơn hẳn (Awaitility chờ tối đa 5 giây); tăng lên 6000 thì test đỏ vì quá thời gian chờ.
 */
@SpringBootTest(properties = "outbox.relay.enabled=true")
class OutboxSchedulerTest {

    @Autowired OrderService orderService;
    @Autowired OutboxRepository outbox;
    @Autowired OrderStatsConsumer consumer;
    @Autowired SymbolStatsRepository stats;

    @Test
    void schedulerTuDayOutbox() {
        long start = System.currentTimeMillis();
        for (int i = 0; i < 3; i++) {
            orderService.placeOrder("ACC-002", "VCB", 100, new BigDecimal("90.00"));
        }
        await().atMost(Duration.ofSeconds(5)).until(() -> outbox.countByPublishedAtIsNull() == 0);
        System.out.printf("[KẾT QUẢ] relay tự gửi hết outbox sau ~%d ms%n", System.currentTimeMillis() - start);

        int applied = consumer.pollOnce();
        assertThat(applied).isEqualTo(3);
        assertThat(stats.findById("VCB").orElseThrow().getOrderCount()).isEqualTo(3);
    }
}
