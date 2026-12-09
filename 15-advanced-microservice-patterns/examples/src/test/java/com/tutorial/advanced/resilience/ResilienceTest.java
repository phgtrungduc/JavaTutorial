package com.tutorial.advanced.resilience;

import com.tutorial.advanced.resilience.TokenBucketRateLimiterDemo.ManualClock;
import com.tutorial.advanced.resilience.TokenBucketRateLimiterDemo.PerAccountLimiter;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Xem 06-resilience-va-chiu-tai.md, Phần 1, 2 (2.4), 5 (5.3, 5.5), 6 (6.3). Tất cả mô phỏng thời gian ảo. */
class ResilienceTest {

    @Test
    void queueVoHan_quaTai_phanLonLaCongCoc() {
        var r = LoadSheddingDemo.simulate(0);
        assertThat(r.rejected()).isZero();
        assertThat(r.wasted()).isGreaterThan(r.goodput());
        assertThat(r.p99LatencyMs()).isGreaterThan(LoadSheddingDemo.CLIENT_TIMEOUT_MS);
    }

    @Test
    void gioiHanSoRequestTrongHeThong_tuChoiSom_khongCoCongCoc() {
        var bounded = LoadSheddingDemo.simulate(8);
        var unbounded = LoadSheddingDemo.simulate(0);
        assertThat(bounded.wasted()).isZero();
        assertThat(bounded.p99LatencyMs()).isLessThanOrEqualTo(100);
        assertThat(bounded.goodput()).isGreaterThan(unbounded.goodput() * 3);
    }

    @Test
    void tokenBucket_choBurstBangCapacity_roiNapTheoToc() {
        ManualClock clock = new ManualClock();
        PerAccountLimiter l = new PerAccountLimiter(10, 5, clock);
        assertThat(TokenBucketRateLimiterDemo.countAllowed(l, "A", 15)).isEqualTo(10);
        clock.advanceMillis(1_000);
        assertThat(TokenBucketRateLimiterDemo.countAllowed(l, "A", 15)).isEqualTo(5);
    }

    @Test
    void tokenBucketTheoTaiKhoan_khachOnAoKhongAnhHuongKhachKhac() {
        PerAccountLimiter l = new PerAccountLimiter(10, 5, new ManualClock());
        TokenBucketRateLimiterDemo.countAllowed(l, "BOT", 100);
        assertThat(l.allow("NORMAL")).isTrue();
    }

    @Test
    void khongTruyenDeadline_tangTrongRetryQuaTimeoutTangNgoai_dotCongCoc() {
        var o = TimeoutBudgetDemo.orderServiceCall(false);
        assertThat(o.wastedMs()).isEqualTo(3_000);
        assertThat(o.callsStartedAfterDeadline()).isEqualTo(1);
    }

    @Test
    void truyenDeadline_dungKhiHetNganSach_khongCongCoc() {
        var o = TimeoutBudgetDemo.orderServiceCall(true);
        assertThat(o.wastedMs()).isZero();
        assertThat(o.callsStarted()).isEqualTo(2);
        assertThat(TimeoutBudgetDemo.pretradeHandle(3_100, 3_000)).startsWith("REJECT_NGAY");
    }

    @Test
    void aimd_bamTheoNangLucThatKhiNangLucThayDoi() {
        List<Integer> trace = AdaptiveConcurrencyDemo.run(180);
        assertThat(trace.subList(30, 60)).allMatch(l -> l <= 41);           // không bao giờ vượt xa năng lực 40
        assertThat(trace.subList(62, 120)).allMatch(l -> l <= 16);          // 2 vòng sau khi năng lực tụt còn 15
        assertThat(trace.subList(150, 180)).anyMatch(l -> l >= 28);         // tự leo lên khi hồi về 30
    }
}
