package com.tutorial.microservices.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/**
 * Order Service phía PRODUCER của Transactional Outbox. Xem 09-microservices/02-messaging-distributed-transaction.md, Phần 9.1–9.2.
 *
 * <p>Không gọi broker ở đây. Chỉ ghi vào MỘT chỗ là database: INSERT trade_orders + INSERT outbox trong cùng một
 * transaction ACID, nên chúng cùng commit hoặc cùng rollback. Việc chuyển event sang broker là của {@link OutboxRelay}.
 */
@Service
public class OrderService {

    /** Hạn mức giá trị một lệnh. Vượt hạn mức → exception SAU khi đã ghi cả hai bảng, để thấy rollback kéo theo outbox. */
    static final BigDecimal MAX_ORDER_VALUE = new BigDecimal("1000000000");

    private final TradeOrderRepository orders;
    private final OutboxRepository outbox;
    private final ObjectMapper mapper;

    public OrderService(TradeOrderRepository orders, OutboxRepository outbox, ObjectMapper mapper) {
        this.orders = orders;
        this.outbox = outbox;
        this.mapper = mapper;
    }

    @Transactional
    public TradeOrder placeOrder(String accountNo, String symbol, int quantity, BigDecimal price) {
        TradeOrder order = orders.save(new TradeOrder(accountNo, symbol, quantity, price));
        outbox.save(new OutboxEvent("Order", order.getId().toString(), "OrderPlaced",
                toJson(new OrderPlacedEvent(order.getId(), accountNo, symbol, quantity, price))));

        // Giả lập một lỗi xảy ra sau khi đã ghi cả hai bảng (ví dụ kiểm tra hạn mức, lỗi lúc commit...).
        if (price.multiply(BigDecimal.valueOf(quantity)).compareTo(MAX_ORDER_VALUE) > 0) {
            throw new IllegalArgumentException("Vượt hạn mức giá trị lệnh");
        }
        return order;
    }

    private String toJson(Object payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
