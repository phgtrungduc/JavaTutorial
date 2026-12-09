package com.tutorial.advanced.workqueue;

import com.tutorial.advanced.workqueue.HeadOfLineBlockingDemo.LaneExecutor;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Xem 04-work-queue-va-head-of-line-blocking.md, Phần 2, 3. Tác vụ "chậm" bị chặn bằng latch (không sleep)
 * nên test tất định: khi nó còn đang chặn, ta kiểm tra tác vụ nào xong được, tác vụ nào không.
 */
class HeadOfLineBlockingTest {

    private static String keyOnDifferentLane(LaneExecutor ex, String slowKey) {
        for (int i = 0; ; i++) {
            String k = "058C" + i;
            if (ex.laneOf(k) != ex.laneOf(slowKey)) return k;
        }
    }

    private static String keyOnSameLane(LaneExecutor ex, String slowKey) {
        for (int i = 0; ; i++) {
            String k = "058C" + i;
            if (!k.equals(slowKey) && ex.laneOf(k) == ex.laneOf(slowKey)) return k;
        }
    }

    @Test
    void motQueue_tacVuChamChanTatCaTacVuNhanhPhiaSau() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        try (LaneExecutor ex = new LaneExecutor(1, 0)) {
            ex.submit("SLOW", () -> await(release));
            CompletableFuture<Void> fast = ex.submit("058C000001", () -> {});
            Thread.sleep(200);
            assertThat(fast).isNotDone();                  // không thể xong khi tác vụ đầu queue còn chặn
            release.countDown();
            fast.get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void laneTheoKey_keyKhacLaneXongNgay_keyChungLaneVanBiChan() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        try (LaneExecutor ex = new LaneExecutor(8, 0)) {
            ex.submit("SLOW", () -> await(release));
            CompletableFuture<Void> otherLane = ex.submit(keyOnDifferentLane(ex, "SLOW"), () -> {});
            CompletableFuture<Void> sameLane = ex.submit(keyOnSameLane(ex, "SLOW"), () -> {});
            otherLane.get(5, TimeUnit.SECONDS);            // xong trong khi key chậm vẫn đang chặn
            assertThat(sameLane).isNotDone();              // HOL thu hẹp chứ không biến mất
            release.countDown();
            sameLane.get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    void laneTheoKey_cungKey_giuDungThuTu() throws Exception {
        List<Integer> order = java.util.Collections.synchronizedList(new ArrayList<>());
        try (LaneExecutor ex = new LaneExecutor(8, 0)) {
            List<CompletableFuture<Void>> fs = new ArrayList<>();
            for (int i = 1; i <= 100; i++) { int seq = i; fs.add(ex.submit("058C000001", () -> order.add(seq))); }
            CompletableFuture.allOf(fs.toArray(CompletableFuture[]::new)).get(5, TimeUnit.SECONDS);
        }
        assertThat(order).isSorted().hasSize(100);
    }

    @Test
    void timeoutTrenLane_tacVuChamBiHuy_laneDuocGiaiPhong() throws Exception {
        CountDownLatch never = new CountDownLatch(1);
        try (LaneExecutor ex = new LaneExecutor(1, 50)) {
            ex.submit("SLOW", () -> await(never));        // không bao giờ được thả
            ex.submit("058C000001", () -> {}).get(5, TimeUnit.SECONDS);   // vẫn xong nhờ timeout 50ms
        }
    }

    private static void await(CountDownLatch l) {
        try { l.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
