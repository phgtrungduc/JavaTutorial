package com.tutorial.springcore.app;

import com.tutorial.springcore.app.tx.TradeOrder;
import com.tutorial.springcore.app.tx.TradeOrderRepository;
import com.tutorial.springcore.app.tx.selfinvocation.BrokenOrderImportService;
import com.tutorial.springcore.app.tx.selfinvocation.ImportReport;
import com.tutorial.springcore.app.tx.selfinvocation.OrderImportCoordinator;
import com.tutorial.springcore.app.tx.selfinvocation.TemplateOrderImportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SELF-INVOCATION làm {@code @Transactional} mất tác dụng: chứng minh bằng cách ĐẾM BẢN GHI trong DB.
 *
 * <p>Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 4 (4.1 hiện tượng, 4.2 vì sao, 4.3 cách sửa).
 *
 * <p><b>Kịch bản:</b> import 3 lệnh, lệnh giữa có {@code qty = 0} (không hợp lệ). Yêu cầu nghiệp vụ: mỗi lệnh một
 * transaction riêng; lệnh lỗi bị rollback, các lệnh khác vẫn lưu → DB phải còn ĐÚNG 2 lệnh.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=SelfInvocationTransactionTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>{@code BrokenOrderImportService}: DB có 3 lệnh (cả lệnh lỗi!), {@code TxProbe} báo
 *       "KHÔNG có transaction" trong {@code importOne}. Log của JpaTransactionManager chỉ có các transaction ngắn
 *       của {@code SimpleJpaRepository.save}, không có dòng nào {@code PROPAGATION_REQUIRES_NEW}.</li>
 *   <li>{@code OrderImportCoordinator} (tách bean) và {@code TemplateOrderImportService} (TransactionTemplate):
 *       DB có 2 lệnh, mỗi lần {@code importOne} đều "tx ĐANG MỞ". Log có
 *       {@code Creating new transaction with name [...importOne]: PROPAGATION_REQUIRES_NEW} và
 *       {@code Initiating transaction rollback} cho lệnh lỗi.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code SingleOrderImporter}, đổi {@code REQUIRES_NEW} thành {@code REQUIRED} và gắn
 *       {@code @Transactional} lên {@code OrderImportCoordinator.importOrders}: đơn lỗi đánh dấu rollback-only
 *       transaction chung → cả batch rollback và ném {@code UnexpectedRollbackException} (xem PropagationTest).</li>
 *   <li>Trong {@code BrokenOrderImportService}, đổi thứ tự: kiểm tra {@code qty} TRƯỚC rồi mới {@code save}: test
 *       "broken" ra 2 bản ghi, che giấu bug. Đó là lý do lỗi self-invocation hay lọt qua code review.</li>
 *   <li>In {@code brokenService.getClass()}: vẫn là proxy {@code $$SpringCGLIB$$}! Proxy có đó, chỉ là lời gọi
 *       nội bộ không đi qua nó.</li>
 * </ol>
 */
@SpringBootTest
class SelfInvocationTransactionTest {

    @Autowired BrokenOrderImportService brokenService;
    @Autowired OrderImportCoordinator coordinator;
    @Autowired TemplateOrderImportService templateService;
    @Autowired TradeOrderRepository repo;

    @BeforeEach
    void cleanDb() { repo.deleteAll(); }

    private static List<TradeOrder> batch() {
        return List.of(new TradeOrder("VNM", 100), new TradeOrder("BAD", 0), new TradeOrder("FPT", 200));
    }

    @Test
    void selfInvocation_khongMoTransaction_donLoiVanBiLuu() {
        ImportReport report = brokenService.importOrders(batch());

        List<String> inDb = repo.findAllByOrderBySymbol().stream().map(TradeOrder::getSymbol).toList();
        System.out.println("[KẾT QUẢ] self-invocation: DB có " + inDb + " (mong đợi [FPT, VNM]) -> lệnh BAD lọt vào DB!");

        assertThat(report.skipped()).containsExactly("BAD");             // exception VẪN được ném...
        assertThat(report.txActivePerOrder()).containsOnly(false);       // ...nhưng không hề có transaction
        assertThat(inDb).containsExactly("BAD", "FPT", "VNM");
    }

    @Test
    void cachSua1_tachBean_moiDonMotTransaction() {
        ImportReport report = coordinator.importOrders(batch());

        List<String> inDb = repo.findAllByOrderBySymbol().stream().map(TradeOrder::getSymbol).toList();
        System.out.println("[KẾT QUẢ] tách bean: DB có " + inDb);

        assertThat(report.txActivePerOrder()).containsOnly(true);
        assertThat(inDb).containsExactly("FPT", "VNM");
    }

    @Test
    void cachSua2_transactionTemplate_moiDonMotTransaction() {
        ImportReport report = templateService.importOrders(batch());

        List<String> inDb = repo.findAllByOrderBySymbol().stream().map(TradeOrder::getSymbol).toList();
        System.out.println("[KẾT QUẢ] TransactionTemplate: DB có " + inDb);

        assertThat(report.txActivePerOrder()).containsOnly(true);
        assertThat(inDb).containsExactly("FPT", "VNM");
    }
}
