package com.tutorial.design.patterns.behavioral;

import java.util.ArrayList;
import java.util.List;

/**
 * TEMPLATE METHOD: KHUNG XỬ LÝ LỆNH CỐ ĐỊNH, TỪNG LOẠI SẢN PHẨM TỰ ĐIỀN CÁC BƯỚC RIÊNG.
 *
 * <p><b>Minh họa điều gì</b>: mọi lệnh đều đi qua cùng một trình tự: kiểm tra → phong tỏa tiền/chứng khoán → gửi lên sàn →
 * (hook) sau khi gửi. Trình tự này nằm trong method {@code final process()} của lớp cha — lớp con KHÔNG được đổi thứ tự,
 * chỉ cài các bước {@code abstract} và tùy chọn override hook.
 * <ul>
 *   <li>{@code StockOrderProcessor}: kiểm tra lô 100, phong tỏa tiền = giá x khối lượng x (1 + phí), gửi HOSE.</li>
 *   <li>{@code DerivativeOrderProcessor}: kiểm tra số hợp đồng, phong tỏa ký quỹ, gửi HNX phái sinh, override hook để
 *       cập nhật vị thế.</li>
 * </ul>
 * Trong Spring: {@code AbstractController}, {@code JdbcTemplate} (biến thể dùng callback thay vì kế thừa — "composition over
 * inheritance", hay được chọn hơn), {@code OncePerRequestFilter.doFilterInternal}.
 * Xem {@code 11-design-and-architecture/01-solid-design-patterns-clean-code.md}, Phần 5.3.
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.patterns.behavioral.TemplateMethodDemo}
 * hoặc {@code java .../behavioral/TemplateMethodDemo.java}.
 *
 * <p><b>Kết quả mong đợi</b>: hai lệnh chạy cùng trình tự 4 bước nhưng nội dung từng bước khác nhau; lệnh sai lô dừng ngay ở bước kiểm tra,
 * KHÔNG phong tỏa tiền.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Bỏ {@code final} ở {@code process()} rồi override trong lớp con và quên gọi {@code validate}: lệnh không kiểm tra vẫn được gửi
 *       — {@code final} là cách lớp cha bảo vệ invariant của quy trình.</li>
 *   <li>Viết lại bằng composition: {@code OrderPipeline(Validator, Reserver, Sender)} nhận ba lambda — so sánh độ linh hoạt với kế thừa.</li>
 * </ol>
 */
public class TemplateMethodDemo {

    public record Order(String product, String symbol, long qty, long price) { }

    public abstract static class OrderProcessor {
        protected final List<String> steps = new ArrayList<>();

        /** TEMPLATE METHOD: thứ tự cố định, lớp con không override được. */
        public final List<String> process(Order o) {
            steps.clear();
            validate(o);                 // ném exception → dừng, không phong tỏa
            reserve(o);
            send(o);
            afterSend(o);                // hook: mặc định không làm gì
            return List.copyOf(steps);
        }

        protected abstract void validate(Order o);
        protected abstract void reserve(Order o);
        protected abstract void send(Order o);
        protected void afterSend(Order o) { }
    }

    public static class StockOrderProcessor extends OrderProcessor {
        protected void validate(Order o) {
            if (o.qty() % 100 != 0) throw new IllegalArgumentException("Cổ phiếu HOSE phải theo lô 100");
            steps.add("validate: lô 100 OK");
        }
        protected void reserve(Order o) { steps.add("reserve: phong tỏa tiền " + Math.round(o.qty() * o.price() * 1.0015)); }
        protected void send(Order o) { steps.add("send: HOSE " + o.symbol()); }
    }

    public static class DerivativeOrderProcessor extends OrderProcessor {
        protected void validate(Order o) {
            if (o.qty() <= 0) throw new IllegalArgumentException("Số hợp đồng phải > 0");
            steps.add("validate: " + o.qty() + " hợp đồng OK");
        }
        protected void reserve(Order o) { steps.add("reserve: ký quỹ ban đầu " + Math.round(o.qty() * o.price() * 100 * 0.17)); }
        protected void send(Order o) { steps.add("send: HNX phái sinh " + o.symbol()); }
        @Override protected void afterSend(Order o) { steps.add("afterSend: cập nhật vị thế mở"); }
    }

    public static void main(String[] args) {
        System.out.println("[KẾT QUẢ] Cổ phiếu : " + new StockOrderProcessor().process(new Order("STOCK", "FPT", 1_000, 120_500)));
        System.out.println("[KẾT QUẢ] Phái sinh: " + new DerivativeOrderProcessor().process(new Order("FUTURE", "VN30F2412", 5, 1_300)));
        StockOrderProcessor p = new StockOrderProcessor();
        try {
            p.process(new Order("STOCK", "VNM", 150, 70_000));
        } catch (IllegalArgumentException e) {
            System.out.println("[KẾT QUẢ] Lô 150: dừng ở validate (" + e.getMessage() + "), các bước đã chạy: " + p.steps);
        }
    }
}
