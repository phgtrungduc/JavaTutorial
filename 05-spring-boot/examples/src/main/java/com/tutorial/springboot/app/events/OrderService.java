package com.tutorial.springboot.app.events;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Objects;

/**
 * Đặt lệnh rồi PUBLISH event, thay vì gọi thẳng NotificationService, AuditService, RiskService...
 * Xem {@code 01-ioc-di-bean.md} (module 04), Phần 11 (Application Events) và
 * {@code 05-spring-boot/01-spring-boot-auto-config.md}.
 *
 * <p>Event được publish BÊN TRONG transaction. Listener nào chạy lúc nào: xem {@link OrderEventListeners}.
 */
@Service
public class OrderService {

    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher events;

    public OrderService(JdbcTemplate jdbc, ApplicationEventPublisher events) {
        this.jdbc = jdbc;
        this.events = events;
    }

    /** @param failAfterPublish true = giả lập lỗi SAU khi đã publish event (ví dụ lỗi ghi sổ lệnh) → rollback. */
    @Transactional
    public long placeOrder(String symbol, int qty, boolean failAfterPublish) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "insert into placed_order(symbol, qty) values (?, ?)", Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, symbol);
            ps.setInt(2, qty);
            return ps;
        }, keys);
        long id = Objects.requireNonNull(keys.getKey()).longValue();

        events.publishEvent(new OrderPlacedEvent(id, symbol, qty));
        System.out.println("[SERVICE] đã publish OrderPlacedEvent #" + id + ", transaction CHƯA commit");

        if (failAfterPublish) throw new IllegalStateException("Lỗi ghi sổ lệnh, rollback");
        return id;
    }
}
