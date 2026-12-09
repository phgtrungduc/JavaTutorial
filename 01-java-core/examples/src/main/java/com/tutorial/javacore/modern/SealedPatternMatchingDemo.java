package com.tutorial.javacore.modern;

import java.math.BigDecimal;
import java.util.List;

/**
 * <h2>Record + sealed interface + pattern matching cho switch (Java 21) + text block</h2>
 *
 * <p>Xem {@code 01-java-core/04-java8-den-21-features.md}, Phần 9.2 (text blocks), Phần 10 (10.2 pattern matching
 * cho switch, 10.3 record pattern, 10.4 data-oriented programming) và
 * {@code 01-java-core/01-oop-va-ngon-ngu-co-ban.md}, Phần 9 (Record), Phần 10 (Sealed class/interface).
 *
 * <p>Bài toán: một lệnh chứng khoán là MỘT TRONG vài loại cố định — LO (giới hạn), MP (thị trường), ATO/ATC
 * (phiên định kỳ). {@code sealed} khai báo danh sách loại đóng, {@code record} chở dữ liệu bất biến, và
 * {@code switch} với pattern cho phép compiler kiểm tra <b>đủ mọi trường hợp</b> (exhaustive) mà không cần nhánh
 * {@code default}. Thêm loại lệnh mới → mọi switch thiếu nhánh sẽ lỗi compile, thay vì lỗi lúc chạy.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.modern.SealedPatternMatchingDemo}. Test: {@code ModernJavaDemoTest}.
 *
 * <p><b>Kết quả mong đợi:</b> mỗi lệnh được mô tả và tính tiền ký quỹ đúng theo loại; LO khối lượng lớn rơi vào nhánh
 * có guard {@code when}; record tự sinh {@code equals/toString}; compact constructor chặn khối lượng ≤ 0; cuối cùng in
 * một message FIX-like dựng bằng text block.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Thêm {@code record StopOrder(...) implements Order} và thêm vào {@code permits}: hai method switch lỗi compile
 *       "the switch expression does not cover all possible input values" — đúng thứ ta muốn.</li>
 *   <li>Đảo thứ tự hai nhánh {@code LimitOrder} (đưa nhánh không guard lên trước): lỗi compile "dominated" vì nhánh sau
 *       không bao giờ tới được.</li>
 *   <li>Tạo {@code new LimitOrder("VNM", 0, ...)}: compact constructor ném IllegalArgumentException.</li>
 *   <li>Trong text block, thêm khoảng trắng cuối dòng: bị cắt mất; muốn giữ phải dùng escape {@code \s}.</li>
 * </ol>
 */
public class SealedPatternMatchingDemo {

    sealed interface Order permits LimitOrder, MarketOrder, SessionOrder {}

    record LimitOrder(String symbol, long qty, BigDecimal price) implements Order {
        LimitOrder { // compact constructor: validate, không cần gán field
            if (qty <= 0) throw new IllegalArgumentException("qty phải > 0");
        }
    }

    record MarketOrder(String symbol, long qty) implements Order {}

    enum Session { ATO, ATC }

    record SessionOrder(String symbol, long qty, Session session) implements Order {}

    static String describe(Order order) {
        return switch (order) {
            // record pattern: tách field ngay trong case; guard "when" thêm điều kiện
            case LimitOrder(String s, long q, BigDecimal p) when q >= 10_000 -> "LO LỚN " + s + " " + q + "@" + p + " (cần duyệt tay)";
            case LimitOrder(String s, long q, BigDecimal p) -> "LO " + s + " " + q + "@" + p;
            case MarketOrder m -> "MP " + m.symbol() + " " + m.qty();
            case SessionOrder(var s, var q, var session) -> session + " " + s + " " + q;
            // không có default: compiler biết Order chỉ có 3 loại
        };
    }

    /** Ký quỹ: LO theo giá đặt, MP/ATO/ATC theo giá trần (giả định). */
    static BigDecimal margin(Order order, BigDecimal ceilingPrice) {
        return switch (order) {
            case LimitOrder lo -> lo.price().multiply(BigDecimal.valueOf(lo.qty()));
            case MarketOrder mp -> ceilingPrice.multiply(BigDecimal.valueOf(mp.qty()));
            case SessionOrder so -> ceilingPrice.multiply(BigDecimal.valueOf(so.qty()));
        };
    }

    public static void main(String[] args) {
        List<Order> orders = List.of(
                new LimitOrder("VNM", 100, new BigDecimal("70000")),
                new LimitOrder("HPG", 20_000, new BigDecimal("27000")),
                new MarketOrder("FPT", 200),
                new SessionOrder("SSI", 500, Session.ATC));
        BigDecimal ceiling = new BigDecimal("75000");
        for (Order o : orders) {
            System.out.printf("%-45s ký quỹ = %s%n", describe(o), margin(o, ceiling));
        }

        System.out.println("[KẾT QUẢ] record equals theo giá trị: "
                + new MarketOrder("FPT", 200).equals(new MarketOrder("FPT", 200)));
        try {
            new LimitOrder("VNM", 0, BigDecimal.ONE);
        } catch (IllegalArgumentException e) {
            System.out.println("[KẾT QUẢ] compact constructor chặn: " + e.getMessage());
        }

        // Text block: giữ xuống dòng, tự cắt phần thụt lề chung theo dòng ít thụt nhất (ở đây là dấu """ đóng)
        String fixLike = """
                {
                  "msgType": "NewOrderSingle",
                  "symbol": "%s",
                  "side": "BUY",
                  "qty": %d
                }
                """.formatted("VNM", 100);
        System.out.println("[KẾT QUẢ] text block:\n" + fixLike);
    }
}
