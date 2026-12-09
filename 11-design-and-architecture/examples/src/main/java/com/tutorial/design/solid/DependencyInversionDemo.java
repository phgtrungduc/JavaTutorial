package com.tutorial.design.solid;

import java.util.ArrayList;
import java.util.List;

/**
 * SINGLE RESPONSIBILITY + DEPENDENCY INVERSION: SERVICE ĐẶT LỆNH KHÔNG TỰ {@code new} HẠ TẦNG.
 *
 * <p><b>Minh họa điều gì</b>:
 * <ol>
 *   <li>{@code GodOrderService} (bản xấu): một class vừa kiểm tra, vừa lưu DB, vừa gửi SMS, và tự {@code new}
 *       {@code SmsGatewayClient} → nhiều lý do để thay đổi (vi phạm SRP), không test được nếu không gửi SMS thật,
 *       nghiệp vụ phụ thuộc trực tiếp vào hạ tầng (vi phạm DIP).</li>
 *   <li>{@code PlaceOrderService} (bản tốt): chỉ điều phối nghiệp vụ; phụ thuộc vào hai PORT do chính tầng nghiệp vụ định
 *       nghĩa ({@code OrderRepository}, {@code NotificationPort}); adapter hạ tầng implement port. Test chỉ cần truyền
 *       fake in-memory vào constructor — không cần Spring, không cần mock framework.</li>
 * </ol>
 * "Inversion": luồng gọi lúc chạy vẫn là Service → Adapter, nhưng phụ thuộc mã nguồn (import) thì Adapter → Port (thuộc nghiệp vụ).
 * Xem {@code 11-design-and-architecture/01-solid-design-patterns-clean-code.md}, Phần 1.1 (SRP), 1.5 (DIP, IoC vs DI)
 * và Phần 7.2 (Hexagonal: ports &amp; adapters).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.solid.DependencyInversionDemo}
 *
 * <p><b>Kết quả mong đợi</b>: bản tốt chạy với adapter "thật" (in ra console) và với fake (ghi vào list để assert).
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Đổi tham số constructor của {@code PlaceOrderService} từ {@code NotificationPort} thành {@code ConsoleSmsAdapter}:
 *       vẫn "có DI" (truyền từ ngoài vào) nhưng VI PHẠM DIP — test phải dùng đúng class hạ tầng đó.</li>
 *   <li>Viết thêm {@code EmailAdapter implements NotificationPort}: đổi kênh thông báo mà không sửa {@code PlaceOrderService}.</li>
 * </ol>
 */
public class DependencyInversionDemo {

    public record Order(String id, String account, String symbol, long qty) { }

    // ---------- Bản xấu ----------
    static class SmsGatewayClient { void send(String phone, String text) { System.out.println("   [SMS THẬT] " + phone + ": " + text); } }

    static class GodOrderService {
        private final SmsGatewayClient sms = new SmsGatewayClient();   // tự new hạ tầng: không thay được, không test được
        private final List<Order> table = new ArrayList<>();           // "DB" nằm luôn trong service
        void place(Order o) {
            if (o.qty() <= 0 || o.qty() % 100 != 0) throw new IllegalArgumentException("Khối lượng phải là bội số 100");
            table.add(o);
            sms.send("0900000000", "Lệnh " + o.id() + " đã được ghi nhận");
        }
    }

    // ---------- Bản tốt: port thuộc tầng nghiệp vụ ----------
    public interface OrderRepository { void save(Order order); }
    public interface NotificationPort { void orderAccepted(Order order); }

    public static class PlaceOrderService {
        private final OrderRepository repository;
        private final NotificationPort notifier;

        public PlaceOrderService(OrderRepository repository, NotificationPort notifier) { // constructor injection
            this.repository = repository;
            this.notifier = notifier;
        }

        public void place(Order o) {
            if (o.qty() <= 0 || o.qty() % 100 != 0) throw new IllegalArgumentException("Khối lượng phải là bội số 100");
            repository.save(o);
            notifier.orderAccepted(o);
        }
    }

    // ---------- Adapter hạ tầng ----------
    static class ConsoleSmsAdapter implements NotificationPort {
        public void orderAccepted(Order o) { System.out.println("   [SMS] lệnh " + o.id() + " đã được ghi nhận"); }
    }

    public static class InMemoryOrderRepository implements OrderRepository {
        public final List<Order> saved = new ArrayList<>();
        public void save(Order order) { saved.add(order); }
    }

    public static void main(String[] args) {
        Order order = new Order("ORD-1", "ACC-9", "FPT", 1_000);

        System.out.println("=== Bản xấu: GodOrderService ===");
        new GodOrderService().place(order);
        System.out.println("-> muốn test là gửi SMS thật; muốn đổi sang email là phải sửa class nghiệp vụ.");

        System.out.println("\n=== Bản tốt, chạy với adapter 'thật' ===");
        new PlaceOrderService(new InMemoryOrderRepository(), new ConsoleSmsAdapter()).place(order);

        System.out.println("\n=== Bản tốt, chạy với fake (cách viết unit test) ===");
        InMemoryOrderRepository repo = new InMemoryOrderRepository();
        List<String> sent = new ArrayList<>();
        new PlaceOrderService(repo, o -> sent.add(o.id())).place(order);   // NotificationPort là functional interface → lambda
        System.out.println("[KẾT QUẢ] đã lưu " + repo.saved.size() + " lệnh, đã thông báo " + sent);
    }
}
