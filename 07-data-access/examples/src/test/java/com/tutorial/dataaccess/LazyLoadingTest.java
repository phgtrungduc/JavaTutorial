package com.tutorial.dataaccess;

import com.tutorial.dataaccess.domain.Account;
import com.tutorial.dataaccess.domain.TradeOrder;
import com.tutorial.dataaccess.domain.TradeOrder.Side;
import com.tutorial.dataaccess.repository.AccountRepository;
import com.tutorial.dataaccess.repository.TradeOrderRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.Hibernate;
import org.hibernate.LazyInitializationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Lazy loading, proxy và LazyInitializationException. Xem 07-data-access/01-jpa-hibernate.md, Phần 6.3–6.5
 * và Phần 4.5 ({@code findById} vs {@code getReferenceById}).
 *
 * <p>Quan trọng: module này đặt {@code spring.jpa.open-in-view=false}. Với web app Spring Boot, OSIV mặc định
 * BẬT – persistence context sống tới hết request nên lỗi này bị "che", đổi lại query lazy chạy cả trong lúc
 * serialize JSON. Ở test (không có web request) không có OSIV, nên thấy đúng bản chất.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 07-data-access/examples/pom.xml test -Dtest=LazyLoadingTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>Lấy lệnh bằng {@code findById} (transaction của repository đã đóng), rồi chạm {@code getExecutions()}:
 *       ném {@code LazyInitializationException: ... could not initialize proxy - no Session}.</li>
 *   <li>Làm cùng việc đó bên trong transaction: chạy được, thêm 1 câu SELECT lúc chạm collection.</li>
 *   <li>{@code getReferenceById}: trả về proxy (tên class kiểu {@code Account$HibernateProxy$...}),
 *       0 câu SQL cho tới khi gọi getter không phải id.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code TradeOrder}, đổi {@code @OneToMany} thành {@code fetch = FetchType.EAGER}: test đầu sẽ fail vì
 *       không còn exception – nhưng mọi chỗ load lệnh đều kéo theo executions, kể cả khi không cần (đừng làm vậy ngoài đời).</li>
 *   <li>Đổi {@code findById} trong test đầu thành {@code orders.findByStatus(NEW).get(0)} (có @EntityGraph): không còn
 *       exception vì collection đã được fetch sẵn – đây là cách sửa đúng, thay vì bật OSIV.</li>
 *   <li>Trong test proxy, gọi {@code ref.getAccountNo()} trước dòng assert 0 câu SQL: proxy bị khởi tạo, thành 1 câu.</li>
 * </ol>
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class LazyLoadingTest {

    @Autowired TradeOrderRepository orders;
    @Autowired AccountRepository accounts;
    @Autowired PlatformTransactionManager txManager;
    @Autowired EntityManagerFactory emf;
    @Autowired JdbcTemplate jdbc;

    TransactionTemplate tx;
    Long orderId;
    Long accountId;

    @BeforeEach
    void seed() {
        tx = new TransactionTemplate(txManager);
        tx.executeWithoutResult(s -> {
            Account acc = accounts.save(new Account("ACC-LAZY", new BigDecimal("5000.00")));
            TradeOrder o = new TradeOrder("VCB", Side.BUY, 200, new BigDecimal("90.00"));
            o.setAccount(acc);
            o.addExecution(200, new BigDecimal("90.00"));
            orderId = orders.save(o).getId();
            accountId = acc.getId();
        });
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from executions");
        jdbc.update("delete from trade_orders");
        jdbc.update("delete from accounts");
    }

    @Test
    void chamLazyCollectionNgoaiTransaction_nemLazyInitializationException() {
        TradeOrder order = orders.findById(orderId).orElseThrow(); // session đã đóng khi method trả về
        System.out.println("[INFO] executions đã được khởi tạo chưa? " + Hibernate.isInitialized(order.getExecutions()));

        assertThatThrownBy(() -> order.getExecutions().size())
                .isInstanceOf(LazyInitializationException.class)
                .satisfies(e -> System.out.println("[KẾT QUẢ] " + e.getClass().getSimpleName() + ": " + e.getMessage()));
    }

    @Test
    void chamLazyCollectionTrongTransaction_chayDuoc() {
        SqlStats sql = new SqlStats(emf);
        sql.reset();
        int count = tx.execute(s -> orders.findById(orderId).orElseThrow().getExecutions().size());
        System.out.printf("[KẾT QUẢ] trong transaction: %d execution, số câu SQL = %d (1 lệnh + 1 lazy load)%n",
                count, sql.statements());
        assertThat(count).isEqualTo(1);
        assertThat(sql.statements()).isEqualTo(2);
    }

    @Test
    void getReferenceById_traVeProxy_chuaChayQuery() {
        SqlStats sql = new SqlStats(emf);
        tx.executeWithoutResult(s -> {
            sql.reset();
            Account ref = accounts.getReferenceById(accountId);
            System.out.println("[KẾT QUẢ] class thật của reference: " + ref.getClass().getName());
            System.out.println("[KẾT QUẢ] đã khởi tạo? " + Hibernate.isInitialized(ref) + ", số câu SQL = " + sql.statements());
            assertThat(Hibernate.isInitialized(ref)).isFalse();
            assertThat(sql.statements()).isZero();

            ref.getAccountNo(); // chạm field thật -> proxy tự SELECT
            System.out.println("[KẾT QUẢ] sau getAccountNo(): số câu SQL = " + sql.statements());
            assertThat(sql.statements()).isEqualTo(1);
        });
    }
}
