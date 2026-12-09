package com.tutorial.advanced.outbox;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * DUAL-WRITE → OUTBOX → RELAY AT-LEAST-ONCE → INBOX khử trùng. Một chuỗi bốn cảnh trên H2 + JDBC thuần.
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/02-outbox-inbox-cdc-nang-cao.md}:
 * Phần 1 (1.3 bốn cách ngây thơ, dual-write), Phần 2 (polling publisher, 2.3/2.4 dùng cờ {@code sent_at}),
 * Phần 4 (4.3 inbox cùng DB với dữ liệu nghiệp vụ), Phần 6 (cặp outbox–inbox ở mỗi ranh giới).
 *
 * <p>Bối cảnh: ORS đặt lệnh rồi phải báo PreTrade để hold tiền. "Broker" là một {@code List} (giả lập Kafka).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.outbox.OutboxRelayDemo}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ol>
 *   <li>Dual-write: lệnh đã commit trong DB nhưng crash trước khi gửi Kafka ⇒ 1 lệnh, 0 event (PreTrade không hold tiền).</li>
 *   <li>Outbox: lệnh và event ghi chung một transaction ⇒ crash trước commit thì mất cả hai (nhất quán),
 *       commit xong thì relay chắc chắn gửi được.</li>
 *   <li>Relay crash SAU khi publish nhưng TRƯỚC khi đánh dấu sent_at ⇒ lần chạy lại gửi lần nữa: broker có 2 bản.
 *       Outbox chỉ cho at-least-once.</li>
 *   <li>Inbox: consumer INSERT message_id (khóa chính) và hold tiền trong CÙNG transaction ⇒ bản trùng bị khóa chính
 *       chặn, tiền chỉ bị hold một lần.</li>
 * </ol>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code consumeWithInbox}, commit việc INSERT inbox bằng một transaction RIÊNG trước khi hold tiền, rồi
 *       ném lỗi giữa hai bước: message bị đánh dấu "đã xử lý" mà tiền chưa hold — đó là lý do inbox phải chung tx.</li>
 *   <li>Đổi thứ tự trong {@code relayOnce}: đánh dấu sent_at rồi mới publish. Crash ở giữa ⇒ MẤT event
 *       (at-most-once). Đổi một rủi ro trùng lấy một rủi ro mất — tệ hơn.</li>
 * </ol>
 */
public class OutboxRelayDemo {

    record Message(String messageId, String payload) {}

    static final class Db implements AutoCloseable {
        final Connection c;
        Db() throws SQLException {
            c = DriverManager.getConnection("jdbc:h2:mem:outbox_" + UUID.randomUUID(), "sa", "");
            try (Statement s = c.createStatement()) {
                s.execute("CREATE TABLE orders(id VARCHAR(40) PRIMARY KEY, account VARCHAR(20))");
                s.execute("CREATE TABLE outbox(id BIGINT AUTO_INCREMENT PRIMARY KEY, message_id VARCHAR(40), payload VARCHAR(100), sent_at TIMESTAMP)");
                s.execute("CREATE TABLE inbox(message_id VARCHAR(40) PRIMARY KEY)");
                s.execute("CREATE TABLE holds(account VARCHAR(20), amount BIGINT)");
            }
            c.setAutoCommit(false);
        }
        long count(String sql) throws SQLException {
            try (ResultSet rs = c.createStatement().executeQuery(sql)) { rs.next(); return rs.getLong(1); }
        }
        void exec(String sql, Object... params) throws SQLException {
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                for (int i = 0; i < params.length; i++) ps.setObject(i + 1, params[i]);
                ps.executeUpdate();
            }
        }
        @Override public void close() throws SQLException { c.close(); }
    }

    /** Cảnh 1: ghi DB, commit, rồi mới gửi Kafka. crashBeforePublish mô phỏng process chết ở giữa. */
    static void dualWrite(Db db, List<Message> broker, String orderId, boolean crashBeforePublish) throws SQLException {
        db.exec("INSERT INTO orders VALUES (?, 'ACC-1')", orderId);
        db.c.commit();
        if (crashBeforePublish) return;                       // kill -9 ở đây: DB có lệnh, Kafka không có event
        broker.add(new Message(orderId, "OrderPlaced " + orderId));
    }

    /** Cảnh 2: lệnh + outbox trong MỘT transaction. */
    static void placeWithOutbox(Db db, String orderId, boolean crashBeforeCommit) throws SQLException {
        db.exec("INSERT INTO orders VALUES (?, 'ACC-1')", orderId);
        db.exec("INSERT INTO outbox(message_id, payload) VALUES (?, ?)", "msg-" + orderId, "OrderPlaced " + orderId);
        if (crashBeforeCommit) { db.c.rollback(); return; }   // chết trước commit ⇒ DB tự rollback cả hai
        db.c.commit();
    }

    /** Cảnh 3: relay poll các dòng chưa gửi. crashAfterPublish mô phỏng chết giữa publish và UPDATE sent_at. */
    static void relayOnce(Db db, List<Message> broker, boolean crashAfterPublish) throws SQLException {
        List<Message> pending = new ArrayList<>();
        try (ResultSet rs = db.c.createStatement().executeQuery(
                "SELECT message_id, payload FROM outbox WHERE sent_at IS NULL ORDER BY id")) {
            while (rs.next()) pending.add(new Message(rs.getString(1), rs.getString(2)));
        }
        for (Message m : pending) {
            broker.add(m);                                    // producer.send(...).get(): broker đã nhận
            if (crashAfterPublish) { db.c.rollback(); return; }
            db.exec("UPDATE outbox SET sent_at = CURRENT_TIMESTAMP WHERE message_id = ?", m.messageId());
        }
        db.c.commit();
    }

    /** Cảnh 4: consumer PreTrade với inbox. Trả true nếu thực sự xử lý, false nếu là bản trùng. */
    static boolean consumeWithInbox(Db db, Message m) throws SQLException {
        try {
            db.exec("INSERT INTO inbox VALUES (?)", m.messageId());          // khóa chính = chốt chặn trùng
            db.exec("INSERT INTO holds VALUES ('ACC-1', 6000000)");          // hiệu ứng nghiệp vụ, CÙNG transaction
            db.c.commit();
            return true;
        } catch (SQLIntegrityConstraintViolationException dup) {
            db.c.rollback();                                                 // đã xử lý rồi: bỏ qua, vẫn ack
            return false;
        }
    }

    public static void main(String[] args) throws Exception {
        try (Db db = new Db()) {
            List<Message> broker = new ArrayList<>();
            dualWrite(db, broker, "ORD-1", true);
            System.out.printf("[KẾT QUẢ] Dual-write + crash: orders=%d, event trên Kafka=%d -> PreTrade không biết lệnh này%n",
                    db.count("SELECT COUNT(*) FROM orders"), broker.size());
        }
        try (Db db = new Db()) {
            List<Message> broker = new ArrayList<>();
            placeWithOutbox(db, "ORD-2", true);
            System.out.printf("[KẾT QUẢ] Outbox + crash trước commit: orders=%d, outbox=%d -> nhất quán (không có gì)%n",
                    db.count("SELECT COUNT(*) FROM orders"), db.count("SELECT COUNT(*) FROM outbox"));
            placeWithOutbox(db, "ORD-3", false);
            relayOnce(db, broker, true);       // relay chết sau khi broker đã nhận
            relayOnce(db, broker, false);      // relay khởi động lại, gửi lại
            System.out.println("[KẾT QUẢ] Relay crash sau publish: broker nhận " + broker + " -> TRÙNG (at-least-once)");

            int processed = 0;
            for (Message m : broker) if (consumeWithInbox(db, m)) processed++;
            System.out.printf("[KẾT QUẢ] Inbox: nhận %d message, xử lý %d, số lần hold tiền=%d -> effectively-once%n",
                    broker.size(), processed, db.count("SELECT COUNT(*) FROM holds"));
        }
    }
}
