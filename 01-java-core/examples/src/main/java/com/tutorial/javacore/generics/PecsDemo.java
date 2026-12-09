package com.tutorial.javacore.generics;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * <h2>Invariance, wildcard và PECS (Producer Extends, Consumer Super)</h2>
 *
 * <p>Xem {@code 01-java-core/03-generics-exceptions.md}, Phần 1.5 (invariance: {@code List<Integer>} không phải
 * {@code List<Number>}) và Phần 4 (4.1 method quá cứng, 4.3 PECS).
 *
 * <p>Mô hình: {@code Order} có hai loại con {@code LimitOrder}, {@code MarketOrder}.
 * <ul>
 *   <li>{@code totalNotional(Collection<? extends Order>)}: collection là <b>producer</b> — ta chỉ ĐỌC Order ra
 *       → dùng {@code extends}, nhận được cả {@code List<LimitOrder>} lẫn {@code List<MarketOrder>}.</li>
 *   <li>{@code addDefaults(Collection<? super LimitOrder>)}: collection là <b>consumer</b> — ta chỉ GHI LimitOrder
 *       vào → dùng {@code super}, nhận được {@code List<LimitOrder>}, {@code List<Order>}, {@code List<Object>}.</li>
 *   <li>{@code copy} kết hợp cả hai, giống chữ ký thật {@code Collections.copy(List<? super T>, List<? extends T>)}.</li>
 * </ul>
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.generics.PecsDemo}. Test: {@code PecsDemoTest}.
 *
 * <p><b>Kết quả mong đợi:</b> tính được tổng giá trị cho cả list LimitOrder và MarketOrder; ghi được LimitOrder
 * vào {@code List<Order>}; copy từ {@code List<LimitOrder>} sang {@code List<Object>}.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi tham số {@code totalNotional} thành {@code Collection<Order>}: dòng gọi với {@code limits} lỗi compile
 *       vì generic bất biến (invariant).</li>
 *   <li>Trong {@code totalNotional}, thử {@code orders.add(new LimitOrder(...))}: lỗi compile — compiler không biết
 *       collection thật là List của loại con nào, nên cấm ghi (chỉ ghi được {@code null}).</li>
 *   <li>Trong {@code addDefaults}, thử {@code LimitOrder o = sink.iterator().next()}: lỗi compile — đọc từ
 *       {@code ? super} chỉ nhận được {@code Object}.</li>
 *   <li>Bỏ comment dòng {@code Object[] arr = ...}: mảng covariant nên compile được nhưng ném
 *       {@code ArrayStoreException} lúc chạy — lý do generic chọn invariance.</li>
 * </ol>
 */
public class PecsDemo {

    sealed interface Order permits LimitOrder, MarketOrder {
        public int abc = 4;
        default void hello() {
            System.out.println(abc);
        }
        BigDecimal notional();
        public record Order2(String id, java.util.List<String> items) {
            public Order2 {
                items = java.util.List.copyOf(items); // gán lại tham số; field nhận bản copy bất biến
            }
        }
    }

    record LimitOrder(String symbol, long qty, BigDecimal price) implements Order {
        public BigDecimal notional() {
            return price.multiply(BigDecimal.valueOf(qty));
        }
    }

    record MarketOrder(String symbol, long qty, BigDecimal lastPrice) implements Order {
        public BigDecimal notional() {
            return lastPrice.multiply(BigDecimal.valueOf(qty));
        }
    }

    /** Producer → extends: chỉ đọc. */
    static BigDecimal totalNotional(Collection<? extends Order> orders) {
        BigDecimal total = BigDecimal.ZERO;
        for (Order o : orders) {        // đọc ra chắc chắn là Order
            total = total.add(o.notional());
        }
        return total;
    }

    /** Consumer → super: chỉ ghi. */
    static void addDefaults(Collection<? super LimitOrder> sink) {
        sink.add(new LimitOrder("VNM", 100, new BigDecimal("70000"))); // ghi LimitOrder luôn an toàn
    }

    /** Kết hợp: src sinh T, dst tiêu thụ T. */
    static <T> void copy(List<? super T> dst, List<? extends T> src) {
        for (T item : src) {
            dst.add(item);
        }
    }

    public static void main(String[] args) {
        List<LimitOrder> limits = List.of(
                new LimitOrder("FPT", 200, new BigDecimal("120000")),
                new LimitOrder("HPG", 1000, new BigDecimal("27000")));
        List<MarketOrder> markets = List.of(new MarketOrder("SSI", 500, new BigDecimal("35000")));

        System.out.println("[KẾT QUẢ] tổng giá trị LimitOrder  = " + totalNotional(limits));
        System.out.println("[KẾT QUẢ] tổng giá trị MarketOrder = " + totalNotional(markets));

        List<Order> allOrders = new ArrayList<>(markets);
        addDefaults(allOrders);         // List<Order> là "super" của LimitOrder → hợp lệ
        System.out.println("[KẾT QUẢ] List<Order> sau addDefaults: " + allOrders);

        List<Object> audit = new ArrayList<>();
        copy(audit, limits);            // T được suy ra là LimitOrder
        System.out.println("[KẾT QUẢ] copy List<LimitOrder> -> List<Object>: " + audit.size() + " phần tử");

        // Object[] arr = new String[1]; arr[0] = 1;   // compile OK, chạy: ArrayStoreException
    }
}
