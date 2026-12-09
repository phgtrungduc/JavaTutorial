package com.tutorial.advanced.lease;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * HASH MODULO vs CONSISTENT HASHING: thêm một instance thì bao nhiêu custody phải "chuyển nhà"?
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/05-dong-thoi-phan-tan-partitioning-lease.md}, Phần 2:
 * 2.2 (hash modulo, bẫy {@code Math.abs}, ~80% key di chuyển khi 4 → 5), 2.3 (vòng tròn + virtual node).
 * Liên hệ dự án: {@code 14-du-an-oms/00-trinh-bay-du-an.md} mục 5.1 ({@code abs(hash) % n + 1} và giải pháp chốt
 * kết quả bằng SETNX để không phụ thuộc n).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.lease.ConsistentHashingDemo} hoặc {@code java .../ConsistentHashingDemo.java}
 *
 * <p><b>Kết quả mong đợi</b> (100.000 custody, 4 → 5 instance):
 * <ul>
 *   <li>Modulo: ~80% custody đổi instance (chỉ ~1/5 giữ nguyên).</li>
 *   <li>Consistent hashing: ~20% (≈ 1/5, đúng phần "nhường" cho instance mới).</li>
 *   <li>1 virtual node mỗi instance: tải lệch nặng (instance đông nhất gấp nhiều lần instance ít nhất);
 *       200 virtual node: lệch chỉ vài phần trăm.</li>
 *   <li>{@code Math.abs("polygenelubricants".hashCode())} vẫn ÂM; {@code Math.floorMod} thì không.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi {@code VNODES} thành 1 và chạy lại phần "di chuyển": tỷ lệ di chuyển dao động mạnh tùy vị trí instance mới.</li>
 *   <li>Bỏ {@code mix()} (dùng thẳng {@code String.hashCode()} của "ors-1#0", "ors-1#1"...): các điểm trên vòng tròn
 *       dồn cục vì hashCode của chuỗi gần giống nhau cũng gần nhau — luôn hash qua một hàm trộn bit tốt.</li>
 * </ol>
 */
public class ConsistentHashingDemo {

    static final int VNODES = 200;

    /** Bước "finalizer" của MurmurHash3: trộn bit để giá trị gần nhau tỏa đều khắp vòng tròn. */
    static int mix(int h) {
        h ^= h >>> 16; h *= 0x85ebca6b;
        h ^= h >>> 13; h *= 0xc2b2ae35;
        h ^= h >>> 16;
        return h;
    }

    static int modulo(String key, int n) { return Math.floorMod(mix(key.hashCode()), n); }

    static final class Ring {
        final TreeMap<Integer, String> ring = new TreeMap<>();
        Ring(List<String> nodes, int vnodes) {
            for (String n : nodes) for (int v = 0; v < vnodes; v++) ring.put(mix((n + "#" + v).hashCode()), n);
        }
        String nodeFor(String key) {
            SortedMap<Integer, String> tail = ring.tailMap(mix(key.hashCode()));   // đi theo chiều kim đồng hồ
            return tail.isEmpty() ? ring.firstEntry().getValue() : tail.get(tail.firstKey());
        }
    }

    static String custody(int i) { return String.format("058C%06d", i); }

    static double movedPercentModulo(int from, int to, int keys) {
        int moved = 0;
        for (int i = 0; i < keys; i++) if (modulo(custody(i), from) != modulo(custody(i), to)) moved++;
        return 100.0 * moved / keys;
    }

    static double movedPercentRing(int from, int to, int keys, int vnodes) {
        Ring before = new Ring(nodes(from), vnodes), after = new Ring(nodes(to), vnodes);
        int moved = 0;
        for (int i = 0; i < keys; i++) if (!before.nodeFor(custody(i)).equals(after.nodeFor(custody(i)))) moved++;
        return 100.0 * moved / keys;
    }

    /** Tỷ lệ (số key của instance đông nhất) / (số key của instance ít nhất). */
    static double imbalance(int n, int keys, int vnodes) {
        Ring r = new Ring(nodes(n), vnodes);
        Map<String, Integer> count = new HashMap<>();
        for (int i = 0; i < keys; i++) count.merge(r.nodeFor(custody(i)), 1, Integer::sum);
        int max = count.values().stream().max(Integer::compare).orElse(0);
        int min = count.size() < n ? 0 : count.values().stream().min(Integer::compare).orElse(0);
        return min == 0 ? Double.POSITIVE_INFINITY : (double) max / min;
    }

    static List<String> nodes(int n) {
        return java.util.stream.IntStream.rangeClosed(1, n).mapToObj(i -> "ors-" + i).toList();
    }

    public static void main(String[] args) {
        int keys = 100_000;
        System.out.printf("[KẾT QUẢ] Modulo 4 -> 5          : %.1f%% custody đổi instance%n", movedPercentModulo(4, 5, keys));
        System.out.printf("[KẾT QUẢ] Consistent hash 4 -> 5 : %.1f%% custody đổi instance (%d vnode)%n",
                movedPercentRing(4, 5, keys, VNODES), VNODES);
        System.out.printf("[KẾT QUẢ] Lệch tải 4 instance: 1 vnode = x%.2f, %d vnode = x%.2f%n",
                imbalance(4, keys, 1), VNODES, imbalance(4, keys, VNODES));
        int h = "polygenelubricants".hashCode();
        System.out.printf("[KẾT QUẢ] hashCode=%d, Math.abs=%d (ÂM!), abs%%3=%d, floorMod=%d%n",
                h, Math.abs(h), Math.abs(h) % 3, Math.floorMod(h, 3));
    }
}
