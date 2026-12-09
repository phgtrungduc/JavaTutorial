package com.tutorial.microservices.saga;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * Saga orchestration cho nghiệp vụ đặt lệnh mua. Xem 09-microservices/02-messaging-distributed-transaction.md, Phần 8.
 *
 * <pre>
 *   STARTED ──giữ tiền OK──▶ CASH_HELD ──sàn nhận──▶ SUBMITTED (xong)
 *      │                         │
 *      │ không đủ tiền           │ sàn từ chối
 *      ▼                         ▼
 *   REJECTED               COMPENSATING ──hoàn tiền (giao dịch bù)──▶ CANCELLED
 * </pre>
 *
 * <p>Mỗi mũi tên là một LOCAL transaction riêng (lưu saga, giữ tiền, hoàn tiền đều commit độc lập) – không có
 * transaction phân tán nào bao trùm. Giữa các bước, dữ liệu trung gian đã commit và người khác nhìn thấy được
 * (saga thiếu isolation); trạng thái CASH_HELD trên saga đóng vai "semantic lock" (Phần 8.5).
 *
 * <p>Gửi sàn là pivot transaction (Phần 8.4): sàn đã nhận lệnh thì không "bù" được nữa, saga chắc chắn đi tới cuối.
 * Vì vậy bước bù được (giữ tiền) đặt TRƯỚC pivot.
 *
 * <p>Đơn giản hoá so với thực tế: orchestrator gọi participant trực tiếp và đồng bộ. Hệ thống thật gửi command qua
 * broker (ghi vào outbox cùng transaction với việc đổi trạng thái saga) và xử lý reply bất đồng bộ. Và lưu ý:
 * timeout khi gửi sàn KHÁC với bị từ chối – lệnh có thể đã tới sàn, nên phải hỏi lại trạng thái chứ không được
 * hoàn tiền mù quáng.
 */
@Service
public class PlaceOrderSagaOrchestrator {

    private final OrderSagaRepository sagas;
    private final CashService cash;
    private final ExchangeGateway exchange;

    PlaceOrderSagaOrchestrator(OrderSagaRepository sagas, CashService cash, ExchangeGateway exchange) {
        this.sagas = sagas;
        this.cash = cash;
        this.exchange = exchange;
    }

    public OrderSaga placeBuyOrder(String orderId, String accountNo, String symbol, int quantity, BigDecimal price) {
        OrderSaga saga = sagas.save(new OrderSaga(orderId, accountNo, symbol, quantity, price)); // local tx 1
        System.out.println("   [SAGA " + orderId + "] bắt đầu: mua " + quantity + " " + symbol + ", cần " + saga.amount());

        // Bước 1 (compensatable): giữ tiền
        try {
            cash.hold(orderId, accountNo, saga.amount());                                        // local tx 2
        } catch (InsufficientFundsException e) {
            return transition(saga, OrderSaga.State.REJECTED, e.getMessage()); // chưa làm gì để bù
        }
        saga = transition(saga, OrderSaga.State.CASH_HELD, null);                               // local tx 3

        // Bước 2 (pivot): gửi sàn
        try {
            String exchangeOrderId = exchange.submit(orderId, symbol, quantity);
            saga.setExchangeOrderId(exchangeOrderId);
            return transition(saga, OrderSaga.State.SUBMITTED, "sàn xác nhận " + exchangeOrderId);
        } catch (ExchangeRejectedException e) {
            saga = transition(saga, OrderSaga.State.COMPENSATING, e.getMessage());
            boolean refunded = cash.release(orderId);                                            // giao dịch bù
            System.out.println("   [SAGA " + orderId + "] giao dịch bù: hoàn tiền đã giữ -> " + (refunded ? "OK" : "đã hoàn trước đó"));
            return transition(saga, OrderSaga.State.CANCELLED, null);
        }
    }

    private OrderSaga transition(OrderSaga saga, OrderSaga.State next, String reason) {
        saga.moveTo(next, reason);
        return sagas.save(saga); // merge + tăng version; dùng object trả về cho bước sau
    }
}
