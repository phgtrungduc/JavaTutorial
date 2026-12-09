package com.tutorial.design.systemdesign;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/** Đồng hồ giả: test chạy tức thì và tất định, không cần Thread.sleep. */
class TokenBucketRateLimiterTest {

    private final AtomicLong now = new AtomicLong(0);
    private final TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(5, 2, now::get);

    private void advanceMillis(long ms) { now.addAndGet(ms * 1_000_000); }

    @Test
    void burstToiDaBangCapacity() {
        int ok = 0;
        for (int i = 0; i < 8; i++) if (limiter.tryAcquire()) ok++;
        assertThat(ok).isEqualTo(5);
    }

    @Test
    void napLaiTheoThoiGian() {
        for (int i = 0; i < 5; i++) limiter.tryAcquire();
        assertThat(limiter.tryAcquire()).isFalse();
        assertThat(limiter.millisUntilNextToken()).isEqualTo(500);   // 2 token/giây → 500 ms/token
        advanceMillis(500);
        assertThat(limiter.tryAcquire()).isTrue();
        assertThat(limiter.tryAcquire()).isFalse();
    }

    @Test
    void deLauKhongTichVuotCapacity() {
        advanceMillis(60_000);
        int ok = 0;
        for (int i = 0; i < 100; i++) if (limiter.tryAcquire()) ok++;
        assertThat(ok).isEqualTo(5);
    }
}
