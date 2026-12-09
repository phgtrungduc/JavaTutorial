package com.tutorial.microservices;

import com.tutorial.microservices.saga.CashService;
import com.tutorial.microservices.saga.ExchangeGateway;
import com.tutorial.microservices.saga.OrderSaga;
import com.tutorial.microservices.saga.PlaceOrderSagaOrchestrator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Saga orchestration có compensation: đặt lệnh → giữ tiền → gửi sàn; sàn từ chối thì hoàn tiền.
 * Xem 09-microservices/02-messaging-distributed-transaction.md, Phần 7 (vì sao tránh 2PC), Phần 8.3–8.6.
 * Code: package {@code saga}, trọng tâm là {@code PlaceOrderSagaOrchestrator}.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 09-microservices/examples/pom.xml test -Dtest=SagaOrchestrationTest}
 * – console in từng bước chuyển trạng thái {@code [SAGA ...] A -> B}.
 *
 * <p><b>Kết quả mong đợi</b> (tài khoản có 100.000.000):
 * <ul>
 *   <li>Happy path: STARTED → CASH_HELD → SUBMITTED; tiền giữ 7.000.000, available còn 93.000.000.</li>
 *   <li>Sàn từ chối (mã tạm ngừng): ... → CASH_HELD → COMPENSATING → CANCELLED; tiền được hoàn đủ, held = 0.</li>
 *   <li>Không đủ tiền: STARTED → REJECTED; không có gì để bù, sàn không bị gọi.</li>
 *   <li>Gọi giao dịch bù lần nữa (giả lập command bù bị giao trùng): không hoàn thêm – compensation idempotent.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code CashService.release}, bỏ dòng kiểm tra {@code status == RELEASED}: test idempotent fail – hoàn tiền hai lần,
 *       available vượt cả số dư ban đầu. Compensation nhận trùng là chuyện bình thường với at-least-once.</li>
 *   <li>Trong orchestrator, bỏ khối {@code catch (ExchangeRejectedException e)}: saga kẹt ở CASH_HELD, tiền bị giữ mãi –
 *       lý do saga cần trạng thái lưu DB + job quét saga quá hạn (timeout) để chạy bù.</li>
 *   <li>Đổi thứ tự hai bước (gửi sàn trước, giữ tiền sau): nếu giữ tiền thất bại thì lệnh đã nằm trên sàn, không "bù" được –
 *       minh họa vì sao bước có thể bù phải đứng TRƯỚC pivot.</li>
 * </ol>
 */
@SpringBootTest(properties = "outbox.relay.enabled=false")
class SagaOrchestrationTest {

    @Autowired PlaceOrderSagaOrchestrator orchestrator;
    @Autowired CashService cash;
    @Autowired ExchangeGateway exchange;

    String accountNo;

    @BeforeEach
    void openAccount() {
        accountNo = "ACC-" + UUID.randomUUID().toString().substring(0, 8);
        cash.openAccount(accountNo, new BigDecimal("100000000"));
    }

    @AfterEach
    void resumeExchange() {
        exchange.resumeAll();
    }

    private String newOrderId() {
        return "ORD-" + UUID.randomUUID().toString().substring(0, 8);
    }

    @Test
    void happyPath_giuTien_guiSan_thanhCong() {
        OrderSaga saga = orchestrator.placeBuyOrder(newOrderId(), accountNo, "VNM", 100_000, new BigDecimal("70"));

        var acc = cash.account(accountNo);
        System.out.printf("[KẾT QUẢ] saga=%s, mã sàn=%s, available=%s, held=%s%n",
                saga.getState(), saga.getExchangeOrderId(), acc.getAvailable(), acc.getHeld());
        assertThat(saga.getState()).isEqualTo(OrderSaga.State.SUBMITTED);
        assertThat(acc.getHeld()).isEqualByComparingTo("7000000");
        assertThat(acc.getAvailable()).isEqualByComparingTo("93000000");
    }

    @Test
    void sanTuChoi_chayGiaoDichBu_hoanTien() {
        exchange.halt("XYZ");
        OrderSaga saga = orchestrator.placeBuyOrder(newOrderId(), accountNo, "XYZ", 1_000, new BigDecimal("15000"));

        var acc = cash.account(accountNo);
        System.out.printf("[KẾT QUẢ] saga=%s (%s), available=%s, held=%s -> tiền đã được hoàn%n",
                saga.getState(), saga.getReason(), acc.getAvailable(), acc.getHeld());
        assertThat(saga.getState()).isEqualTo(OrderSaga.State.CANCELLED);
        assertThat(acc.getAvailable()).isEqualByComparingTo("100000000");
        assertThat(acc.getHeld()).isEqualByComparingTo("0");
    }

    @Test
    void khongDuTien_tuChoiNgay_khongCanBu() {
        OrderSaga saga = orchestrator.placeBuyOrder(newOrderId(), accountNo, "FPT", 1_000_000, new BigDecimal("120"));

        System.out.printf("[KẾT QUẢ] saga=%s (%s)%n", saga.getState(), saga.getReason());
        assertThat(saga.getState()).isEqualTo(OrderSaga.State.REJECTED);
        assertThat(saga.getExchangeOrderId()).isNull();
        assertThat(cash.account(accountNo).getAvailable()).isEqualByComparingTo("100000000");
    }

    @Test
    void giaoDichBu_idempotent_goiLaiKhongHoanThem() {
        exchange.halt("XYZ");
        String orderId = newOrderId();
        orchestrator.placeBuyOrder(orderId, accountNo, "XYZ", 1_000, new BigDecimal("15000"));

        boolean refundedAgain = cash.release(orderId); // command bù bị giao lại lần nữa
        var acc = cash.account(accountNo);
        System.out.printf("[KẾT QUẢ] gọi hoàn tiền lần 2 -> có hoàn thêm không? %s; available=%s%n",
                refundedAgain, acc.getAvailable());
        assertThat(refundedAgain).isFalse();
        assertThat(acc.getAvailable()).isEqualByComparingTo("100000000");
    }
}
