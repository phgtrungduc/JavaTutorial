package com.tutorial.javacore.modern;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * <h2>Collectors: groupingBy (+ downstream), partitioningBy, và các bẫy của toMap</h2>
 *
 * <p>Xem {@code 01-java-core/04-java8-den-21-features.md}, Phần 5 (5.1 groupingBy, 5.2 partitioningBy,
 * 5.3 toMap: collector có nhiều bẫy nhất).
 *
 * <p>Dữ liệu: danh sách lệnh khớp (fill) trong ngày. Các câu hỏi nghiệp vụ:
 * <ul>
 *   <li>Tổng khối lượng khớp theo mã → {@code groupingBy(symbol, summingLong(qty))}.</li>
 *   <li>Danh sách id lệnh theo mã, sắp xếp theo mã → {@code groupingBy(symbol, TreeMap::new, mapping(id, toList()))}.</li>
 *   <li>Chia lệnh lớn/nhỏ → {@code partitioningBy} (luôn có đủ 2 key true/false, kể cả khi rỗng).</li>
 *   <li>Map mã → giá khớp cuối: {@code toMap} 2 tham số NÉM {@code IllegalStateException} khi trùng key;
 *       phải truyền merge function. Ngoài ra value {@code null} làm toMap ném NPE.</li>
 * </ul>
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.modern.CollectorsDemo}. Test: {@code ModernJavaDemoTest}.
 *
 * <p><b>Kết quả mong đợi:</b> tổng theo mã {@code {FPT=300, HPG=1000, VNM=600}} (thứ tự HashMap có thể khác);
 * toMap không merge → "Duplicate key VNM"; có merge → giữ giá mới nhất.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Bỏ {@code TreeMap::new} trong {@code idsBySymbol}: thứ tự key thành thứ tự của HashMap.</li>
 *   <li>Đổi merge function {@code (oldP, newP) -> newP} thành {@code (oldP, newP) -> oldP}: giữ giá khớp ĐẦU tiên.</li>
 *   <li>Thêm một fill có {@code price = null} rồi gọi {@code lastPriceBySymbol}: NPE từ {@code HashMap.merge} — toMap
 *       không chấp nhận value null, khác với {@code groupingBy}.</li>
 *   <li>So sánh với LINQ: {@code groupingBy} ~ {@code GroupBy}, {@code toMap} ~ {@code ToDictionary} (cũng ném khi trùng key).</li>
 * </ol>
 */
public class CollectorsDemo {

    record Fill(String orderId, String symbol, long qty, BigDecimal price) {}

    static final List<Fill> FILLS = List.of(
            new Fill("O1", "VNM", 100, new BigDecimal("70000")),
            new Fill("O2", "FPT", 300, new BigDecimal("120000")),
            new Fill("O3", "VNM", 500, new BigDecimal("70100")),
            new Fill("O4", "HPG", 1000, new BigDecimal("27000")));

    static Map<String, Long> totalQtyBySymbol(List<Fill> fills) {
        return fills.stream().collect(Collectors.groupingBy(Fill::symbol, Collectors.summingLong(Fill::qty)));
    }

    static Map<String, List<String>> idsBySymbol(List<Fill> fills) {
        return fills.stream().collect(Collectors.groupingBy(
                Fill::symbol,
                TreeMap::new,                                           // map factory: key được sắp xếp
                Collectors.mapping(Fill::orderId, Collectors.toList()))); // downstream: chỉ lấy id
    }

    static Map<Boolean, List<String>> bigVsSmall(List<Fill> fills) {
        return fills.stream().collect(Collectors.partitioningBy(
                f -> f.qty() >= 500, Collectors.mapping(Fill::orderId, Collectors.toList())));
    }

    static Map<String, BigDecimal> lastPriceNoMerge(List<Fill> fills) {
        return fills.stream().collect(Collectors.toMap(Fill::symbol, Fill::price)); // trùng key → ném
    }

    static Map<String, BigDecimal> lastPriceBySymbol(List<Fill> fills) {
        return fills.stream().collect(Collectors.toMap(Fill::symbol, Fill::price, (oldP, newP) -> newP));
    }

    public static void main(String[] args) {
        System.out.println("[KẾT QUẢ] tổng KL theo mã     : " + totalQtyBySymbol(FILLS));
        System.out.println("[KẾT QUẢ] id lệnh theo mã     : " + idsBySymbol(FILLS));
        System.out.println("[KẾT QUẢ] lớn(true)/nhỏ(false): " + bigVsSmall(FILLS));
        try {
            lastPriceNoMerge(FILLS);
        } catch (IllegalStateException e) {
            System.out.println("[KẾT QUẢ] toMap không merge  : " + e.getMessage());
        }
        System.out.println("[KẾT QUẢ] toMap có merge      : " + lastPriceBySymbol(FILLS));
    }
}
