package com.tutorial.springcore.app;

import com.tutorial.springcore.app.tx.TradeOrderRepository;
import com.tutorial.springcore.app.tx.rollback.InsufficientBalanceException;
import com.tutorial.springcore.app.tx.rollback.RollbackRuleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Rollback rules: mặc định chỉ RuntimeException/Error mới rollback; checked exception thì COMMIT.
 *
 * <p>Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 8 (mục 8.1).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=RollbackRuleTest}
 *
 * <p><b>Kết quả mong đợi</b> (đếm bản ghi sau khi method ném lỗi):
 * <pre>
 * checked exception, mặc định          -> 1 bản ghi (COMMIT!)   log: "Committing JPA transaction"
 * checked exception, rollbackFor        -> 0 bản ghi
 * RuntimeException                      -> 0 bản ghi             log: "Initiating transaction rollback"
 * bắt rồi nuốt RuntimeException         -> 1 bản ghi (COMMIT!)
 * </pre>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Cho {@code InsufficientBalanceException} kế thừa {@code RuntimeException}: test đầu đổi thành 0 bản ghi.</li>
 *   <li>Thêm {@code noRollbackFor = IllegalStateException.class} vào {@code placeWithRuntimeException}: thành 1 bản ghi.</li>
 *   <li>Trong {@code placeAndSwallow}, thêm
 *       {@code TransactionAspectSupport.currentTransactionStatus().setRollbackOnly()} trong khối catch: 0 bản ghi.</li>
 *   <li>(Spring 6.2) Thêm {@code @EnableTransactionManagement(rollbackOn = RollbackOn.ALL_EXCEPTIONS)} lên
 *       {@code SpringCoreDemoApplication}: test đầu cũng thành 0 bản ghi mà không cần {@code rollbackFor}.</li>
 * </ol>
 */
@SpringBootTest
class RollbackRuleTest {

    @Autowired RollbackRuleService service;
    @Autowired TradeOrderRepository repo;

    @BeforeEach
    void cleanDb() { repo.deleteAll(); }

    @Test
    void checkedException_macDinh_vanCommit() {
        assertThatThrownBy(() -> service.placeWithCheckedException("VNM"))
                .isInstanceOf(InsufficientBalanceException.class);

        System.out.println("[KẾT QUẢ] checked exception: còn " + repo.count() + " bản ghi -> đã COMMIT dù có lỗi");
        assertThat(repo.count()).isEqualTo(1);
    }

    @Test
    void checkedException_rollbackFor_thiRollback() {
        assertThatThrownBy(() -> service.placeWithCheckedExceptionRollbackFor("VNM"))
                .isInstanceOf(InsufficientBalanceException.class);
        assertThat(repo.count()).isZero();
    }

    @Test
    void runtimeException_macDinh_rollback() {
        assertThatThrownBy(() -> service.placeWithRuntimeException("VNM"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(repo.count()).isZero();
    }

    @Test
    void nuotException_interceptorKhongThay_vanCommit() {
        service.placeAndSwallow("VNM");
        System.out.println("[KẾT QUẢ] nuốt exception: còn " + repo.count() + " bản ghi");
        assertThat(repo.count()).isEqualTo(1);
    }
}
