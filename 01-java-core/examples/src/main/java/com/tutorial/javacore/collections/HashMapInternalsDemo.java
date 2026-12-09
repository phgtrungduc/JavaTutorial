package com.tutorial.javacore.collections;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * <h2>HashMap internals: tính bucket, collision, treeify, thứ tự duyệt</h2>
 *
 * <p>Xem {@code 01-java-core/02-collections-framework.md}, Phần 3 (3.3 hàm hash và phép AND,
 * 3.6 Treeify, 3.11 duyệt map) và Phần 4.1 (HashMap không giữ thứ tự).
 *
 * <p>Ba thí nghiệm:
 * <ol>
 *   <li><b>Tính bucket bằng tay</b> đúng như {@code HashMap.hash()}: {@code (h ^ (h >>> 16)) & (n - 1)}.
 *       Chuỗi {@code "Aa"} và {@code "BB"} có cùng hashCode (2112) → collision thật, không phải bịa.</li>
 *   <li><b>Treeify</b>: khi một bucket có &gt; 8 phần tử (và table ≥ 64), HashMap đổi list thành cây đỏ-đen.
 *       Cây tìm nhanh O(log n) chỉ khi key <b>Comparable</b>; nếu không, khi hash trùng hết, nó phải duyệt
 *       cả cây → gần O(n). Ta cho mọi key cùng hashCode rồi đo thời gian tra cứu cho hai loại key.</li>
 *   <li><b>Thứ tự duyệt</b>: HashMap theo thứ tự bucket (trông như ngẫu nhiên), LinkedHashMap theo thứ tự chèn,
 *       TreeMap theo thứ tự key.</li>
 * </ol>
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.collections.HashMapInternalsDemo}
 *
 * <p><b>Kết quả mong đợi:</b> "Aa" và "BB" cùng bucket; tra cứu với key Comparable nhanh hơn rõ rệt
 * (thường vài lần đến vài chục lần, tăng theo N) so với key không Comparable khi hash trùng hết; thứ tự duyệt khác nhau
 * giữa ba loại map. Số đo thời gian khác nhau tùy máy.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Sửa {@code hashCode()} của hai key class thành {@code Integer.hashCode(id)}: collision biến mất, hai loại
 *       key nhanh như nhau → treeify chỉ là "phao cứu sinh" khi hash tệ, không thay được hashCode tốt.</li>
 *   <li>Đổi {@code N} từ 5_000 lên 20_000: key không Comparable chậm đi khoảng 16 lần (O(n) mỗi lần tra × n lần tra).</li>
 *   <li>Thêm key {@code "AaAa"}, {@code "BBBB"}, {@code "AaBB"}, {@code "BBAa"}: cả bốn cùng hashCode — đây là cơ sở
 *       của tấn công "hash flooding" mà treeify Java 8 được thiết kế để giảm thiểu.</li>
 * </ol>
 */
public class HashMapInternalsDemo {

    static final int N = 5_000;

    /** Mô phỏng đúng cách HashMap tính index bucket (table size n luôn là lũy thừa của 2). */
    static int bucketIndex(Object key, int tableSize) {
        int h = key.hashCode();
        int spread = h ^ (h >>> 16);   // trộn 16 bit cao xuống thấp để bit cao cũng ảnh hưởng tới index
        return spread & (tableSize - 1); // tương đương spread % tableSize nhưng nhanh hơn
    }

    /** Key tệ: hashCode luôn 42, KHÔNG Comparable. */
    record PlainKey(int id) {
        @Override
        public int hashCode() {
            return 42;
        }
    }

    /** Key tệ y hệt nhưng Comparable → cây đỏ-đen sắp xếp được theo compareTo. */
    record ComparableKey(int id) implements Comparable<ComparableKey> {
        @Override
        public int hashCode() {
            return 42;
        }

        @Override
        public int compareTo(ComparableKey o) {
            return Integer.compare(id, o.id);
        }
    }

    static long timeLookups(Map<Object, Integer> map, List<Object> keys) {
        long t0 = System.nanoTime();
        long sum = 0;
        for (Object k : keys) {
            sum += map.get(k);
        }
        if (sum < 0) System.out.println(sum); // dùng sum để JIT không bỏ vòng lặp
        return (System.nanoTime() - t0) / 1_000_000;
    }

    static long fillAndMeasure(java.util.function.IntFunction<Object> keyFactory) {
        Map<Object, Integer> map = new HashMap<>();
        List<Object> keys = new java.util.ArrayList<>();
        for (int i = 0; i < N; i++) {
            Object k = keyFactory.apply(i);
            map.put(k, i);
            keys.add(k);
        }
        timeLookups(map, keys);           // lượt warm-up
        return timeLookups(map, keys);
    }

    public static void main(String[] args) {
        System.out.println("=== 1. Tính bucket (table size 16) ===");
        for (String k : List.of("VNM", "FPT", "Aa", "BB")) {
            System.out.printf("key=%-4s hashCode=%-8d bucket=%d%n", k, k.hashCode(), bucketIndex(k, 16));
        }
        System.out.println("[KẾT QUẢ] 'Aa' và 'BB' cùng hashCode → cùng bucket → phải dùng equals để phân biệt");

        System.out.println("\n=== 2. Treeify: " + N + " key cùng hashCode = 42 ===");
        long plainMs = fillAndMeasure(PlainKey::new);
        long comparableMs = fillAndMeasure(ComparableKey::new);
        System.out.printf("[KẾT QUẢ] tra %d key: không Comparable = %d ms, Comparable = %d ms%n",
                N, plainMs, comparableMs);
        System.out.println("           -> cây đỏ-đen chỉ tìm O(log n) khi so sánh được key; không thì phải duyệt cả cây");

        System.out.println("\n=== 3. Thứ tự duyệt ===");
        List<String> symbols = List.of("VNM", "HPG", "FPT", "ACB", "SSI", "MWG");
        Map<String, Integer> hash = new HashMap<>();
        Map<String, Integer> linked = new LinkedHashMap<>();
        Map<String, Integer> tree = new TreeMap<>();
        for (String s : symbols) {
            hash.put(s, 0);
            linked.put(s, 0);
            tree.put(s, 0);
        }
        System.out.println("thứ tự chèn  : " + symbols);
        System.out.println("HashMap      : " + hash.keySet() + "  (theo bucket, đừng dựa vào)");
        System.out.println("LinkedHashMap: " + linked.keySet() + "  (theo thứ tự chèn)");
        System.out.println("TreeMap      : " + tree.keySet() + "  (theo thứ tự key)");
    }
}
