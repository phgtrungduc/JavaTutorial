package com.tutorial.concurrency.race;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Bốn cách sửa race condition phải cho kết quả CHÍNH XÁC. Bản không đồng bộ không được assert "luôn sai"
 * vì race mang tính xác suất — chỉ assert nó không bao giờ VƯỢT giá trị đúng (mất cập nhật chỉ làm nhỏ đi).
 */
class RaceConditionDemoTest {

    static final int THREADS = 4, N = 200_000;
    static final long EXPECTED = (long) THREADS * N;

    @Test
    void synchronized_dungTuyetDoi() throws InterruptedException {
        assertThat(RaceConditionDemo.runConcurrently(new RaceConditionDemo.SyncCounter(), THREADS, N)).isEqualTo(EXPECTED);
    }

    @Test
    void reentrantLock_dungTuyetDoi() throws InterruptedException {
        assertThat(RaceConditionDemo.runConcurrently(new RaceConditionDemo.LockCounter(), THREADS, N)).isEqualTo(EXPECTED);
    }

    @Test
    void atomicLong_dungTuyetDoi() throws InterruptedException {
        assertThat(RaceConditionDemo.runConcurrently(new RaceConditionDemo.AtomicCounter(), THREADS, N)).isEqualTo(EXPECTED);
    }

    @Test
    void longAdder_dungTuyetDoi() throws InterruptedException {
        assertThat(RaceConditionDemo.runConcurrently(new RaceConditionDemo.AdderCounter(), THREADS, N)).isEqualTo(EXPECTED);
    }

    @Test
    void khongDongBo_chiCoTheMatCapNhat_khongBaoGioThua() throws InterruptedException {
        long actual = RaceConditionDemo.runConcurrently(new RaceConditionDemo.UnsafeCounter(), THREADS, N);
        assertThat(actual).isLessThanOrEqualTo(EXPECTED);
        System.out.printf("Bản không đồng bộ lần này: %,d / %,d%n", actual, EXPECTED);
    }
}
