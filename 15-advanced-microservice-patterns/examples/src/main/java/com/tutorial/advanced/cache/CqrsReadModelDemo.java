package com.tutorial.advanced.cache;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * CQRS MỨC NHẸ: read model dựng từ event stream; projector theo version chống event trùng / đến muộn;
 * read-your-writes bằng version token.
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/07-du-lieu-phan-tan-cache-cqrs.md}:
 * Phần 1 (1.4 read model dựng từ event stream), Phần 2 (2.3 mất thứ tự, 2.5 "Event mang trạng thái đầy đủ"),
 * Phần 3 (3.4 read-your-writes, cách 3: version token). Liên hệ dự án: coregw-datafeed dựng MongoDB/Redis từ
 * {@code order-report-stream} ({@code 14-du-an-oms/00-trinh-bay-du-an.md} mục 5.10, Q12).
 *
 * <p>Lệnh ORD-1 đi qua: v1 NEW → v2 PARTIALLY_FILLED (khớp 100) → v3 FILLED (khớp thêm 200). Stream giao lại theo thứ tự
 * xấu: [v1, v3, v3 (trùng), v2 (đến muộn)] — điều xảy ra khi re-publish không có key hoặc retry.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.cache.CqrsReadModelDemo} hoặc {@code java .../CqrsReadModelDemo.java}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>Projector ngây thơ (áp dụng mọi event, cộng dồn {@code filledQty += lastQty}): status PARTIALLY_FILLED (sai, v2 đến
 *       muộn đè v3) và filledQty = 500 (sai, v3 trùng bị cộng hai lần).</li>
 *   <li>Projector theo version + event mang trạng thái đầy đủ: FILLED, filledQty = 300, bỏ qua 2 event.</li>
 *   <li>Read-your-writes: client vừa đặt lệnh (nhận version 1) đọc ngay khi read model chưa bắt kịp ⇒ query mang
 *       {@code minVersion=1} được fallback sang write side thay vì trả "không tìm thấy lệnh".</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code VersionedProjector}, đổi {@code e.version() <= cur.version()} thành {@code <}: event trùng được áp dụng lại (vô hại vì
 *       mang full state, nhưng sẽ đếm sai nếu projector còn có side effect như gửi notification).</li>
 *   <li>Giao stream đúng thứ tự [v1, v2, v3]: projector ngây thơ cũng cho kết quả đúng — bug chỉ lộ khi có trùng/đảo.</li>
 * </ol>
 */
public class CqrsReadModelDemo {

    /** Event mang TRẠNG THÁI ĐẦY ĐỦ (status, filledQty) + lastQty để minh họa kiểu cộng dồn sai. */
    record OrderEvent(String orderId, long version, String status, long filledQty, long lastQty) {}

    record OrderView(String orderId, long version, String status, long filledQty) {}

    static final class NaiveProjector {
        final Map<String, OrderView> views = new HashMap<>();
        void apply(OrderEvent e) {
            OrderView cur = views.get(e.orderId());
            long filled = (cur == null ? 0 : cur.filledQty()) + e.lastQty();     // cộng dồn: trùng là sai
            views.put(e.orderId(), new OrderView(e.orderId(), e.version(), e.status(), filled));
        }
    }

    static final class VersionedProjector {
        final Map<String, OrderView> views = new HashMap<>();
        int skipped;
        void apply(OrderEvent e) {
            OrderView cur = views.get(e.orderId());
            if (cur != null && e.version() <= cur.version()) { skipped++; return; }   // trùng hoặc đến muộn
            views.put(e.orderId(), new OrderView(e.orderId(), e.version(), e.status(), e.filledQty()));
        }
    }

    static List<OrderEvent> badlyOrderedStream() {
        OrderEvent v1 = new OrderEvent("ORD-1", 1, "NEW", 0, 0);
        OrderEvent v2 = new OrderEvent("ORD-1", 2, "PARTIALLY_FILLED", 100, 100);
        OrderEvent v3 = new OrderEvent("ORD-1", 3, "FILLED", 300, 200);
        return List.of(v1, v3, v3, v2);
    }

    /** Query side với version token: read model chưa đủ mới thì đọc write side. */
    static OrderView query(Map<String, OrderView> readModel, Map<String, OrderView> writeSide, String id, Long minVersion) {
        OrderView v = readModel.get(id);
        if (minVersion == null || (v != null && v.version() >= minVersion)) return v;
        return writeSide.get(id);                                   // fallback cho CHÍNH người vừa ghi
    }

    public static void main(String[] args) {
        NaiveProjector naive = new NaiveProjector();
        VersionedProjector versioned = new VersionedProjector();
        for (OrderEvent e : badlyOrderedStream()) { naive.apply(e); versioned.apply(e); }
        System.out.println("[KẾT QUẢ] Projector ngây thơ  : " + naive.views.get("ORD-1") + " -> SAI status và filledQty");
        System.out.println("[KẾT QUẢ] Projector theo version: " + versioned.views.get("ORD-1") + ", bỏ qua " + versioned.skipped + " event");

        Map<String, OrderView> writeSide = new HashMap<>(Map.of("ORD-2", new OrderView("ORD-2", 1, "PENDING", 0)));
        Map<String, OrderView> lagging = new HashMap<>();           // projector chưa kịp nhận event ORD-2
        List<String> out = new ArrayList<>();
        out.add("không token -> " + query(lagging, writeSide, "ORD-2", null));
        out.add("minVersion=1 -> " + query(lagging, writeSide, "ORD-2", 1L));
        System.out.println("[KẾT QUẢ] Read-your-writes ngay sau khi đặt: " + out);
    }
}
