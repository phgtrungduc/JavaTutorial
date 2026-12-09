package com.tutorial.design.patterns.creational;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * BUILDER: TẠO LỆNH BẤT BIẾN NHIỀU THAM SỐ TÙY CHỌN, KIỂM TRA RÀNG BUỘC TẠI {@code build()}.
 *
 * <p><b>Minh họa điều gì</b>: lệnh chứng khoán có tham số bắt buộc (tài khoản, mã, chiều, khối lượng) và nhiều tùy chọn
 * (giá, hiệu lực, ngày hết hạn, ghi chú...). Constructor 9 tham số ("telescoping constructor") rất dễ truyền nhầm thứ tự
 * hai {@code long} cạnh nhau. Builder giải quyết:
 * <ul>
 *   <li>tham số bắt buộc đi vào {@code builder(...)}, tùy chọn gọi theo tên ({@code .price(...)}, {@code .goodTill(...)});</li>
 *   <li>object cuối cùng BẤT BIẾN (field final, không setter) → an toàn chia sẻ giữa thread;</li>
 *   <li>ràng buộc liên trường (lệnh LO phải có giá, GTD phải có ngày hết hạn) kiểm tra MỘT lần trong {@code build()},
 *       không bao giờ tồn tại object "nửa hợp lệ".</li>
 * </ul>
 * Trong code thật hay dùng Lombok {@code @Builder}; ở đây viết tay để thấy cơ chế. Với ít tham số, record + static factory
 * là đủ (KISS).
 * Xem {@code 11-design-and-architecture/01-solid-design-patterns-clean-code.md}, Phần 3.3.
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.patterns.creational.OrderBuilderDemo}
 * hoặc {@code java .../creational/OrderBuilderDemo.java}. Test: {@code OrderBuilderDemoTest}.
 *
 * <p><b>Kết quả mong đợi</b>: lệnh hợp lệ in ra đầy đủ; hai lệnh vi phạm ràng buộc bị {@code build()} từ chối.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Bỏ kiểm tra "LO phải có giá" trong {@code build()}: lệnh LO giá null lọt vào hệ thống và chết ở chỗ khác, xa nguyên nhân.</li>
 *   <li>Gọi {@code builder.build()} hai lần với cùng builder sau khi đổi {@code .qty(...)}: hai object độc lập, object đầu không bị
 *       ảnh hưởng — vì build() copy giá trị sang object bất biến.</li>
 * </ol>
 */
public class OrderBuilderDemo {

    public enum Side { BUY, SELL }
    public enum TimeInForce { DAY, GTD, IOC }

    public static final class Order {
        private final String account, symbol, note;
        private final Side side;
        private final long qty;
        private final BigDecimal price;        // null = lệnh thị trường
        private final TimeInForce tif;
        private final LocalDate goodTillDate;

        private Order(Builder b) {             // chỉ Builder gọi được
            this.account = b.account; this.symbol = b.symbol; this.side = b.side; this.qty = b.qty;
            this.price = b.price; this.tif = b.tif; this.goodTillDate = b.goodTillDate; this.note = b.note;
        }

        public static Builder builder(String account, String symbol, Side side, long qty) {
            return new Builder(account, symbol, side, qty);
        }

        public long qty() { return qty; }
        public BigDecimal price() { return price; }
        public TimeInForce tif() { return tif; }

        @Override public String toString() {
            return "%s %s %d %s @ %s, %s%s%s".formatted(account, side, qty, symbol, price == null ? "MP" : price, tif,
                    goodTillDate == null ? "" : " đến " + goodTillDate, note == null ? "" : " (" + note + ")");
        }

        public static final class Builder {
            private final String account, symbol;
            private final Side side;
            private long qty;
            private BigDecimal price;
            private TimeInForce tif = TimeInForce.DAY;   // giá trị mặc định hợp lý
            private LocalDate goodTillDate;
            private String note;

            private Builder(String account, String symbol, Side side, long qty) {
                this.account = Objects.requireNonNull(account, "account");
                this.symbol = Objects.requireNonNull(symbol, "symbol");
                this.side = Objects.requireNonNull(side, "side");
                this.qty = qty;
            }

            public Builder qty(long qty) { this.qty = qty; return this; }       // trả về this để gọi nối (fluent)
            public Builder price(BigDecimal price) { this.price = price; return this; }
            public Builder goodTill(LocalDate date) { this.tif = TimeInForce.GTD; this.goodTillDate = date; return this; }
            public Builder ioc() { this.tif = TimeInForce.IOC; return this; }
            public Builder note(String note) { this.note = note; return this; }

            /** Kiểm tra ràng buộc liên trường MỘT lần, rồi mới tạo object bất biến. */
            public Order build() {
                if (qty <= 0 || qty % 100 != 0) throw new IllegalArgumentException("Khối lượng phải là bội số 100, nhận " + qty);
                if (price != null && price.signum() <= 0) throw new IllegalArgumentException("Giá phải > 0");
                if (tif == TimeInForce.GTD && (goodTillDate == null || goodTillDate.isBefore(LocalDate.now())))
                    throw new IllegalArgumentException("Lệnh GTD cần ngày hết hạn không ở quá khứ");
                if (tif == TimeInForce.GTD && price == null) throw new IllegalArgumentException("Lệnh GTD phải là lệnh giới hạn (có giá)");
                return new Order(this);
            }
        }
    }

    public static void main(String[] args) {
        Order ok = Order.builder("ACC-9", "FPT", Side.BUY, 1_000)
                .price(new BigDecimal("120500"))
                .goodTill(LocalDate.now().plusDays(5))
                .note("mua gom")
                .build();
        System.out.println("[KẾT QUẢ] Hợp lệ: " + ok);
        System.out.println("[KẾT QUẢ] Lệnh MP mặc định DAY: " + Order.builder("ACC-9", "VNM", Side.SELL, 200).build());

        tryBuild("Khối lượng lẻ 150", () -> Order.builder("ACC-9", "FPT", Side.BUY, 150).price(BigDecimal.TEN).build());
        tryBuild("GTD không có giá", () -> Order.builder("ACC-9", "FPT", Side.BUY, 100).goodTill(LocalDate.now().plusDays(1)).build());
    }

    static void tryBuild(String label, java.util.function.Supplier<Order> s) {
        try {
            s.get();
            System.out.println("[KẾT QUẢ] " + label + ": lọt qua (SAI)");
        } catch (IllegalArgumentException e) {
            System.out.println("[KẾT QUẢ] " + label + ": build() từ chối — " + e.getMessage());
        }
    }
}
