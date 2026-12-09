package com.tutorial.testing.order;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;

/**
 * Service đặt lệnh, "đối tượng" chính của các unit test Mockito.
 *
 * <p>Thứ tự kiểm tra: khối lượng hợp lệ → trong giờ giao dịch → rủi ro duyệt → lưu → publish event.
 * Mọi phụ thuộc vào qua constructor (kể cả {@link Clock}), nên unit test chỉ cần {@code new OrderService(...)}.
 */
@Service
public class OrderService {

    public static final int LOT_SIZE = 100;   // HOSE: khối lượng phải là bội số của 100

    private final TradeOrderRepository repository;
    private final RiskClient riskClient;
    private final OrderEventPublisher publisher;
    private final Clock clock;

    public OrderService(TradeOrderRepository repository, RiskClient riskClient,
                        OrderEventPublisher publisher, Clock clock) {
        this.repository = repository;
        this.riskClient = riskClient;
        this.publisher = publisher;
        this.clock = clock;
    }

    @Transactional
    public TradeOrder placeOrder(PlaceOrderCommand cmd) {
        if (cmd.qty() <= 0 || cmd.qty() % LOT_SIZE != 0) {
            throw new OrderRejectedException("Khối lượng phải là bội số của " + LOT_SIZE);
        }
        if (!MarketSession.isOpen(clock.instant())) {
            throw new OrderRejectedException("Ngoài giờ giao dịch");
        }
        TradeOrder order = new TradeOrder(cmd.accountId(), cmd.symbol(), cmd.side(), cmd.qty(), cmd.price(),
                clock.instant());

        RiskClient.RiskDecision decision = riskClient.check(cmd.accountId(), order.value());
        if (!decision.approved()) {
            throw new OrderRejectedException("Rủi ro từ chối: " + decision.reason());
        }

        TradeOrder saved = repository.save(order);
        publisher.orderPlaced(saved);
        return saved;
    }

    @Transactional(readOnly = true)
    public Optional<TradeOrder> findById(long id) {
        return repository.findById(id);
    }
}
