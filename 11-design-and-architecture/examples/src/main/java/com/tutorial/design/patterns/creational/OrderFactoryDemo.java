package com.tutorial.design.patterns.creational;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * FACTORY: STATIC FACTORY METHOD VÀ SIMPLE FACTORY TẠO CÁC LOẠI LỆNH (LO / MP / ATO).
 *
 * <p><b>Minh họa điều gì</b>:
 * <ol>
 *   <li><b>Static factory method</b> ({@code Order.limit(...)}, {@code Order.market(...)}): tên nói rõ ý định (constructor
 *       thì không có tên), có thể kiểm tra đầu vào và trả về subtype — giống {@code List.of}, {@code Optional.of}.</li>
 *   <li><b>Simple factory</b> ({@code OrderFactory.fromRequest}): chuyển request thô (từ API/FIX, kiểu lệnh là chuỗi "LO",
 *       "MP", "ATO") thành đúng loại object. Client không cần biết có những class nào. Loại lệnh dùng {@code sealed interface}
 *       + record nên ở nơi XỬ LÝ có thể {@code switch} pattern matching đầy đủ (exhaustive).</li>
 * </ol>
 * Xem {@code 11-design-and-architecture/01-solid-design-patterns-clean-code.md}, Phần 3.2 (Factory Method, Abstract Factory,
 * static factory).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.patterns.creational.OrderFactoryDemo}
 * hoặc {@code java .../creational/OrderFactoryDemo.java}.
 *
 * <p><b>Kết quả mong đợi</b>: ba request tạo ra ba loại record khác nhau; request "STOP" bị từ chối rõ ràng.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Thêm {@code record AtcOrder(...)} vào danh sách {@code permits}: hàm {@code describe} không compile nữa vì switch chưa
 *       xử lý hết — compiler nhắc bạn mọi chỗ phải sửa.</li>
 *   <li>Gọi {@code Order.limit("FPT", 1000, BigDecimal.ZERO)}: factory chặn giá ≤ 0 ngay khi tạo — invariant nằm trong một chỗ.</li>
 * </ol>
 */
public class OrderFactoryDemo {

    public sealed interface Order permits LimitOrder, MarketOrder, AtoOrder {
        String symbol();
        long qty();

        static Order limit(String symbol, long qty, BigDecimal price) {
            if (price.signum() <= 0) throw new IllegalArgumentException("Giá LO phải > 0");
            return new LimitOrder(symbol, qty, price);
        }
        static Order market(String symbol, long qty) { return new MarketOrder(symbol, qty); }
        static Order ato(String symbol, long qty) { return new AtoOrder(symbol, qty); }
    }

    public record LimitOrder(String symbol, long qty, BigDecimal price) implements Order { }
    public record MarketOrder(String symbol, long qty) implements Order { }
    /** ATO: lệnh khớp tại phiên xác định giá mở cửa. */
    public record AtoOrder(String symbol, long qty) implements Order { }

    /** Simple factory: một chỗ duy nhất biết ánh xạ "mã kiểu lệnh" → class. */
    public static final class OrderFactory {
        private OrderFactory() { }

        public static Order fromRequest(Map<String, String> req) {
            String symbol = req.get("symbol");
            long qty = Long.parseLong(req.get("qty"));
            return switch (req.get("type")) {
                case "LO" -> Order.limit(symbol, qty, new BigDecimal(req.get("price")));
                case "MP" -> Order.market(symbol, qty);
                case "ATO" -> Order.ato(symbol, qty);
                default -> throw new IllegalArgumentException("Kiểu lệnh không hỗ trợ: " + req.get("type"));
            };
        }
    }

    /** Nơi xử lý: switch pattern matching trên sealed interface — không cần default, compiler kiểm tra đủ. */
    static String describe(Order o) {
        return switch (o) {
            case LimitOrder lo -> "LO " + lo.symbol() + " " + lo.qty() + " @ " + lo.price();
            case MarketOrder mp -> "MP " + mp.symbol() + " " + mp.qty() + " (giá thị trường)";
            case AtoOrder ato -> "ATO " + ato.symbol() + " " + ato.qty() + " (phiên mở cửa)";
        };
    }

    public static void main(String[] args) {
        List<Map<String, String>> requests = List.of(
                Map.of("type", "LO", "symbol", "FPT", "qty", "1000", "price", "120500"),
                Map.of("type", "MP", "symbol", "VNM", "qty", "500"),
                Map.of("type", "ATO", "symbol", "HPG", "qty", "2000"),
                Map.of("type", "STOP", "symbol", "MWG", "qty", "100"));
        for (Map<String, String> req : requests) {
            try {
                Order o = OrderFactory.fromRequest(req);
                System.out.printf("[KẾT QUẢ] %-4s -> %-12s %s%n", req.get("type"), o.getClass().getSimpleName(), describe(o));
            } catch (IllegalArgumentException e) {
                System.out.printf("[KẾT QUẢ] %-4s -> TỪ CHỐI: %s%n", req.get("type"), e.getMessage());
            }
        }
    }
}
