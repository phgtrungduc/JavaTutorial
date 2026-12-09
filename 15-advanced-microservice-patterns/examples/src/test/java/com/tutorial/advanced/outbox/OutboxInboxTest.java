package com.tutorial.advanced.outbox;

import com.tutorial.advanced.outbox.OutboxRelayDemo.Db;
import com.tutorial.advanced.outbox.OutboxRelayDemo.Message;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Xem 02-outbox-inbox-cdc-nang-cao.md, Phần 1, 2 (2.4), 4. Chạy trên H2 in-memory thật. */
class OutboxInboxTest {

    @Test
    void dualWrite_crashSauCommitDb_coLenhMaKhongCoEvent() throws Exception {
        try (Db db = new Db()) {
            List<Message> broker = new ArrayList<>();
            OutboxRelayDemo.dualWrite(db, broker, "ORD-1", true);
            assertThat(db.count("SELECT COUNT(*) FROM orders")).isEqualTo(1);
            assertThat(broker).isEmpty();
        }
    }

    @Test
    void outbox_crashTruocCommit_matCaLenhLanEvent_nhatQuan() throws Exception {
        try (Db db = new Db()) {
            OutboxRelayDemo.placeWithOutbox(db, "ORD-2", true);
            assertThat(db.count("SELECT COUNT(*) FROM orders")).isZero();
            assertThat(db.count("SELECT COUNT(*) FROM outbox")).isZero();
        }
    }

    @Test
    void relayCrashSauPublish_guiLaiLanNua_brokerCoBanTrung() throws Exception {
        try (Db db = new Db()) {
            List<Message> broker = new ArrayList<>();
            OutboxRelayDemo.placeWithOutbox(db, "ORD-3", false);
            OutboxRelayDemo.relayOnce(db, broker, true);
            OutboxRelayDemo.relayOnce(db, broker, false);
            assertThat(broker).hasSize(2).extracting(Message::messageId).containsOnly("msg-ORD-3");
            assertThat(db.count("SELECT COUNT(*) FROM outbox WHERE sent_at IS NULL")).isZero();
        }
    }

    @Test
    void inbox_messageTrung_chiHoldTienMotLan() throws Exception {
        try (Db db = new Db()) {
            Message m = new Message("msg-ORD-3", "OrderPlaced ORD-3");
            assertThat(OutboxRelayDemo.consumeWithInbox(db, m)).isTrue();
            assertThat(OutboxRelayDemo.consumeWithInbox(db, m)).isFalse();
            assertThat(db.count("SELECT COUNT(*) FROM holds")).isEqualTo(1);
        }
    }

    @Test
    void relayWatermark_transactionCommitMuon_matEventVinhVien() throws Exception {
        assertThat(OutboxWatermarkGapDemo.run(false)).containsExactly(2L);
    }

    @Test
    void relayCoSentAt_transactionCommitMuon_vanGuiDu() throws Exception {
        assertThat(OutboxWatermarkGapDemo.run(true)).containsExactly(2L, 1L);
    }
}
