package com.tutorial.dataaccess;

import com.tutorial.dataaccess.domain.Account;
import com.tutorial.dataaccess.domain.CashWallet;
import com.tutorial.dataaccess.repository.AccountRepository;
import com.tutorial.dataaccess.repository.CashWalletRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Lost update và optimistic locking bằng {@code @Version}. Xem 07-data-access/01-jpa-hibernate.md, Phần 10.1–10.2.
 *
 * <p>Tái hiện đúng dòng thời gian trong tài liệu, số dư 1.000:
 * <pre>
 *   t1  A đọc balance = 1000          t2  B đọc balance = 1000
 *   t3  A ghi 1000 + 500 = 1500       t4  B ghi 1000 - 200 = 800   ← ghi đè!
 * </pre>
 * Mỗi lần "đọc" là một transaction riêng (giống hai request HTTP: mở form rồi bấm lưu), nên object A/B cầm
 * trong tay là detached. Làm tuần tự cho kết quả chắc chắn, không phụ thuộc may rủi như dùng thread.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 07-data-access/examples/pom.xml test -Dtest=OptimisticLockingTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>{@code CashWallet} (không @Version): số dư cuối = 800, khoản nạp 500 biến mất không một lời báo lỗi.</li>
 *   <li>{@code Account} (có @Version): lần ghi của B ném {@code ObjectOptimisticLockingFailureException}
 *       (Spring bọc {@code StaleObjectStateException}/{@code OptimisticLockException}); số dư giữ 1500, version = 1.</li>
 *   <li>Retry ĐÚNG cách (load lại từ đầu trong transaction mới rồi áp lại thao tác): 1300.</li>
 * </ul>
 * Nhìn log SQL: câu UPDATE của Account có {@code where id=? and version=?}.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Comment {@code @Version} trong {@code Account}: test thứ hai fail vì không còn exception và số dư thành 800.</li>
 *   <li>Trong {@code retry_...}, "retry" bằng cách save lại chính object {@code seenByB} cũ: vẫn nổ exception mãi –
 *       retry mà không load lại dữ liệu mới là vô nghĩa (cảnh báo ⚠️ trong Phần 10.2).</li>
 *   <li>Đổi thứ tự: cho B ghi trước A: lần này A là người nhận exception – "ai commit trước người đó thắng".</li>
 * </ol>
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class OptimisticLockingTest {

    @Autowired AccountRepository accounts;
    @Autowired CashWalletRepository wallets;
    @Autowired PlatformTransactionManager txManager;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from accounts");
        jdbc.update("delete from cash_wallets");
    }

    @Test
    void khongCoVersion_lostUpdate_mat500() {
        Long id = wallets.save(new CashWallet("Nguyen Van A", new BigDecimal("1000.00"))).getId();

        CashWallet seenByA = wallets.findById(id).orElseThrow(); // t1
        CashWallet seenByB = wallets.findById(id).orElseThrow(); // t2
        seenByA.deposit(new BigDecimal("500.00"));
        wallets.save(seenByA);                                   // t3: 1500
        seenByB.withdraw(new BigDecimal("200.00"));
        wallets.save(seenByB);                                   // t4: 800, ghi đè khoản nạp của A

        BigDecimal finalBalance = wallets.findById(id).orElseThrow().getBalance();
        System.out.println("[KẾT QUẢ] Không @Version: số dư cuối = " + finalBalance + " (đúng ra phải 1300) -> LOST UPDATE");
        assertThat(finalBalance).isEqualByComparingTo("800.00");
    }

    @Test
    void coVersion_giaoDichGhiSau_biOptimisticLockException() {
        Long id = accounts.save(new Account("ACC-OPT", new BigDecimal("1000.00"))).getId();

        Account seenByA = accounts.findById(id).orElseThrow(); // version = 0
        Account seenByB = accounts.findById(id).orElseThrow(); // version = 0
        seenByA.deposit(new BigDecimal("500.00"));
        accounts.save(seenByA);                                // UPDATE ... where id=? and version=0 -> version 1

        seenByB.withdraw(new BigDecimal("200.00"));
        assertThatThrownBy(() -> accounts.save(seenByB))       // B vẫn cầm version 0 -> bị từ chối
                .isInstanceOf(ObjectOptimisticLockingFailureException.class)
                .satisfies(e -> System.out.println("[KẾT QUẢ] B bị từ chối: " + e.getClass().getSimpleName()));

        Account inDb = accounts.findById(id).orElseThrow();
        System.out.println("[KẾT QUẢ] Có @Version: " + inDb + " -> khoản nạp của A được bảo toàn");
        assertThat(inDb.getBalance()).isEqualByComparingTo("1500.00");
        assertThat(inDb.getVersion()).isEqualTo(1L);
    }

    @Test
    void retry_phaiLoadLaiToanBoTransaction_moiDung() {
        Long id = accounts.save(new Account("ACC-RETRY", new BigDecimal("1000.00"))).getId();
        Account seenByA = accounts.findById(id).orElseThrow();
        Account seenByB = accounts.findById(id).orElseThrow();
        seenByA.deposit(new BigDecimal("500.00"));
        accounts.save(seenByA);
        seenByB.withdraw(new BigDecimal("200.00"));

        TransactionTemplate tx = new TransactionTemplate(txManager);
        int attempts = 0;
        while (true) {
            attempts++;
            try {
                if (attempts == 1) {
                    accounts.save(seenByB);                    // lần 1: dữ liệu cũ -> conflict
                } else {
                    tx.executeWithoutResult(s ->               // lần 2: transaction MỚI, đọc bản mới nhất
                            accounts.findById(id).orElseThrow().withdraw(new BigDecimal("200.00")));
                }
                break;
            } catch (ObjectOptimisticLockingFailureException e) {
                System.out.println("[INFO] lần " + attempts + " xung đột version, thử lại từ đầu...");
                if (attempts >= 3) throw e;
            }
        }
        BigDecimal finalBalance = accounts.findById(id).orElseThrow().getBalance();
        System.out.println("[KẾT QUẢ] Sau " + attempts + " lần thử: số dư = " + finalBalance + " (1000 + 500 - 200)");
        assertThat(finalBalance).isEqualByComparingTo("1300.00");
        assertThat(attempts).isEqualTo(2);
    }
}
