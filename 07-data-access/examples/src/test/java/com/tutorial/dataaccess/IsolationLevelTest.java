package com.tutorial.dataaccess;

import com.tutorial.dataaccess.domain.Account;
import com.tutorial.dataaccess.repository.AccountRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Isolation level: non-repeatable read ở READ COMMITTED, và REPEATABLE READ chặn nó thế nào.
 * Xem 07-data-access/02-spring-data-sql-database.md, Phần 12.2–12.4 (MVCC) và 12.6.
 *
 * <p>Hai test đầu dùng JDBC thuần (hai {@link Connection}) để thấy đúng hành vi của DATABASE, không bị JPA che.
 * Test thứ ba cho thấy chính JPA che: first-level cache khiến đọc lại cùng entity luôn ra giá trị cũ,
 * kể cả ở READ COMMITTED – một câu hỏi follow-up hay gặp.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 07-data-access/examples/pom.xml test -Dtest=IsolationLevelTest}
 *
 * <p><b>Kết quả mong đợi</b> (H2 2.x, engine MVStore dùng MVCC):
 * <ul>
 *   <li>READ COMMITTED: lần đọc 1 = 1000, transaction khác commit 2000, lần đọc 2 = 2000 → non-repeatable read.</li>
 *   <li>REPEATABLE READ: cả hai lần đọc đều 1000 – transaction đọc trên snapshot của nó.</li>
 *   <li>JPA ở READ COMMITTED, {@code em.find} lần 2: vẫn 1000 (lấy từ persistence context, không đi DB).</li>
 * </ul>
 * Mặc định từng DB khác nhau (PostgreSQL/Oracle/SQL Server: READ COMMITTED; MySQL InnoDB: REPEATABLE READ; H2: READ COMMITTED).
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi {@code TRANSACTION_REPEATABLE_READ} thành {@code TRANSACTION_SERIALIZABLE}: vẫn 1000/1000.</li>
 *   <li>Trong test JPA, thêm {@code em.refresh(acc)} trước lần đọc 2: ra 2000 – refresh ép đọc lại từ DB.</li>
 *   <li>Trong test JPA, thay lần đọc 2 bằng JPQL {@code select a.balance from Account a where a.id = :id}:
 *       ra 2000, vì projection scalar không lấy từ first-level cache.</li>
 * </ol>
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class IsolationLevelTest {

    @Autowired DataSource dataSource;
    @Autowired AccountRepository accounts;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager txManager;
    @PersistenceContext EntityManager em;

    Long id;

    @BeforeEach
    void seed() {
        id = accounts.save(new Account("ACC-ISO", new BigDecimal("1000.00"))).getId();
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from accounts");
    }

    @Test
    void readCommitted_nonRepeatableRead_docHaiLanRaHaiGiaTri() throws SQLException {
        BigDecimal[] reads = readTwiceWhileOtherTxCommits(Connection.TRANSACTION_READ_COMMITTED);
        System.out.printf("[KẾT QUẢ] READ COMMITTED: lần 1 = %s, lần 2 = %s -> non-repeatable read%n", reads[0], reads[1]);
        assertThat(reads[0]).isEqualByComparingTo("1000.00");
        assertThat(reads[1]).isEqualByComparingTo("2000.00");
    }

    @Test
    void repeatableRead_docHaiLanVanCungGiaTri() throws SQLException {
        BigDecimal[] reads = readTwiceWhileOtherTxCommits(Connection.TRANSACTION_REPEATABLE_READ);
        System.out.printf("[KẾT QUẢ] REPEATABLE READ: lần 1 = %s, lần 2 = %s -> đọc trên snapshot%n", reads[0], reads[1]);
        assertThat(reads[0]).isEqualByComparingTo("1000.00");
        assertThat(reads[1]).isEqualByComparingTo("1000.00");
    }

    @Test
    void jpaFirstLevelCache_cheMatThayDoi_duIsolationLaReadCommitted() {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED); // = @Transactional(isolation = ...)
        BigDecimal[] reads = tx.execute(s -> {
            BigDecimal first = em.find(Account.class, id).getBalance();
            commitNewBalanceFromAnotherConnection();
            BigDecimal second = em.find(Account.class, id).getBalance(); // lấy từ persistence context
            return new BigDecimal[]{first, second};
        });
        System.out.printf("[KẾT QUẢ] JPA + READ COMMITTED: lần 1 = %s, lần 2 = %s (DB đã là 2000!)%n", reads[0], reads[1]);
        assertThat(reads[1]).isEqualByComparingTo("1000.00");
    }

    private BigDecimal[] readTwiceWhileOtherTxCommits(int isolation) throws SQLException {
        try (Connection reader = dataSource.getConnection()) {
            reader.setAutoCommit(false);
            reader.setTransactionIsolation(isolation);
            BigDecimal first = readBalance(reader);
            commitNewBalanceFromAnotherConnection();
            BigDecimal second = readBalance(reader);
            reader.commit();
            return new BigDecimal[]{first, second};
        }
    }

    /** Một transaction khác (connection khác, auto-commit) đổi số dư thành 2000 và commit ngay. */
    private void commitNewBalanceFromAnotherConnection() {
        try (Connection writer = dataSource.getConnection();
             PreparedStatement ps = writer.prepareStatement("update accounts set balance = 2000 where id = ?")) {
            writer.setAutoCommit(true);
            ps.setLong(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private BigDecimal readBalance(Connection c) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("select balance from accounts where id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getBigDecimal(1);
            }
        }
    }
}
