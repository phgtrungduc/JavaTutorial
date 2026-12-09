package com.tutorial.microservices;

import com.tutorial.microservices.outbox.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Transactional Outbox + polling relay + consumer idempotent: at-least-once và cách chống trùng.
 * Xem 09-microservices/02-messaging-distributed-transaction.md, Phần 3 (delivery semantics), Phần 6 (idempotent consumer),
 * Phần 9 (outbox). Code: package {@code outbox}.
 *
 * <p>Scheduler bị tắt ({@code outbox.relay.enabled=false}); test tự gọi {@code relay.publishPending()} và
 * {@code consumer.pollOnce()} để từng bước diễn ra đúng thứ tự mong muốn. {@link OutboxSchedulerTest} cho thấy bản chạy tự động.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 09-microservices/examples/pom.xml test -Dtest=OutboxPatternTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ol>
 *   <li>Đặt lệnh: 1 dòng trade_orders + 1 dòng outbox. Lỗi sau khi ghi → cả hai rollback, không có "event ma".</li>
 *   <li>Relay gửi event lên broker, đánh dấu publishedAt; consumer áp dụng đúng 1 lần.</li>
 *   <li>Relay chết sau khi gửi, trước khi đánh dấu → chu kỳ sau gửi lại: broker có 2 bản CÙNG eventId (offset 0 và 1).
 *       Consumer áp dụng bản đầu, bỏ qua bản sau → orderCount = 1.</li>
 *   <li>Cùng tình huống nhưng consumer KHÔNG idempotent → orderCount = 2 (đếm sai).</li>
 *   <li>Consumer chết sau khi commit DB nhưng trước khi commit offset → broker giao lại → bị processed_message chặn.</li>
 * </ol>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code OrderService.placeOrder}, bỏ {@code @Transactional}: test rollback fail – lệnh đã lưu nhưng outbox
 *       cũng đã lưu riêng lẻ (mỗi save một transaction), lỗi sau đó không kéo chúng lại được.</li>
 *   <li>Trong {@code OrderStatsConsumer.pollOnce}, chuyển {@code broker.commit(GROUP, m)} lên đầu vòng lặp và đặt khối
 *       {@code if (crashBeforeOffsetCommitOnce)} ngay sau nó (tức commit offset trước, chết trước khi kịp xử lý): test cuối
 *       cho thấy VNM orderCount = 0 – message bị MẤT thay vì trùng. Đó là at-most-once (Phần 3.2).</li>
 *   <li>Trong {@code OutboxRelay}, đổi {@code e.getId().toString()} (eventId) thành {@code UUID.randomUUID().toString()}:
 *       mỗi lần gửi lại là một id mới, consumer không nhận ra trùng – lý do eventId phải do producer sinh và cố định.</li>
 * </ol>
 */
@SpringBootTest(properties = "outbox.relay.enabled=false")
class OutboxPatternTest {

    @Autowired OrderService orderService;
    @Autowired OutboxRelay relay;
    @Autowired OrderStatsConsumer consumer;
    @Autowired InMemoryBroker broker;
    @Autowired TradeOrderRepository orders;
    @Autowired OutboxRepository outbox;
    @Autowired ProcessedMessageRepository processed;
    @Autowired SymbolStatsRepository stats;

    @AfterEach
    void cleanUp() {
        consumer.setIdempotent(true);
        broker.clear();
        processed.deleteAll();
        stats.deleteAll();
        outbox.deleteAll();
        orders.deleteAll();
    }

    private long orderCountOf(String symbol) {
        return stats.findById(symbol).map(SymbolStats::getOrderCount).orElse(0L);
    }

    @Test
    void datLenh_ghiOrderVaOutboxNguyenTu_loiThiCaHaiRollback() {
        orderService.placeOrder("ACC-001", "VNM", 100, new BigDecimal("70.00"));
        System.out.printf("[KẾT QUẢ] sau lệnh hợp lệ: trade_orders=%d, outbox chưa gửi=%d%n", orders.count(), outbox.countByPublishedAtIsNull());
        assertThat(orders.count()).isEqualTo(1);
        assertThat(outbox.countByPublishedAtIsNull()).isEqualTo(1);

        assertThatThrownBy(() -> orderService.placeOrder("ACC-001", "VCB", 20_000_000, new BigDecimal("90.00")))
                .isInstanceOf(IllegalArgumentException.class);
        System.out.printf("[KẾT QUẢ] sau lệnh vượt hạn mức (lỗi): trade_orders=%d, outbox=%d -> không có event ma%n",
                orders.count(), outbox.count());
        assertThat(orders.count()).isEqualTo(1);
        assertThat(outbox.count()).isEqualTo(1);
    }

    @Test
    void relayGuiEvent_consumerApDungMotLan() {
        orderService.placeOrder("ACC-001", "FPT", 200, new BigDecimal("120.00"));

        int sent = relay.publishPending();
        int applied = consumer.pollOnce();
        System.out.printf("[KẾT QUẢ] relay gửi %d, consumer áp dụng %d, outbox chưa gửi còn %d, FPT orderCount=%d%n",
                sent, applied, outbox.countByPublishedAtIsNull(), orderCountOf("FPT"));

        assertThat(sent).isEqualTo(1);
        assertThat(outbox.countByPublishedAtIsNull()).isZero();
        assertThat(relay.publishPending()).as("chu kỳ sau không gửi lại event đã đánh dấu").isZero();
        assertThat(orderCountOf("FPT")).isEqualTo(1);
    }

    @Test
    void relayChetSauKhiGui_guiLaiLanSau_consumerChongTrung() {
        orderService.placeOrder("ACC-001", "HPG", 1000, new BigDecimal("27.50"));

        relay.simulateCrashAfterSendOnce();
        assertThatThrownBy(relay::publishPending).isInstanceOf(IllegalStateException.class);
        relay.publishPending(); // chu kỳ sau: dòng outbox vẫn chưa đánh dấu -> gửi lại

        var messages = broker.messages(OutboxRelay.TOPIC);
        System.out.println("[KẾT QUẢ] broker có " + messages.size() + " message, eventId: "
                + messages.stream().map(m -> "offset " + m.offset() + "=" + m.eventId()).toList());
        assertThat(messages).hasSize(2);
        assertThat(messages.get(0).eventId()).isEqualTo(messages.get(1).eventId());

        int applied = consumer.pollOnce();
        System.out.printf("[KẾT QUẢ] consumer áp dụng %d/2 message, HPG orderCount=%d (đúng: 1)%n", applied, orderCountOf("HPG"));
        assertThat(applied).isEqualTo(1);
        assertThat(orderCountOf("HPG")).isEqualTo(1);
    }

    @Test
    void consumerKhongIdempotent_xuLyTrung_demSai() {
        consumer.setIdempotent(false);
        orderService.placeOrder("ACC-001", "MWG", 300, new BigDecimal("60.00"));
        relay.simulateCrashAfterSendOnce();
        assertThatThrownBy(relay::publishPending).isInstanceOf(IllegalStateException.class);
        relay.publishPending();

        consumer.pollOnce();
        System.out.printf("[KẾT QUẢ] KHÔNG idempotent: MWG orderCount=%d (đúng ra là 1) -> trùng message gây sai dữ liệu%n",
                orderCountOf("MWG"));
        assertThat(orderCountOf("MWG")).isEqualTo(2);
    }

    @Test
    void consumerChetTruocKhiCommitOffset_brokerGiaoLai_vanChiApDungMotLan() {
        orderService.placeOrder("ACC-001", "VNM", 100, new BigDecimal("70.00"));
        relay.publishPending();

        consumer.simulateCrashBeforeOffsetCommitOnce();
        assertThatThrownBy(consumer::pollOnce).isInstanceOf(IllegalStateException.class);
        System.out.println("[INFO] consumer khởi động lại, poll từ offset chưa commit...");
        int appliedOnRetry = consumer.pollOnce();

        System.out.printf("[KẾT QUẢ] lần giao lại áp dụng %d message, VNM orderCount=%d%n", appliedOnRetry, orderCountOf("VNM"));
        assertThat(appliedOnRetry).isZero();
        assertThat(orderCountOf("VNM")).isEqualTo(1);
    }
}
