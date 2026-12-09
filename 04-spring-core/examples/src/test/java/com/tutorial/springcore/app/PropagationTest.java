package com.tutorial.springcore.app;

import com.tutorial.springcore.app.tx.TradeOrder;
import com.tutorial.springcore.app.tx.TradeOrderRepository;
import com.tutorial.springcore.app.tx.propagation.NestedSavepointService;
import com.tutorial.springcore.app.tx.propagation.OuterOrderService;
import com.tutorial.springcore.app.tx.propagation.OuterOrderService.Mode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.UnexpectedRollbackException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Propagation REQUIRED vs REQUIRES_NEW vs NESTED, và {@code UnexpectedRollbackException}.
 *
 * <p>Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 6 (6.3 REQUIRED, 6.4 REQUIRES_NEW, 6.5 NESTED)
 * và Phần 9 (rollback-only).
 *
 * <p><b>Kịch bản chung:</b> outer (REQUIRED) lưu "OUTER", gọi inner lưu "INNER" rồi inner ném lỗi; outer BẮT lỗi
 * và cố commit.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=PropagationTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <pre>
 * inner REQUIRED lỗi, outer catch      -> UnexpectedRollbackException, DB rỗng []
 *                                         (inner chỉ "tham gia" T1 nên không tự rollback, nó đánh dấu rollback-only)
 * inner REQUIRES_NEW lỗi, outer catch  -> DB [OUTER]   (T2 riêng của inner rollback, T1 commit)
 * inner REQUIRES_NEW ok, outer lỗi     -> DB [INNER]   (T2 đã commit trước, outer rollback không kéo theo được)
 * inner NESTED lỗi, outer catch        -> DB [OUTER]   (ROLLBACK TO SAVEPOINT, vẫn trong T1)
 * NESTED trên JpaTransactionManager    -> NestedTransactionNotSupportedException "does not support savepoints"
 * </pre>
 * Quan sát log: REQUIRED thấy {@code Participating transaction failed - marking existing transaction as rollback-only};
 * REQUIRES_NEW thấy {@code Suspending current transaction, creating new transaction}. {@code TxProbe} in tên
 * transaction: REQUIRED in tên của outer, REQUIRES_NEW in tên của inner. NESTED chỉ chạy được trên transaction manager
 * hỗ trợ savepoint JDBC ({@code DataSourceTransactionManager}); xem javadoc {@code NestedSavepointService}.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong test REQUIRED, cho inner KHÔNG lỗi ({@code innerFails=false}): DB có [INNER, OUTER], không exception.</li>
 *   <li>Trong {@code OuterOrderService.placeAndAudit}, bỏ khối try/catch: caller nhận đúng
 *       {@code IllegalStateException} gốc thay vì {@code UnexpectedRollbackException} khó hiểu (mục 9.3).</li>
 *   <li>Đặt {@code spring.datasource.hikari.maximum-pool-size=1} trong application.properties rồi chạy test
 *       REQUIRES_NEW: treo ~30 giây rồi lỗi lấy connection, vì outer giữ connection duy nhất mà inner cần cái thứ hai
 *       (rủi ro pool ở mục 6.4).</li>
 * </ol>
 */
@SpringBootTest
class PropagationTest {

    @Autowired OuterOrderService outer;
    @Autowired NestedSavepointService nested;
    @Autowired TradeOrderRepository repo;

    @BeforeEach
    void cleanDb() { repo.deleteAll(); }

    private List<String> symbolsInDb() {
        return repo.findAllByOrderBySymbol().stream().map(TradeOrder::getSymbol).toList();
    }

    @Test
    void innerRequiredLoi_outerCatch_unexpectedRollback() {
        assertThatThrownBy(() -> outer.placeAndAudit(Mode.REQUIRED, true))
                .isInstanceOf(UnexpectedRollbackException.class)
                .hasMessageContaining("rollback-only");

        System.out.println("[KẾT QUẢ] REQUIRED: DB = " + symbolsInDb() + " -> mất cả lệnh OUTER dù đã catch lỗi");
        assertThat(symbolsInDb()).isEmpty();
    }

    @Test
    void innerRequiresNewLoi_outerVanCommit() {
        String caught = outer.placeAndAudit(Mode.REQUIRES_NEW, true);
        System.out.println("[KẾT QUẢ] REQUIRES_NEW: DB = " + symbolsInDb());
        assertThat(caught).contains("inner REQUIRES_NEW lỗi");
        assertThat(symbolsInDb()).containsExactly("OUTER");
    }

    @Test
    void innerRequiresNewDaCommit_outerLoiSauDo_innerVanCon() {
        assertThatThrownBy(() -> outer.auditThenFail()).isInstanceOf(IllegalStateException.class);
        System.out.println("[KẾT QUẢ] REQUIRES_NEW đã commit, outer rollback: DB = " + symbolsInDb());
        assertThat(symbolsInDb()).containsExactly("INNER");
    }

    @Test
    void innerNestedLoi_rollbackVeSavepoint_outerVanCommit() {
        String caught = nested.placeAndAudit(true);
        System.out.println("[KẾT QUẢ] NESTED: DB = " + symbolsInDb());
        assertThat(caught).isEqualTo("inner NESTED lỗi");     // đúng lỗi nghiệp vụ, không phải lỗi hạ tầng
        assertThat(symbolsInDb()).containsExactly("OUTER");
    }

    @Test
    void innerNestedThanhCong_cungCommitVoiOuter() {
        assertThat(nested.placeAndAudit(false)).isEqualTo("none");
        assertThat(symbolsInDb()).containsExactly("INNER", "OUTER");
    }

    @Test
    void nestedTrenJpaTransactionManager_khongHoTroSavepoint() {
        // Bẫy thật: bản nháp đầu của demo này "pass nhầm" vì outer catch RuntimeException và nuốt luôn lỗi này,
        // tưởng đó là lỗi nghiệp vụ của inner. Bài học: đừng catch exception quá rộng.
        String caught = outer.placeAndAudit(Mode.NESTED_ON_JPA, false);
        System.out.println("[KẾT QUẢ] NESTED trên JPA: " + caught);
        assertThat(caught).startsWith("NestedTransactionNotSupportedException")
                          .contains("does not support savepoints");
    }
}
