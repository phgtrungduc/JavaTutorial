package com.tutorial.javacore.oop;

import java.math.BigDecimal;

/**
 * <h2>Java LUÔN pass-by-value — kể cả khi truyền object</h2>
 *
 * <p>Xem {@code 01-java-core/01-oop-va-ngon-ngu-co-ban.md}, Phần 2 (2.1 hàm swap không hoạt động,
 * 2.2 quy tắc, 2.3 chứng minh khi bị hỏi).
 *
 * <p>Ý chính: khi truyền một object vào method, Java chép <b>giá trị của tham chiếu</b> (giống như
 * chép "địa chỉ nhà"). Method nhận được một bản sao địa chỉ đó, nên:
 * <ul>
 *   <li>Đi tới nhà đó và <b>sửa đồ đạc bên trong</b> (gọi setter, đổi state) → người gọi THẤY thay đổi.</li>
 *   <li><b>Gán biến tham số sang nhà khác</b> ({@code order = new Order(...)}) → chỉ đổi bản sao,
 *       người gọi KHÔNG thấy gì.</li>
 * </ul>
 * Nếu Java pass-by-reference như {@code ref} của C#, thì {@code swap} ở dưới phải hoạt động — nhưng nó không.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.oop.PassByValueDemo}
 * hoặc {@code java 01-java-core/examples/src/main/java/com/tutorial/javacore/oop/PassByValueDemo.java}.
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>Sau {@code swap}: a vẫn là ORD-1, b vẫn là ORD-2.</li>
 *   <li>Sau {@code changeState}: giá đổi thành 26000 (sửa state qua bản sao tham chiếu).</li>
 *   <li>Sau {@code reassign}: giá vẫn 26000, không phải 99999 (gán lại tham số không ảnh hưởng caller).</li>
 *   <li>Sau {@code addFee}: BigDecimal là immutable nên {@code price.add(...)} tạo object mới, caller không đổi.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code reassign}, thêm {@code order.price = ...} TRƯỚC dòng {@code order = new Order(...)}:
 *       caller sẽ thấy giá mới, vì lúc đó bản sao vẫn trỏ tới object gốc.</li>
 *   <li>Đổi {@code addFee} để trả về {@code BigDecimal} rồi gán lại ở main: đây là cách "đúng" để
 *       nhận kết quả từ method khi làm việc với kiểu immutable.</li>
 *   <li>Thử viết swap cho {@code int}: cũng không hoạt động, cùng lý do (chép giá trị).</li>
 * </ol>
 */
public class PassByValueDemo {

    /** Lệnh đặt mua — cố tình để field mutable để thấy rõ "đổi state". */
    static class Order {
        final String id;
        long price;

        Order(String id, long price) {
            this.id = id;
            this.price = price;
        }

        @Override
        public String toString() {
            return id + "@" + price;
        }
    }

    static void swap(Order x, Order y) {
        Order tmp = x;   // x, y chỉ là BẢN SAO tham chiếu của a, b
        x = y;
        y = tmp;         // đổi chỗ hai bản sao, a và b ở main không hề biết
    }

    static void changeState(Order order) {
        order.price = 26_000; // đi theo địa chỉ, sửa object thật → caller thấy
    }

    static void reassign(Order order) {
        order = new Order(order.id, 99_999); // chỉ đổi biến local "order", object gốc nguyên vẹn
    }

    static void addFee(BigDecimal price) {
        price = price.add(new BigDecimal("15")); // add() trả object MỚI; gán vào biến local
    }

    public static void main(String[] args) {
        Order a = new Order("ORD-1", 25_000);
        Order b = new Order("ORD-2", 30_000);

        swap(a, b);
        System.out.println("[KẾT QUẢ] sau swap: a=" + a + ", b=" + b
                + "  -> KHÔNG đổi chỗ: Java chép giá trị tham chiếu, không truyền 'biến'");

        changeState(a);
        System.out.println("[KẾT QUẢ] sau changeState: a=" + a
                + "  -> đổi state qua bản sao tham chiếu thì caller THẤY");

        reassign(a);
        System.out.println("[KẾT QUẢ] sau reassign: a=" + a
                + "  -> gán tham số sang object mới thì caller KHÔNG thấy");

        BigDecimal price = new BigDecimal("100");
        addFee(price);
        System.out.println("[KẾT QUẢ] sau addFee: price=" + price
                + "  -> BigDecimal immutable, phải dùng giá trị trả về");
    }
}
