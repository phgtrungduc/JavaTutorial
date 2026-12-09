package com.tutorial.advanced.outbox;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * LỖ HỔNG THỨ TỰ COMMIT: relay đọc {@code id > lastId} làm MẤT event vĩnh viễn.
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/02-outbox-inbox-cdc-nang-cao.md}, Phần 2,
 * mục 2.4 "Lỗ hổng thứ tự commit: vì sao id > lastId làm mất event" (và cách 1: cờ trạng thái).
 *
 * <p>Điểm mấu chốt: id tự tăng được cấp lúc INSERT, không phải lúc COMMIT. Demo dùng H2 thật với
 * HAI connection (= hai transaction song song): H2 chạy MVCC, mức cô lập mặc định READ COMMITTED,
 * nên relay KHÔNG thấy dòng chưa commit và cũng KHÔNG bị chặn khi SELECT — đúng như PostgreSQL.
 *
 * <pre>
 * t1  T1: INSERT outbox → id=1 (chưa commit, vd đang làm thêm việc / GC pause)
 * t2  T2: INSERT outbox → id=2; COMMIT
 * t3  Relay: SELECT id > 0 → chỉ thấy 2; gửi 2; lastId = 2
 * t4  T1: COMMIT
 * t5  Relay: SELECT id > 2 → rỗng ⇒ event id=1 không bao giờ được gửi
 * </pre>
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.outbox.OutboxWatermarkGapDemo} (cần H2 trên classpath, nên không chạy
 * được bằng {@code java X.java} trơn).
 *
 * <p><b>Kết quả mong đợi:</b> relay watermark gửi [2] → mất event 1. Relay dùng cờ {@code sent_at IS NULL}
 * gửi [2] rồi lượt sau gửi [1] → đủ cả hai (thứ tự giữa các aggregate khác nhau không được giữ, chấp nhận được).
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Cho T1 commit TRƯỚC lượt poll đầu tiên (chuyển {@code t1.commit()} lên trên): không mất gì. Đó là lý do
 *       lỗi này không bao giờ thấy trên máy dev — cần hai transaction chồng lấn.</li>
 *   <li>Đổi {@code relay.setTransactionIsolation(...)} thành {@code TRANSACTION_READ_UNCOMMITTED}: relay thấy cả
 *       dòng 1 chưa commit — tệ hơn: có thể gửi event của transaction sau đó bị rollback.</li>
 * </ol>
 */
public class OutboxWatermarkGapDemo {

    static Connection open(String url) throws SQLException {
        Connection c = DriverManager.getConnection(url, "sa", "");
        c.setAutoCommit(false);
        return c;
    }

    static List<Long> pollWatermark(Connection relay, long lastId) throws SQLException {
        List<Long> ids = new ArrayList<>();
        try (ResultSet rs = relay.createStatement().executeQuery(
                "SELECT id FROM outbox WHERE id > " + lastId + " ORDER BY id")) {
            while (rs.next()) ids.add(rs.getLong(1));
        }
        relay.commit();
        return ids;
    }

    static List<Long> pollUnsent(Connection relay) throws SQLException {
        List<Long> ids = new ArrayList<>();
        try (ResultSet rs = relay.createStatement().executeQuery(
                "SELECT id FROM outbox WHERE sent_at IS NULL ORDER BY id")) {
            while (rs.next()) ids.add(rs.getLong(1));
        }
        for (Long id : ids) relay.createStatement().executeUpdate(
                "UPDATE outbox SET sent_at = CURRENT_TIMESTAMP WHERE id = " + id);   // "publish" xong mới đánh dấu
        relay.commit();
        return ids;
    }

    /** Chạy kịch bản; trả danh sách id relay đã gửi được, theo thứ tự. */
    static List<Long> run(boolean useSentFlag) throws SQLException {
        String url = "jdbc:h2:mem:gap_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        List<Long> published = new ArrayList<>();
        try (Connection t1 = open(url); Connection t2 = open(url); Connection relay = open(url)) {
            try (Statement s = t1.createStatement()) {
                s.execute("CREATE TABLE outbox(id BIGINT AUTO_INCREMENT PRIMARY KEY, payload VARCHAR(100), sent_at TIMESTAMP)");
                t1.commit();
            }
            relay.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            t1.createStatement().executeUpdate("INSERT INTO outbox(payload) VALUES ('OrderPlaced ACC-1')");  // id=1, chưa commit
            t2.createStatement().executeUpdate("INSERT INTO outbox(payload) VALUES ('OrderPlaced ACC-2')");  // id=2
            t2.commit();

            long lastId = 0;
            List<Long> batch = useSentFlag ? pollUnsent(relay) : pollWatermark(relay, lastId);
            published.addAll(batch);
            if (!batch.isEmpty()) lastId = batch.get(batch.size() - 1);

            t1.commit();                                                     // T1 commit muộn

            published.addAll(useSentFlag ? pollUnsent(relay) : pollWatermark(relay, lastId));
        }
        return published;
    }

    public static void main(String[] args) throws Exception {
        List<Long> watermark = run(false);
        System.out.println("[KẾT QUẢ] Relay 'id > lastId'      gửi " + watermark + " -> MẤT event id=1 vĩnh viễn");
        List<Long> flag = run(true);
        System.out.println("[KẾT QUẢ] Relay 'sent_at IS NULL'  gửi " + flag + " -> đủ cả hai (1 đến muộn một lượt poll)");
    }
}
