package com.tutorial.dataaccess;

import com.tutorial.dataaccess.domain.Account;
import com.tutorial.dataaccess.domain.TradeOrder;
import com.tutorial.dataaccess.domain.TradeOrder.Side;
import com.tutorial.dataaccess.domain.TradeOrder.Status;
import com.tutorial.dataaccess.repository.AccountRepository;
import com.tutorial.dataaccess.repository.TradeOrderRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;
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

/**
 * Persistence context: first-level cache, dirty checking, readOnly, entity detached/merge, bulk update.
 * Xem 07-data-access/01-jpa-hibernate.md, Phần 2 (lifecycle), Phần 3 (persistence context, dirty checking, flush),
 * Phần 4 (persist vs merge) và Phần 9.6 (bulk update).
 *
 * <p>Class này tắt transaction mặc định của {@code @DataJpaTest} ({@code NOT_SUPPORTED}) và tự mở transaction
 * bằng {@link TransactionTemplate}, để thấy rõ ranh giới "trong transaction" / "sau khi commit" – giống một
 * service {@code @Transactional} thật. Kết quả cuối được kiểm tra bằng JdbcTemplate (đọc thẳng DB, không qua JPA).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 07-data-access/examples/pom.xml test -Dtest=PersistenceContextTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>{@code find()} hai lần cùng id trong một transaction: 1 câu SELECT, cùng một object (==).</li>
 *   <li>Sửa field rồi KHÔNG gọi save: commit vẫn sinh UPDATE – dirty checking so với snapshot lúc load.</li>
 *   <li>Cùng thao tác trong transaction {@code readOnly = true}: KHÔNG có UPDATE (Spring đặt FlushMode.MANUAL).</li>
 *   <li>Sửa entity đã detached: không ai lưu; phải {@code save()/merge()} mới vào DB.</li>
 *   <li>Bulk update: entity đã load vẫn thấy giá trị cũ cho tới khi refresh/clear.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code dirtyChecking_...}, thêm {@code em.detach(acc)} sau {@code find}: không còn UPDATE vì
 *       entity không còn được persistence context theo dõi.</li>
 *   <li>Trong {@code readOnly_...}, đổi {@code setReadOnly(true)} thành {@code false}: UPDATE quay lại.</li>
 *   <li>Trong {@code firstLevelCache_...}, gọi {@code em.clear()} giữa hai lần find: thành 2 câu SELECT và hai object khác nhau.</li>
 *   <li>Thêm {@code clearAutomatically = true} vào {@code @Modifying} của {@code bulkUpdateStatus}: test bulk update
 *       sẽ fail ở chỗ assert "vẫn thấy NEW" vì persistence context đã bị xoá, đọc lại ra CANCELLED.</li>
 * </ol>
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PersistenceContextTest {

    @PersistenceContext EntityManager em;   // proxy dùng chung, tự gắn với transaction hiện tại (Phần 1.4)
    @Autowired EntityManagerFactory emf;
    @Autowired PlatformTransactionManager txManager;
    @Autowired JdbcTemplate jdbc;
    @Autowired AccountRepository accounts;
    @Autowired TradeOrderRepository orders;

    TransactionTemplate tx;
    SqlStats sql;
    Long accountId;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(txManager);
        sql = new SqlStats(emf);
        accountId = tx.execute(s -> accounts.save(new Account("ACC-001", new BigDecimal("1000.00"))).getId());
        sql.reset();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from executions");
        jdbc.update("delete from trade_orders");
        jdbc.update("delete from accounts");
    }

    private BigDecimal balanceInDb() {
        return jdbc.queryForObject("select balance from accounts where id = ?", BigDecimal.class, accountId);
    }

    @Test
    void firstLevelCache_findHaiLan_chi1CauSelect_vaCungMotObject() {
        tx.executeWithoutResult(s -> {
            Account a1 = em.find(Account.class, accountId);
            Account a2 = em.find(Account.class, accountId); // lấy từ persistence context, không đi DB
            System.out.printf("[KẾT QUẢ] a1 == a2: %s, số câu SQL = %d%n", a1 == a2, sql.statements());
            assertThat(a1).isSameAs(a2);
        });
        assertThat(sql.statements()).isEqualTo(1);
    }

    @Test
    void dirtyChecking_suaFieldKhongGoiSave_vanSinhUpdateKhiCommit() {
        tx.executeWithoutResult(s -> {
            Account acc = em.find(Account.class, accountId);   // managed + Hibernate chụp snapshot
            acc.deposit(new BigDecimal("500.00"));              // chỉ sửa object Java, KHÔNG gọi save()
            System.out.println("... sắp commit: lúc flush Hibernate so object với snapshot và thấy balance đã đổi");
        });
        System.out.printf("[KẾT QUẢ] balance trong DB = %s, số entity UPDATE = %d%n", balanceInDb(), sql.entityUpdates());
        assertThat(balanceInDb()).isEqualByComparingTo("1500.00");
        assertThat(sql.entityUpdates()).isEqualTo(1);
    }

    @Test
    void readOnlyTransaction_khongFlush_nenThayDoiBiBoQua() {
        TransactionTemplate readOnlyTx = new TransactionTemplate(txManager);
        readOnlyTx.setReadOnly(true); // tương đương @Transactional(readOnly = true)
        readOnlyTx.executeWithoutResult(s -> {
            Account acc = em.find(Account.class, accountId);
            acc.deposit(new BigDecimal("500.00"));
        });
        System.out.printf("[KẾT QUẢ] readOnly: balance trong DB vẫn = %s (không có UPDATE)%n", balanceInDb());
        assertThat(balanceInDb()).isEqualByComparingTo("1000.00");
        assertThat(sql.entityUpdates()).isZero();
    }

    @Test
    void detachedEntity_suaKhongAiLuu_phaiSaveMoiMerge() {
        // findById tự mở rồi đóng transaction riêng -> object trả về đã DETACHED
        Account detached = accounts.findById(accountId).orElseThrow();
        detached.deposit(new BigDecimal("200.00"));
        assertThat(balanceInDb()).as("detached: không còn persistence context nào theo dõi").isEqualByComparingTo("1000.00");

        // save() thấy id != null (entity "cũ") -> gọi em.merge(): load bản managed, chép state sang, trả về bản MỚI
        Account merged = accounts.save(detached);
        System.out.printf("[KẾT QUẢ] sau merge: balance DB = %s, merged == detached: %s%n",
                balanceInDb(), merged == detached);
        assertThat(balanceInDb()).isEqualByComparingTo("1200.00");
        assertThat(merged).isNotSameAs(detached); // bẫy kinh điển: phải dùng object merge trả về
    }

    @Test
    void bulkUpdate_boQuaPersistenceContext_entityDaLoadBiCu() {
        tx.executeWithoutResult(s -> orders.save(new TradeOrder("HPG", Side.BUY, 1000, new BigDecimal("27.50"))));

        tx.executeWithoutResult(s -> {
            TradeOrder loaded = orders.findAll().get(0);            // đang managed, status = NEW
            int updated = orders.bulkUpdateStatus(Status.NEW, Status.CANCELLED); // UPDATE thẳng xuống DB
            System.out.printf("[KẾT QUẢ] bulk update %d dòng; entity trong bộ nhớ vẫn thấy status = %s%n",
                    updated, loaded.getStatus());
            assertThat(loaded.getStatus()).isEqualTo(Status.NEW);  // dữ liệu "cũ"!

            em.refresh(loaded);                                     // đọc lại từ DB
            System.out.println("[KẾT QUẢ] sau em.refresh(): status = " + loaded.getStatus());
            assertThat(loaded.getStatus()).isEqualTo(Status.CANCELLED);
        });
    }
}
