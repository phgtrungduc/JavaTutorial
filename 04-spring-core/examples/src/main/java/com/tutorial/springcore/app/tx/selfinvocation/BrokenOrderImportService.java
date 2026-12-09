package com.tutorial.springcore.app.tx.selfinvocation;

import com.tutorial.springcore.app.tx.TradeOrder;
import com.tutorial.springcore.app.tx.TradeOrderRepository;
import com.tutorial.springcore.app.tx.TxProbe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * PHIÊN BẢN LỖI: đúng y ví dụ {@code importOrders/importOne} trong
 * {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 4 (mục 4.1–4.2).
 *
 * <p>{@code importOrders} gọi {@code importOne(o)}, tức {@code this.importOne(o)}. {@code this} là object thật,
 * không phải proxy, nên {@code @Transactional(REQUIRES_NEW)} bị BỎ QUA hoàn toàn. Mỗi {@code save} tự commit
 * (repository của Spring Data có transaction riêng), nên đơn {@code qty <= 0} vẫn nằm trong DB dù sau đó có
 * exception. Không lỗi, không cảnh báo.
 *
 * <p>Test chứng minh: {@code SelfInvocationTransactionTest}.
 */
@Service
public class BrokenOrderImportService {

    private static final Logger log = LoggerFactory.getLogger(BrokenOrderImportService.class);
    private final TradeOrderRepository orderRepository;

    public BrokenOrderImportService(TradeOrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    public ImportReport importOrders(List<TradeOrder> orders) {
        ImportReport report = new ImportReport();
        for (TradeOrder o : orders) {
            try {
                importOne(o, report);            // = this.importOne(...) → KHÔNG qua proxy
            } catch (Exception e) {
                log.warn("Bỏ qua đơn {}: {}", o, e.getMessage());
                report.skipped().add(o.getSymbol());
            }
        }
        return report;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)  // mong muốn: mỗi đơn 1 transaction (nhưng vô tác dụng)
    public void importOne(TradeOrder o, ImportReport report) {
        report.txActivePerOrder().add(TxProbe.active());
        log.info("importOne({}) -> {}", o, TxProbe.describe());
        orderRepository.save(o);
        if (o.getQty() <= 0) throw new IllegalArgumentException("qty không hợp lệ");
    }
}
