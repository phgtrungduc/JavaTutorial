package com.tutorial.design.patterns.behavioral;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * CHAIN OF RESPONSIBILITY: CHUỖI KIỂM TRA TRƯỚC GIAO DỊCH (PRE-TRADE CHECK) CHO LỆNH CHỨNG KHOÁN.
 *
 * <p><b>Minh họa điều gì</b>: trước khi gửi lệnh lên sàn, OMS chạy một chuỗi kiểm tra: mã có bị tạm ngừng giao dịch không →
 * khối lượng đúng lô không → giá có nằm trong biên độ trần/sàn (±7% HOSE) không → đủ sức mua không. Mỗi mắt xích hoặc
 * TỪ CHỐI (dừng chuỗi, không gọi tiếp) hoặc CHO QUA (gọi {@code chain.proceed}). Bên gọi không biết chuỗi có mấy bước.
 * <ul>
 *   <li>Thứ tự quan trọng: kiểm tra RẺ chạy trước (so sánh trong bộ nhớ), kiểm tra ĐẮT chạy sau (sức mua — trong thực tế
 *       gọi sang hệ thống core/tiền). Lệnh bị loại sớm không tốn chi phí kiểm tra đắt.</li>
 *   <li>Thêm kiểm tra mới (room nước ngoài, giới hạn lệnh/giây) = thêm một class vào danh sách. Trong Spring: inject
 *       {@code List<PreTradeCheck>} sắp theo {@code @Order}.</li>
 *   <li>Cùng cấu trúc với Servlet {@code FilterChain}, Spring Security {@code SecurityFilterChain}, middleware ASP.NET Core
 *       ({@code chain.proceed} ≈ {@code await next()}).</li>
 * </ul>
 * Xem {@code 11-design-and-architecture/01-solid-design-patterns-clean-code.md}, Phần 5.4.
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.patterns.behavioral.PreTradeCheckChainDemo}
 * hoặc {@code java .../behavioral/PreTradeCheckChainDemo.java}. Test: {@code PreTradeCheckChainDemoTest}.
 *
 * <p><b>Kết quả mong đợi</b>: mỗi lệnh in ra các bước ĐÃ chạy và bước từ chối (nếu có). Lệnh mã bị halt dừng ngay bước đầu,
 * không hề chạy kiểm tra sức mua.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Đưa {@code BuyingPowerCheck} lên đầu danh sách: kết quả chấp nhận/từ chối giống hệt, nhưng trace cho thấy mọi lệnh (kể cả
 *       lệnh sai lô) đều tốn một lần kiểm tra sức mua.</li>
 *   <li>Trong {@code LotSizeCheck}, quên gọi {@code chain.proceed(order)} mà {@code return CheckResult.accepted(...)} luôn: các kiểm
 *       tra phía sau bị bỏ qua và lệnh vượt sức mua lọt lưới — bug kinh điển khi viết Filter.</li>
 *   <li>Viết thêm {@code MaxOrderValueCheck} (giá trị lệnh &gt; 20 tỷ thì từ chối) và chèn trước {@code BuyingPowerCheck}.</li>
 * </ol>
 */
public class PreTradeCheckChainDemo {

    public enum Side { BUY, SELL }
    public record OrderRequest(String account, String symbol, Side side, long qty, long price) { }

    public record CheckResult(boolean accepted, String rejectedBy, String reason, List<String> trace) {
        static CheckResult accepted(List<String> trace) { return new CheckResult(true, null, null, List.copyOf(trace)); }
        static CheckResult rejected(String by, String reason, List<String> trace) { return new CheckResult(false, by, reason, List.copyOf(trace)); }
    }

    /** Một mắt xích. */
    public interface PreTradeCheck {
        CheckResult check(OrderRequest order, Chain chain);
        default String name() { return getClass().getSimpleName(); }
    }

    /** Con trỏ duyệt chuỗi cho MỘT lệnh (có state nên tạo mới mỗi lần chạy). */
    public static final class Chain {
        private final List<PreTradeCheck> checks;
        private final List<String> trace = new ArrayList<>();
        private int index;

        private Chain(List<PreTradeCheck> checks) { this.checks = checks; }

        public CheckResult proceed(OrderRequest order) {
            if (index == checks.size()) return CheckResult.accepted(trace);   // qua hết các mắt xích
            PreTradeCheck next = checks.get(index++);
            trace.add(next.name());
            return next.check(order, this);
        }

        public CheckResult reject(PreTradeCheck by, String reason) { return CheckResult.rejected(by.name(), reason, trace); }
    }

    /** Điểm vào: giữ danh sách check (stateless), mỗi lệnh tạo một Chain mới. */
    public record PreTradeValidator(List<PreTradeCheck> checks) {
        public CheckResult validate(OrderRequest order) { return new Chain(checks).proceed(order); }
    }

    // ---------------- Các mắt xích ----------------
    public record HaltedSymbolCheck(Set<String> halted) implements PreTradeCheck {
        public CheckResult check(OrderRequest o, Chain chain) {
            if (halted.contains(o.symbol())) return chain.reject(this, o.symbol() + " đang tạm ngừng giao dịch");
            return chain.proceed(o);
        }
    }

    public record LotSizeCheck(int lot) implements PreTradeCheck {
        public CheckResult check(OrderRequest o, Chain chain) {
            if (o.qty() <= 0 || o.qty() % lot != 0) return chain.reject(this, "khối lượng " + o.qty() + " không phải bội số " + lot);
            return chain.proceed(o);
        }
    }

    /** Biên độ ±bandPercent quanh giá tham chiếu. */
    public record PriceBandCheck(Map<String, Long> refPrices, int bandPercent) implements PreTradeCheck {
        public CheckResult check(OrderRequest o, Chain chain) {
            Long ref = refPrices.get(o.symbol());
            if (ref == null) return chain.reject(this, "không có giá tham chiếu cho " + o.symbol());
            long ceiling = ref * (100 + bandPercent) / 100, floor = ref * (100 - bandPercent) / 100;
            if (o.price() > ceiling || o.price() < floor)
                return chain.reject(this, "giá " + o.price() + " ngoài biên độ [" + floor + ", " + ceiling + "]");
            return chain.proceed(o);
        }
    }

    /** Kiểm tra "đắt": trong thực tế gọi sang hệ thống tiền. Chỉ áp dụng cho lệnh mua. */
    public record BuyingPowerCheck(Map<String, Long> buyingPower) implements PreTradeCheck {
        public CheckResult check(OrderRequest o, Chain chain) {
            if (o.side() == Side.BUY) {
                long need = o.qty() * o.price();
                long have = buyingPower.getOrDefault(o.account(), 0L);
                if (need > have) return chain.reject(this, "cần " + need + " nhưng sức mua chỉ còn " + have);
            }
            return chain.proceed(o);
        }
    }

    public static PreTradeValidator defaultValidator() {
        return new PreTradeValidator(List.of(                         // rẻ trước, đắt sau
                new HaltedSymbolCheck(Set.of("ROS")),
                new LotSizeCheck(100),
                new PriceBandCheck(Map.of("FPT", 120_000L, "VNM", 70_000L, "ROS", 3_000L), 7),
                new BuyingPowerCheck(Map.of("ACC-9", 200_000_000L))));
    }

    public static void main(String[] args) {
        PreTradeValidator validator = defaultValidator();
        List<OrderRequest> orders = List.of(
                new OrderRequest("ACC-9", "FPT", Side.BUY, 1_000, 121_000),   // hợp lệ: 121 triệu
                new OrderRequest("ACC-9", "ROS", Side.BUY, 1_000, 3_000),     // mã bị halt
                new OrderRequest("ACC-9", "FPT", Side.BUY, 150, 121_000),     // sai lô
                new OrderRequest("ACC-9", "VNM", Side.SELL, 100, 80_000),     // vượt trần 74.900
                new OrderRequest("ACC-9", "FPT", Side.BUY, 2_000, 125_000));  // vượt sức mua
        for (OrderRequest o : orders) {
            CheckResult r = validator.validate(o);
            System.out.printf("[KẾT QUẢ] %s %s %d@%d -> %s%n      đã chạy: %s%n", o.side(), o.symbol(), o.qty(), o.price(),
                    r.accepted() ? "CHẤP NHẬN" : "TỪ CHỐI bởi " + r.rejectedBy() + ": " + r.reason(), r.trace());
        }
    }
}
