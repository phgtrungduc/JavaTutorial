package com.tutorial.advanced.idempotency;

import com.tutorial.advanced.idempotency.IdempotencyKeyStoreDemo.IdempotentOrderApi;
import com.tutorial.advanced.idempotency.IdempotencyKeyStoreDemo.RetryableBeforeSideEffect;
import com.tutorial.advanced.idempotency.RetryBackoffJitterDemo.RetryBudget;
import com.tutorial.advanced.idempotency.RetryBackoffJitterDemo.Strategy;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Xem 01-idempotency-va-retry-an-toan.md, Phần 2, 3, 8, 9. */
class IdempotencyAndRetryTest {

    @Test
    void retryCungKeyCungPayload_traLaiKetQuaCu_khongDatLenhLanHai() {
        IdempotentOrderApi api = new IdempotentOrderApi();
        var first = api.handle("K1", "BUY VNM 100", api.exchange());
        var replay = api.handle("K1", "BUY VNM 100", api.exchange());
        assertThat(first.body()).isEqualTo("ORD-1");
        assertThat(replay.httpStatus()).isEqualTo(200);
        assertThat(replay.body()).startsWith("ORD-1");
        assertThat(api.ordersSentToExchange.get()).isEqualTo(1);
    }

    @Test
    void cungKeyKhacPayload_tra422() {
        IdempotentOrderApi api = new IdempotentOrderApi();
        api.handle("K1", "BUY VNM 100", api.exchange());
        assertThat(api.handle("K1", "SELL VNM 100", api.exchange()).httpStatus()).isEqualTo(422);
    }

    @Test
    void loiTruocSideEffect_nhaKey_retryCungKeyThanhCong() {
        IdempotentOrderApi api = new IdempotentOrderApi();
        var fail = api.handle("K3", "BUY HPG 500", () -> { throw new RetryableBeforeSideEffect("503"); });
        var retry = api.handle("K3", "BUY HPG 500", api.exchange());
        assertThat(fail.httpStatus()).isEqualTo(503);
        assertThat(retry.httpStatus()).isEqualTo(200);
    }

    @Test
    void checkThenAct_haiRequestDongThoi_datTrungHaiLenh() throws Exception {
        assertThat(IdempotencyKeyStoreDemo.raceTwoRequests(false)).isEqualTo(2);
    }

    @Test
    void putIfAbsent_haiRequestDongThoi_chiMotLenh() throws Exception {
        assertThat(IdempotencyKeyStoreDemo.raceTwoRequests(true)).isEqualTo(1);
    }

    @Test
    void khongJitter_tatCaClientRetryCungMotThoiDiem() {
        assertThat(RetryBackoffJitterDemo.peakBucket(Strategy.NO_JITTER, 1000, 1)).isEqualTo(1000);
    }

    @Test
    void fullJitter_raiDeuDinhSongNhoHonNhieu() {
        assertThat(RetryBackoffJitterDemo.peakBucket(Strategy.FULL_JITTER, 1000, 1)).isLessThan(100);
        assertThat(RetryBackoffJitterDemo.peakBucket(Strategy.DECORRELATED, 1000, 1)).isLessThan(150);
    }

    @Test
    void retryBudget_khiDependencySap_taiTangToiDaKhoang10PhanTram() {
        long fixed = RetryBackoffJitterDemo.callsWithFixedRetry(1000, 4);
        long budget = RetryBackoffJitterDemo.callsWithBudget(1000, 4, new RetryBudget());
        assertThat(fixed).isEqualTo(4000);
        assertThat(budget).isEqualTo(1100);   // 1000 lần đầu + 100 token sẵn có
    }
}
