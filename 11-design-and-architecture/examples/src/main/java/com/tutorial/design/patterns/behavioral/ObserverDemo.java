package com.tutorial.design.patterns.behavioral;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * OBSERVER: KHI LỆNH KHỚP, NHIỀU BỘ PHẬN ĐƯỢC BÁO MÀ NGUỒN PHÁT KHÔNG CẦN BIẾT HỌ LÀ AI.
 *
 * <p><b>Minh họa điều gì</b>: {@code TradeEventPublisher} phát sự kiện {@code OrderFilled}. Quản lý rủi ro cập nhật sức mua,
 * bộ phận thông báo gửi push cho khách, audit ghi log. Nguồn phát chỉ biết interface {@code TradeListener} → thêm bộ phận mới
 * (ví dụ tính hoa hồng môi giới) không phải sửa nguồn phát (OCP).
 * <ul>
 *   <li>Chi tiết quan trọng khi phỏng vấn: một listener ném exception KHÔNG được làm hỏng các listener khác → publisher bắt lỗi
 *       từng listener. Danh sách listener dùng {@code CopyOnWriteArrayList} vì đăng ký/hủy ít, phát nhiều, và an toàn khi
 *       listener tự hủy đăng ký trong lúc đang được duyệt.</li>
 *   <li>Đây là observer ĐỒNG BỘ, cùng thread. Spring có sẵn {@code ApplicationEventPublisher} + {@code @EventListener};
 *       {@code @TransactionalEventListener(phase = AFTER_COMMIT)} để chỉ báo khi transaction đã commit. Giữa các service thì
 *       dùng message broker (Kafka) — cùng ý tưởng, khác tầng.</li>
 * </ul>
 * Xem {@code 11-design-and-architecture/01-solid-design-patterns-clean-code.md}, Phần 5.2 (Observer) và Phần 8.6 (Domain Event).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.patterns.behavioral.ObserverDemo}
 * hoặc {@code java .../behavioral/ObserverDemo.java}.
 *
 * <p><b>Kết quả mong đợi</b>: sự kiện 1 tới cả 3 listener dù notification ném lỗi; sau khi hủy đăng ký audit, sự kiện 2 chỉ tới 2 listener.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Bỏ try/catch trong {@code publish}: listener notification lỗi làm audit (đăng ký sau) không bao giờ nhận được sự kiện.</li>
 *   <li>Đổi {@code CopyOnWriteArrayList} thành {@code ArrayList} và cho một listener tự {@code unsubscribe(this)} trong
 *       {@code onFilled}: ném {@code ConcurrentModificationException}.</li>
 * </ol>
 */
public class ObserverDemo {

    public record OrderFilled(String orderId, String account, String symbol, long qty, long price) { }

    @FunctionalInterface
    public interface TradeListener { void onFilled(OrderFilled event); }

    public static class TradeEventPublisher {
        private final List<TradeListener> listeners = new CopyOnWriteArrayList<>();

        public void subscribe(TradeListener l) { listeners.add(l); }
        public void unsubscribe(TradeListener l) { listeners.remove(l); }

        public int publish(OrderFilled event) {
            int delivered = 0;
            for (TradeListener l : listeners) {
                try {
                    l.onFilled(event);
                    delivered++;
                } catch (RuntimeException e) {           // cô lập lỗi: một listener hỏng không kéo theo listener khác
                    System.out.println("   [publisher] listener lỗi, bỏ qua: " + e.getMessage());
                }
            }
            return delivered;
        }
    }

    public static void main(String[] args) {
        TradeEventPublisher publisher = new TradeEventPublisher();
        publisher.subscribe(e -> System.out.println("   [risk] trừ sức mua " + e.account() + ": " + e.qty() * e.price()));
        publisher.subscribe(e -> { throw new IllegalStateException("push service đang bảo trì"); });
        TradeListener audit = e -> System.out.println("   [audit] " + e);
        publisher.subscribe(audit);

        int n1 = publisher.publish(new OrderFilled("ORD-1", "ACC-9", "FPT", 1_000, 120_500));
        System.out.println("[KẾT QUẢ] sự kiện 1: giao thành công cho " + n1 + "/3 listener (1 lỗi được cô lập)");

        publisher.unsubscribe(audit);
        int n2 = publisher.publish(new OrderFilled("ORD-2", "ACC-9", "VNM", 200, 70_000));
        System.out.println("[KẾT QUẢ] sự kiện 2 sau khi hủy audit: " + n2 + "/2 listener nhận thành công");
    }
}
