package com.tutorial.advanced.kafka;

import com.tutorial.advanced.kafka.OffsetCommitSemanticsDemo.Mode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Xem 03-kafka-nang-cao-van-hanh.md, Phần 2, 3 (3.5), 5. */
class KafkaSemanticsTest {

    @Test
    void khongKey_partitionLag_daoThuTuSuKienCuaMotTaiKhoan() {
        assertThat(PartitionKeyOrderingDemo.sendAndConsume(false)).containsExactly(2, 6, 3, 7, 4, 8, 1, 5);
    }

    @Test
    void coKey_moiSuKienCungTaiKhoanVaoMotPartition_giuThuTu() {
        assertThat(PartitionKeyOrderingDemo.sendAndConsume(true)).containsExactly(1, 2, 3, 4, 5, 6, 7, 8);
    }

    @Test
    void tangPartitionKhiConLag_messageMoiXuLyTruocMessageCu() {
        assertThat(PartitionKeyOrderingDemo.repartitionWhileLagging()).containsExactly(6, 7, 8, 1, 2, 3, 4, 5);
    }

    @Test
    void tang12Len24_chiKhoangMotNuaKeyDoiPartition() {
        assertThat(PartitionKeyOrderingDemo.percentKeysMoved(12, 24, 10_000)).isBetween(40.0, 60.0);
    }

    @Test
    void commitTruocXuLy_crash_matMessage() {
        int[] applied = OffsetCommitSemanticsDemo.run(Mode.COMMIT_BEFORE, 5);
        assertThat(applied[5]).isZero();
    }

    @Test
    void commitSauXuLy_crash_xuLyTrung() {
        int[] applied = OffsetCommitSemanticsDemo.run(Mode.COMMIT_AFTER, 5);
        assertThat(applied[5]).isEqualTo(2);
    }

    @Test
    void commitSau_consumerIdempotent_moiMessageApDungDungMotLan() {
        assertThat(OffsetCommitSemanticsDemo.run(Mode.COMMIT_AFTER_IDEMPOTENT, 5)).containsOnly(1);
    }

    @Test
    void rebalanceGiuaBatch_consumerMoiDocLaiTuOffsetDaCommit_trungBaMessage() {
        int[] applied = OffsetCommitSemanticsDemo.rebalanceMidBatch(5);
        assertThat(applied).containsExactly(1, 1, 1, 1, 1, 2, 2, 2, 1, 1);
    }
}
