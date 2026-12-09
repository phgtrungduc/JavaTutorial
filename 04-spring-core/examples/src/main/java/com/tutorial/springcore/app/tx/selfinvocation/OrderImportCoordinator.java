package com.tutorial.springcore.app.tx.selfinvocation;

import com.tutorial.springcore.app.tx.TradeOrder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * CÁCH SỬA 1 (nên dùng), phần "điều phối": gọi {@code importOne} qua một bean KHÁC.
 * Biến {@code importer} trỏ tới PROXY của {@link SingleOrderImporter}, nên mỗi lời gọi đi qua
 * {@code TransactionInterceptor} và được mở một transaction REQUIRES_NEW riêng.
 */
@Service
public class OrderImportCoordinator {

    private static final Logger log = LoggerFactory.getLogger(OrderImportCoordinator.class);
    private final SingleOrderImporter importer;   // Spring inject PROXY vào đây

    public OrderImportCoordinator(SingleOrderImporter importer) {
        this.importer = importer;
    }

    public ImportReport importOrders(List<TradeOrder> orders) {
        ImportReport report = new ImportReport();
        for (TradeOrder o : orders) {
            try {
                importer.importOne(o, report);   // đi qua proxy → @Transactional có tác dụng
            } catch (Exception e) {
                log.warn("Bỏ qua đơn {}: {}", o, e.getMessage());
                report.skipped().add(o.getSymbol());
            }
        }
        return report;
    }
}
