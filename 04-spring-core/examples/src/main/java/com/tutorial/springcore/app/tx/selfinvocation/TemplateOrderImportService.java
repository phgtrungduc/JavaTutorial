package com.tutorial.springcore.app.tx.selfinvocation;

import com.tutorial.springcore.app.tx.TradeOrder;
import com.tutorial.springcore.app.tx.TradeOrderRepository;
import com.tutorial.springcore.app.tx.TxProbe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * CÁCH SỬA 2: quản lý transaction bằng code với {@link TransactionTemplate}. Không phụ thuộc proxy nên gọi
 * method private trong cùng class vẫn có transaction.
 * Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 4 mục 4.3 "Cách 2" và Phần 11.
 *
 * <p>Lưu ý (đúng cảnh báo trong tài liệu): KHÔNG gọi {@code setPropagationBehavior} trên bean
 * {@code TransactionTemplate} dùng chung do Boot tạo sẵn, vì sẽ ảnh hưởng mọi chỗ khác. Ở đây tự tạo
 * một instance RIÊNG từ {@link PlatformTransactionManager}.
 */
@Service
public class TemplateOrderImportService {

    private static final Logger log = LoggerFactory.getLogger(TemplateOrderImportService.class);
    private final TradeOrderRepository orderRepository;
    private final TransactionTemplate requiresNewTx;

    public TemplateOrderImportService(TradeOrderRepository orderRepository, PlatformTransactionManager txManager) {
        this.orderRepository = orderRepository;
        this.requiresNewTx = new TransactionTemplate(txManager);   // instance riêng, không đụng bean dùng chung
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewTx.setName("import-one");
    }

    public ImportReport importOrders(List<TradeOrder> orders) {
        ImportReport report = new ImportReport();
        for (TradeOrder o : orders) {
            try {
                requiresNewTx.executeWithoutResult(status -> importOne(o, report)); // mỗi đơn 1 transaction
            } catch (Exception e) {
                log.warn("Bỏ qua đơn {}: {}", o, e.getMessage());
                report.skipped().add(o.getSymbol());
            }
        }
        return report;
    }

    private void importOne(TradeOrder o, ImportReport report) {   // private vẫn được: không cần proxy
        report.txActivePerOrder().add(TxProbe.active());
        log.info("importOne({}) -> {}", o, TxProbe.describe());
        orderRepository.save(o);
        if (o.getQty() <= 0) throw new IllegalArgumentException("qty không hợp lệ");
    }
}
