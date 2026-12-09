package com.tutorial.dataaccess;

import com.tutorial.dataaccess.domain.Account;
import com.tutorial.dataaccess.repository.AccountRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pessimistic locking: {@code SELECT ... FOR UPDATE}. Xem 07-data-access/01-jpa-hibernate.md, Phần 10.3–10.4.
 *
 * <p>Hai thread = hai transaction thật sự chạy song song trên cùng tài khoản số dư 1.000:
 * <ul>
 *   <li>Thread A: khoá row bằng {@code findForUpdate}, cố tình "xử lý chậm" 600 ms, nạp 500, commit.</li>
 *   <li>Thread B: bắt đầu SAU khi A đã khoá; gọi {@code findForUpdate} và BỊ CHẶN tới khi A commit;
 *       lúc được chạy tiếp, B đọc được số dư mới nhất 1.500 rồi rút 200.</li>
 * </ul>
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 07-data-access/examples/pom.xml test -Dtest=PessimisticLockingTest}
 *
 * <p><b>Kết quả mong đợi:</b> log có {@code ... for update}; B phải chờ khoảng 600 ms; số dư cuối 1.300 (đúng).
 * Thời gian chờ chính xác có thể khác một chút mỗi lần chạy.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi cả hai {@code findForUpdate} thành {@code findById}: B không phải chờ, đọc 1.000 cũ và commit TRƯỚC A.
 *       Vì Account có {@code @Version}, đến lượt A commit sẽ nổ {@code ObjectOptimisticLockingFailureException}
 *       (test fail ở {@code a.get()}) – optimistic "bắt" giúp. Comment thêm {@code @Version} thì A ghi đè lên
 *       kết quả của B: số dư cuối 1.500, khoản rút 200 biến mất (lost update).</li>
 *   <li>Tăng {@code Thread.sleep(600)} lên 3500: vượt lock timeout mặc định của H2 (khoảng 2 giây; hint 5 giây trong
 *       AccountRepository bị H2 bỏ qua – xem comment ở đó), B ném {@code PessimisticLockingFailureException}
 *       "Timeout trying to lock table" thay vì chờ mãi. Ngoài đời luôn cần lock timeout để không treo connection.</li>
 *   <li>Cho B khoá một tài khoản KHÁC: B không phải chờ – FOR UPDATE khoá theo row, không khoá cả bảng.</li>
 * </ol>
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PessimisticLockingTest {

    @Autowired AccountRepository accounts;
    @Autowired PlatformTransactionManager txManager;
    @Autowired JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.update("delete from accounts");
    }

    @Test
    void selectForUpdate_giaoDichSauPhaiCho_vaDocDuocSoDuMoiNhat() throws Exception {
        Long id = accounts.save(new Account("ACC-PES", new BigDecimal("1000.00"))).getId();
        TransactionTemplate tx = new TransactionTemplate(txManager);
        CountDownLatch aHoldsLock = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        Future<?> a = pool.submit(() -> tx.executeWithoutResult(s -> {
            Account acc = accounts.findForUpdate(id).orElseThrow();
            System.out.println("[A] đã khoá row, balance = " + acc.getBalance());
            aHoldsLock.countDown();
            sleep(600);                                  // giả lập xử lý lâu trong lúc giữ lock
            acc.deposit(new BigDecimal("500.00"));
            System.out.println("[A] nạp 500, commit -> nhả lock");
        }));

        aHoldsLock.await();
        long start = System.nanoTime();
        Future<Long> b = pool.submit(() -> tx.execute(s -> {
            System.out.println("[B] xin khoá cùng row...");
            Account acc = accounts.findForUpdate(id).orElseThrow(); // chặn ở đây tới khi A commit
            long waitedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            System.out.println("[B] có lock sau " + waitedMs + " ms, balance thấy được = " + acc.getBalance());
            acc.withdraw(new BigDecimal("200.00"));
            return waitedMs;
        }));

        a.get(10, TimeUnit.SECONDS);
        long waitedMs = b.get(10, TimeUnit.SECONDS);
        pool.shutdown();

        BigDecimal finalBalance = accounts.findById(id).orElseThrow().getBalance();
        System.out.printf("[KẾT QUẢ] B chờ %d ms; số dư cuối = %s (1000 + 500 - 200)%n", waitedMs, finalBalance);
        assertThat(finalBalance).isEqualByComparingTo("1300.00");
        assertThat(waitedMs).isGreaterThanOrEqualTo(300); // nới biên cho máy chậm/nhanh khác nhau
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
