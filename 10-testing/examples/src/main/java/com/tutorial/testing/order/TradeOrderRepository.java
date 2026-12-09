package com.tutorial.testing.order;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;

public interface TradeOrderRepository extends JpaRepository<TradeOrder, Long> {

    /** Derived query: Spring Data sinh JPQL từ tên method. Sai tên field là lỗi NGAY lúc khởi động context. */
    List<TradeOrder> findByAccountIdAndStatusOrderByCreatedAtDesc(String accountId, OrderStatus status);

    /** Tổng giá trị lệnh mua đang chờ của một tài khoản (dùng để tính sức mua đã bị "giam"). */
    @Query("""
           select coalesce(sum(o.price * o.qty), 0) from TradeOrder o
           where o.accountId = :accountId and o.side = com.tutorial.testing.order.Side.BUY
             and o.status = com.tutorial.testing.order.OrderStatus.NEW
           """)
    BigDecimal pendingBuyValue(@Param("accountId") String accountId);
}
