package com.tutorial.javacore.modern;

import java.util.List;
import java.util.stream.Stream;

/**
 * <h2>Stream lazy, xử lý theo từng phần tử (vertical), short-circuit, và chỉ dùng được một lần</h2>
 *
 * <p>Xem {@code 01-java-core/04-java8-den-21-features.md}, Phần 4 (4.2 mô hình pipeline, 4.3 năm đặc điểm phải nhớ,
 * 4.4 phân loại operation).
 *
 * <p>Intermediate operation ({@code filter}, {@code map}, {@code peek}...) chỉ <b>xếp hàng</b> công việc; không có gì chạy
 * cho tới khi gọi terminal operation ({@code toList}, {@code findFirst}, {@code count}...). Khi chạy, mỗi phần tử đi
 * hết pipeline rồi mới tới phần tử sau (không phải "filter hết rồi mới map hết"), nên {@code findFirst}/{@code limit}
 * có thể dừng sớm mà không đụng tới phần còn lại.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.modern.StreamLazinessDemo}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ol>
 *   <li>Tạo pipeline không terminal → không in dòng "filter" nào.</li>
 *   <li>{@code findFirst} lệnh mua lớn đầu tiên: log xen kẽ filter/map theo từng lệnh, dừng ngay ở lệnh khớp (O3),
 *       O4, O5 không được kiểm tra.</li>
 *   <li>Stream vô hạn {@code Stream.iterate} + {@code limit} vẫn kết thúc.</li>
 *   <li>Dùng lại stream → {@code IllegalStateException: stream has already been operated upon or closed}.</li>
 * </ol>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Thêm {@code .sorted(...)} trước {@code findFirst}: sorted là stateful, phải nuốt HẾT phần tử trước khi nhả ra →
 *       mọi lệnh đều bị filter, short-circuit mất tác dụng.</li>
 *   <li>Đổi {@code findFirst} thành {@code toList()}: tất cả 5 lệnh đều đi qua filter.</li>
 *   <li>Bỏ {@code limit(5)} ở stream vô hạn: chương trình chạy mãi (Ctrl+C để dừng).</li>
 *   <li>Đổi {@code count()} trên {@code List.of(...).stream().peek(...)}: từ Java 9, count có thể bỏ qua pipeline khi
 *       biết trước kích thước → peek KHÔNG in gì. Đừng đặt logic quan trọng trong peek.</li>
 * </ol>
 */
public class StreamLazinessDemo {

    record Order(String id, String side, long qty) {}

    static final List<Order> ORDERS = List.of(
            new Order("O1", "SELL", 5_000),
            new Order("O2", "BUY", 100),
            new Order("O3", "BUY", 10_000),
            new Order("O4", "BUY", 20_000),
            new Order("O5", "SELL", 1_000));

    public static void main(String[] args) {
        System.out.println("=== 1. Không có terminal operation ===");
        Stream<Order> pipeline = ORDERS.stream().filter(o -> {
            System.out.println("   filter " + o.id());
            return o.side().equals("BUY");
        });
        System.out.println("[KẾT QUẢ] đã tạo pipeline nhưng chưa có dòng 'filter' nào -> lazy");

        System.out.println("\n=== 2. findFirst: xử lý từng phần tử và dừng sớm ===");
        var firstBigBuy = ORDERS.stream()
                .filter(o -> {
                    System.out.println("   filter " + o.id());
                    return o.side().equals("BUY") && o.qty() >= 10_000;
                })
                .map(o -> {
                    System.out.println("   map    " + o.id());
                    return o.id() + " x " + o.qty();
                })
                .findFirst();
        System.out.println("[KẾT QUẢ] " + firstBigBuy.orElse("không có") + " -> O4, O5 không được kiểm tra");

        System.out.println("\n=== 3. Stream vô hạn + limit ===");
        List<Long> priceSteps = Stream.iterate(70_000L, p -> p + 100).limit(5).toList();
        System.out.println("[KẾT QUẢ] 5 bước giá: " + priceSteps);

        System.out.println("\n=== 4. Stream chỉ dùng một lần ===");
        System.out.println("count lần 1 (giờ pipeline ở mục 1 mới thật sự chạy): " + pipeline.count());
        try {
            pipeline.count();
        } catch (IllegalStateException e) {
            System.out.println("[KẾT QUẢ] dùng lại stream -> " + e.getMessage());
        }
    }
}
