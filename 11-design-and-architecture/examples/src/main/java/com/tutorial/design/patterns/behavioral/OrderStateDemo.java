package com.tutorial.design.patterns.behavioral;

import java.util.ArrayList;
import java.util.List;

/**
 * STATE: VÒNG ĐỜI LỆNH NEW → PARTIALLY_FILLED → FILLED / CANCELED.
 *
 * <p><b>Minh họa điều gì</b>: cùng một thao tác ({@code fill}, {@code cancel}) nhưng hành vi phụ thuộc trạng thái hiện tại:
 * <pre>
 *   NEW ──fill(một phần)──▶ PARTIALLY_FILLED ──fill(phần còn lại)──▶ FILLED
 *    │  ──fill(toàn bộ)───────────────────────────────────────────▶ FILLED
 *    └──cancel──▶ CANCELED ◀──cancel── PARTIALLY_FILLED  (giữ phần đã khớp, hủy phần còn lại)
 *   FILLED, CANCELED: trạng thái cuối — mọi fill/cancel đều bị từ chối.
 * </pre>
 * Thay vì một {@code switch (status)} lặp lại trong mọi method của {@code Order} (thêm trạng thái mới phải sửa mọi switch),
 * mỗi trạng thái là một object implement {@code OrderState} và TỰ quyết định chuyển sang trạng thái nào.
 * <ul>
 *   <li>Strategy vs State: cấu trúc giống nhau; Strategy do CLIENT chọn từ bên ngoài, State do CHÍNH object tự chuyển.</li>
 *   <li>Thực tế với vài trạng thái, enum có method (hoặc bảng chuyển trạng thái) thường đủ gọn; Spring State Machine cho luồng phức tạp.
 *       Dù cách nào, invariant (không khớp vượt khối lượng, không hủy lệnh đã khớp hết) phải nằm trong domain object — tránh
 *       Anemic Domain Model (Phần 9.1).</li>
 * </ul>
 * Xem {@code 11-design-and-architecture/01-solid-design-patterns-clean-code.md}, Phần 5.1 (đoạn "Strategy khác State thế nào?"),
 * 5.6 và Phần 8.3 (Aggregate giữ invariant).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.patterns.behavioral.OrderStateDemo}
 * hoặc {@code java .../behavioral/OrderStateDemo.java}. Test: {@code OrderStateDemoTest}.
 *
 * <p><b>Kết quả mong đợi</b>: lệnh 1 đi NEW → PARTIALLY_FILLED → FILLED, sau đó cancel bị từ chối; lệnh 2 khớp một phần rồi hủy,
 * giữ filledQty = 300; khớp vượt khối lượng bị từ chối.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Thêm trạng thái {@code PENDING_CANCEL} (đã gửi yêu cầu hủy, chờ sàn xác nhận; trong lúc đó vẫn có thể bị khớp thêm):
 *       chỉ cần thêm một class và sửa {@code cancel()} của NEW/PARTIALLY_FILLED — {@code Order} không đổi.</li>
 *   <li>Cho {@code Order.fill} tự sửa {@code status} mà không đi qua state: test {@code OrderStateDemoTest} sẽ bắt được
 *       chuyển trạng thái sai.</li>
 * </ol>
 */
public class OrderStateDemo {

    public enum Status { NEW, PARTIALLY_FILLED, FILLED, CANCELED }

    /** Mỗi trạng thái quyết định hành vi và trạng thái kế tiếp. */
    interface OrderState {
        Status status();
        default void fill(Order order, long qty) { throw new IllegalStateException("Không thể khớp lệnh ở trạng thái " + status()); }
        default void cancel(Order order) { throw new IllegalStateException("Không thể hủy lệnh ở trạng thái " + status()); }
    }

    /** Hành vi chung của hai trạng thái "còn sống": nhận khớp và cho hủy. */
    abstract static class Working implements OrderState {
        public void fill(Order order, long qty) {
            if (qty <= 0 || qty > order.remainingQty())
                throw new IllegalArgumentException("Khớp " + qty + " vượt phần còn lại " + order.remainingQty());
            order.filledQty += qty;
            order.transitionTo(order.remainingQty() == 0 ? FILLED : PARTIALLY_FILLED);
        }
        public void cancel(Order order) { order.transitionTo(CANCELED); }
    }

    static final OrderState NEW = new Working() { public Status status() { return Status.NEW; } };
    static final OrderState PARTIALLY_FILLED = new Working() { public Status status() { return Status.PARTIALLY_FILLED; } };
    static final OrderState FILLED = () -> Status.FILLED;       // trạng thái cuối: dùng default = từ chối mọi thao tác
    static final OrderState CANCELED = () -> Status.CANCELED;

    public static class Order {
        private final String id;
        private final long qty;
        private long filledQty;
        private OrderState state = NEW;
        private final List<String> history = new ArrayList<>(List.of("NEW"));

        public Order(String id, long qty) { this.id = id; this.qty = qty; }

        public void fill(long q) { state.fill(this, q); }        // ủy quyền cho state hiện tại — không có switch nào
        public void cancel() { state.cancel(this); }

        void transitionTo(OrderState next) {
            if (next != state) history.add(next.status().name());
            state = next;
        }

        public Status status() { return state.status(); }
        public long filledQty() { return filledQty; }
        public long remainingQty() { return state == CANCELED ? 0 : qty - filledQty; }
        public List<String> history() { return List.copyOf(history); }
        @Override public String toString() { return id + " " + status() + " filled=" + filledQty + "/" + qty + " history=" + history; }
    }

    public static void main(String[] args) {
        Order o1 = new Order("ORD-1", 1_000);
        o1.fill(400);
        o1.fill(600);
        System.out.println("[KẾT QUẢ] " + o1);
        attempt("hủy lệnh đã khớp hết", o1::cancel);

        Order o2 = new Order("ORD-2", 1_000);
        o2.fill(300);
        attempt("khớp 800 khi chỉ còn 700", () -> o2.fill(800));
        o2.cancel();
        System.out.println("[KẾT QUẢ] " + o2 + ", remaining=" + o2.remainingQty());
        attempt("khớp thêm sau khi hủy", () -> o2.fill(100));
    }

    static void attempt(String label, Runnable action) {
        try {
            action.run();
            System.out.println("[KẾT QUẢ] " + label + ": được phép (SAI)");
        } catch (IllegalStateException | IllegalArgumentException e) {
            System.out.println("[KẾT QUẢ] " + label + ": TỪ CHỐI — " + e.getMessage());
        }
    }
}
