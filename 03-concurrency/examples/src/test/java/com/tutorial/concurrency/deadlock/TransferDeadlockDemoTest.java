package com.tutorial.concurrency.deadlock;

import com.tutorial.concurrency.deadlock.TransferDeadlockDemo.Account;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/** Hai cách sửa deadlock: chuyển tiền hai chiều đồng thời phải xong trong thời hạn và bảo toàn tổng tiền. */
class TransferDeadlockDemoTest {

    interface Transfer { void run(Account from, Account to) throws InterruptedException; }

    private void runBothDirections(Transfer transfer) throws InterruptedException {
        Account a = new Account(1, 100_000), b = new Account(2, 100_000);
        Thread t1 = new Thread(() -> loop(() -> transfer.run(a, b)));
        Thread t2 = new Thread(() -> loop(() -> transfer.run(b, a)));
        t1.start(); t2.start();
        t1.join(); t2.join();
        assertThat(a.balance() + b.balance()).isEqualTo(200_000);
    }

    interface Step { void run() throws InterruptedException; }

    private static void loop(Step step) {
        try {
            for (int i = 0; i < 50_000; i++) step.run();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void thuTuKhoaTheoId_khongDeadlock() {
        assertTimeoutPreemptively(Duration.ofSeconds(20),
                () -> runBothDirections((from, to) -> TransferDeadlockDemo.transferOrdered(from, to, 1)));
    }

    @Test
    void tryLockCoTimeout_khongDeadlock() {
        assertTimeoutPreemptively(Duration.ofSeconds(20),
                () -> runBothDirections((from, to) -> TransferDeadlockDemo.transferWithTryLock(from, to, 1)));
    }
}
