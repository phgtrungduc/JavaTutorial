package com.tutorial.advanced.lease;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Xem 05-dong-thoi-phan-tan-partitioning-lease.md, Phần 2, 4, 5. */
class LeaseAndPartitioningTest {

    @Test
    void gcPauseDaiHonTtl_khongFencing_zombieGhiDeDuLieuChuMoi() {
        var db = LeaseFencingDemo.run(false, 20);
        assertThat(db.value).isEqualTo(100);          // giá trị của P1 (zombie) thắng — SAI
    }

    @Test
    void gcPauseDaiHonTtl_coFencing_storageTuChoiTokenCu() {
        var db = LeaseFencingDemo.run(true, 20);
        assertThat(db.value).isEqualTo(200);
        assertThat(db.log).anyMatch(l -> l.startsWith("TỪ CHỐI P1"));
    }

    @Test
    void gcPauseNganHonTtl_khongCoChuMoi_khongXungDot() {
        var db = LeaseFencingDemo.run(false, 10);
        assertThat(db.log).containsExactly("P1 ghi 100 (token 33)");
    }

    @Test
    void modulo_tang4Len5_khoang80PhanTramKeyDiChuyen() {
        assertThat(ConsistentHashingDemo.movedPercentModulo(4, 5, 20_000)).isBetween(75.0, 85.0);
    }

    @Test
    void consistentHashing_tang4Len5_khoang20PhanTramKeyDiChuyen() {
        assertThat(ConsistentHashingDemo.movedPercentRing(4, 5, 20_000, 200)).isBetween(12.0, 28.0);
    }

    @Test
    void virtualNode_lamTaiDeuHon() {
        assertThat(ConsistentHashingDemo.imbalance(4, 20_000, 200))
                .isLessThan(ConsistentHashingDemo.imbalance(4, 20_000, 1));
    }

    @Test
    void mathAbs_MinValue_vanAm_floorModThiKhong() {
        int h = "polygenelubricants".hashCode();
        assertThat(h).isEqualTo(Integer.MIN_VALUE);
        assertThat(Math.abs(h)).isNegative();
        assertThat(Math.floorMod(h, 3)).isBetween(0, 2);
    }
}
