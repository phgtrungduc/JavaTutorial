package com.tutorial.springcore.app.tx.propagation;

import com.tutorial.springcore.app.tx.TxProbe;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

/**
 * NESTED = savepoint trong CÙNG một transaction vật lý.
 * Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 6 (mục 6.5).
 *
 * <p>Vì sao không dùng {@code @Transactional(propagation = NESTED)} như các demo khác? Transaction manager mặc định
 * của ứng dụng này là {@code JpaTransactionManager}, và với Hibernate nó từ chối savepoint (xem
 * {@code InnerAuditService.nestedWithJpa} và test tương ứng). NESTED là tính năng của tầng JDBC, nên ở đây dùng
 * {@link DataSourceTransactionManager} + {@link JdbcTemplate}.
 *
 * <p>Transaction manager này được tạo bằng {@code new} chứ KHÔNG khai báo {@code @Bean}: nếu khai báo thêm một
 * bean {@code PlatformTransactionManager}, auto-config của Boot sẽ lùi lại và không tạo JpaTransactionManager nữa.
 * Hai {@link TransactionTemplate} (outer REQUIRED, inner NESTED) dùng chung một manager nên chung transaction.
 */
@Service
public class NestedSavepointService {

    private final JdbcTemplate jdbc;
    private final TransactionTemplate outerTx;
    private final TransactionTemplate nestedTx;

    public NestedSavepointService(DataSource dataSource, JdbcTemplate jdbc) {
        this.jdbc = jdbc;   // cùng DataSource với manager bên dưới → JdbcTemplate tự tham gia transaction
        DataSourceTransactionManager txManager = new DataSourceTransactionManager(dataSource);
        this.outerTx = new TransactionTemplate(txManager);
        this.nestedTx = new TransactionTemplate(txManager);
        this.nestedTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
        this.outerTx.setName("nested-demo-outer");   // tên hiện trong log và TxProbe
        this.nestedTx.setName("nested-demo-inner");
    }

    /** Giống {@code OuterOrderService.placeAndAudit}: lưu OUTER, inner lưu INNER rồi (tùy tham số) lỗi, outer bắt lỗi. */
    public String placeAndAudit(boolean innerFails) {
        return outerTx.execute(outerStatus -> {
            System.out.println("  outer (JDBC)        -> " + TxProbe.describe());
            jdbc.update("insert into trade_order(symbol, qty) values (?, ?)", "OUTER", 100);
            try {
                nestedTx.executeWithoutResult(nestedStatus -> {        // tạo SAVEPOINT
                    System.out.println("  inner NESTED        -> " + TxProbe.describe()
                            + ", hasSavepoint = " + nestedStatus.hasSavepoint());
                    jdbc.update("insert into trade_order(symbol, qty) values (?, ?)", "INNER", 1);
                    if (innerFails) throw new IllegalStateException("inner NESTED lỗi");
                });                                                     // lỗi → ROLLBACK TO SAVEPOINT
                return "none";
            } catch (IllegalStateException e) {
                System.out.println("  outer bắt lỗi: " + e.getMessage() + " -> đi tiếp, commit phần của outer");
                return e.getMessage();
            }
        });
    }
}
