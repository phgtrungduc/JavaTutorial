package com.tutorial.springcore.app.tx.selfinvocation;

import com.tutorial.springcore.app.tx.TradeOrder;
import com.tutorial.springcore.app.tx.TradeOrderRepository;
import com.tutorial.springcore.app.tx.TxProbe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * CÁCH SỬA 1 (nên dùng), phần "xử lý từng đơn": tách {@code importOne} sang bean riêng.
 * Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 4, mục 4.3 "Cách 1".
 */
@Service
public class SingleOrderImporter {

    private static final Logger log = LoggerFactory.getLogger(SingleOrderImporter.class);
    private final TradeOrderRepository orderRepository;

    public SingleOrderImporter(TradeOrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void importOne(TradeOrder o, ImportReport report) {
        report.txActivePerOrder().add(TxProbe.active());
        log.info("importOne({}) -> {}", o, TxProbe.describe());
        orderRepository.save(o);
        // Exception ném ra SAU save, nhưng vì đang trong transaction của riêng đơn này nên save bị rollback.
        if (o.getQty() <= 0) throw new IllegalArgumentException("qty không hợp lệ");
    }
}
