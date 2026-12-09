package com.tutorial.design.solid;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * OPEN/CLOSED PRINCIPLE (+ STRATEGY PATTERN): TÍNH PHÍ GIAO DỊCH THEO LOẠI KHÁCH HÀNG.
 *
 * <p><b>Minh họa điều gì</b>:
 * <ol>
 *   <li>{@code FeeCalculatorSwitch} — bản VI PHẠM OCP: mỗi lần kinh doanh thêm gói phí (ví dụ "PRO_TRADER") lại phải mở
 *       method đã chạy ổn trên production ra sửa → rủi ro hồi quy, và {@code switch} kiểu này hay bị copy ra nhiều nơi.</li>
 *   <li>{@code FeePolicy} + {@code FeeService} — bản ĐÚNG: mỗi gói phí là một Strategy; {@code FeeService} nhận
 *       {@code List<FeePolicy>} (trong Spring: inject mọi bean cùng interface) và tra theo {@code tier()}.
 *       Thêm gói mới = THÊM một class, không sửa dòng nào trong {@code FeeService}.</li>
 * </ol>
 * Đồng thời đây là ví dụ <b>Strategy pattern</b>: client (FeeService) chọn thuật toán từ bên ngoài, khác State pattern
 * nơi object tự đổi trạng thái (xem {@code behavioral/OrderStateDemo}).
 * Xem {@code 11-design-and-architecture/01-solid-design-patterns-clean-code.md}, Phần 1.2 (OCP) và Phần 5.1 (Strategy).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.solid.OpenClosedFeeDemo}
 * hoặc {@code java 11-design-and-architecture/examples/src/main/java/com/tutorial/design/solid/OpenClosedFeeDemo.java}.
 * Test: {@code OpenClosedFeeDemoTest}.
 *
 * <p><b>Kết quả mong đợi</b>: hai cách cho cùng số phí với RETAIL/VIP; gói PRO_TRADER chỉ cách Strategy hỗ trợ được
 * (bản switch rơi vào default = phí retail, một bug âm thầm).
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Viết thêm {@code record ZeroFeePromo()} implement {@code FeePolicy} (tier "PROMO", phí 0) và thêm vào list trong
 *       {@code main}: chạy được ngay, {@code FeeService} không đổi — đó chính là "mở để mở rộng, đóng để sửa đổi".</li>
 *   <li>Cho hai policy cùng {@code tier()}: {@code Collectors.toMap} ném IllegalStateException "Duplicate key" ngay lúc
 *       khởi tạo — fail-fast tốt hơn âm thầm chọn một cái.</li>
 *   <li>Thử viết lại bằng {@code sealed interface} + {@code switch} pattern matching (Java 21): thêm LOẠI mới thì compiler
 *       bắt sửa mọi switch (an toàn khi tập loại đóng) — đó là "expression problem" nói trong Phần 1.2.</li>
 * </ol>
 */
public class OpenClosedFeeDemo {

    /** BẢN VI PHẠM OCP. */
    static class FeeCalculatorSwitch {
        BigDecimal fee(String tier, BigDecimal tradeValue) {
            return switch (tier) {              // thêm gói mới → phải sửa ở đây (và mọi switch tương tự)
                case "VIP" -> pct(tradeValue, "0.10");
                case "RETAIL" -> max(pct(tradeValue, "0.15"), new BigDecimal("10000"));
                default -> max(pct(tradeValue, "0.15"), new BigDecimal("10000"));
            };
        }
    }

    /** Strategy: một gói phí. */
    public interface FeePolicy {
        String tier();
        BigDecimal fee(BigDecimal tradeValue);
    }

    /** Khách lẻ: 0,15% giá trị giao dịch, tối thiểu 10.000đ. */
    public record RetailFee() implements FeePolicy {
        public String tier() { return "RETAIL"; }
        public BigDecimal fee(BigDecimal v) { return max(pct(v, "0.15"), new BigDecimal("10000")); }
    }

    /** VIP: 0,10%, không có phí tối thiểu. */
    public record VipFee() implements FeePolicy {
        public String tier() { return "VIP"; }
        public BigDecimal fee(BigDecimal v) { return pct(v, "0.10"); }
    }

    /** Gói mới — chỉ cần THÊM class này: 0,05% nhưng tối đa 500.000đ mỗi lệnh. */
    public record ProTraderFee() implements FeePolicy {
        public String tier() { return "PRO_TRADER"; }
        public BigDecimal fee(BigDecimal v) { return pct(v, "0.05").min(new BigDecimal("500000")); }
    }

    /** Context: không biết có bao nhiêu gói, chỉ biết interface. */
    public static class FeeService {
        private final Map<String, FeePolicy> policies;

        public FeeService(List<FeePolicy> list) {   // Spring: inject List<FeePolicy> = mọi bean implement FeePolicy
            this.policies = list.stream().collect(Collectors.toMap(FeePolicy::tier, Function.identity()));
        }

        public BigDecimal fee(String tier, BigDecimal tradeValue) {
            FeePolicy policy = policies.get(tier);
            if (policy == null) throw new IllegalArgumentException("Không có biểu phí cho gói " + tier); // fail rõ ràng
            return policy.fee(tradeValue);
        }
    }

    static BigDecimal pct(BigDecimal value, String percent) {
        return value.multiply(new BigDecimal(percent)).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
    }

    static BigDecimal max(BigDecimal a, BigDecimal b) { return a.max(b); }

    public static void main(String[] args) {
        BigDecimal tradeValue = new BigDecimal("1200000000");    // lệnh 1,2 tỷ
        FeeCalculatorSwitch old = new FeeCalculatorSwitch();
        FeeService service = new FeeService(List.of(new RetailFee(), new VipFee(), new ProTraderFee()));

        for (String tier : List.of("RETAIL", "VIP", "PRO_TRADER")) {
            System.out.printf("[KẾT QUẢ] %-10s switch = %,12.0f   strategy = %,12.0f%n",
                    tier, old.fee(tier, tradeValue), service.fee(tier, tradeValue));
        }
        System.out.println("-> PRO_TRADER: bản switch lặng lẽ rơi vào default (tính như retail) — bug không ai báo.");
        System.out.printf("[KẾT QUẢ] Lệnh nhỏ 2 triệu, RETAIL: %,.0f (áp phí tối thiểu)%n", service.fee("RETAIL", new BigDecimal("2000000")));
    }
}
