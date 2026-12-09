package com.tutorial.design.systemdesign;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * CONSISTENT HASHING VỚI VIRTUAL NODES — VÀ SO SÁNH VỚI {@code hash % N}.
 *
 * <p><b>Minh họa điều gì</b>: phân tài khoản về các node cache/shard. Với {@code hash(key) % N}, thêm một node (N=3 → 4) làm
 * khoảng 3/4 số key đổi node → cache miss hàng loạt / phải di chuyển gần hết dữ liệu. Consistent hashing:
 * <ol>
 *   <li>Đặt node lên một vòng tròn giá trị hash (ở đây: 64 bit đầu của MD5, lưu trong {@code TreeMap}).</li>
 *   <li>Key thuộc về node đầu tiên đi THEO CHIỀU KIM ĐỒNG HỒ từ vị trí hash của key ({@code tailMap}, hết vòng thì quay về đầu).</li>
 *   <li>Thêm/bớt một node chỉ ảnh hưởng các key nằm trên cung của node đó → chỉ ~1/N key di chuyển.</li>
 *   <li><b>Virtual nodes</b>: mỗi node vật lý đặt nhiều điểm trên vòng ("node-A#0".."node-A#149") để cung chia đều hơn;
 *       có thể cho node mạnh nhiều virtual node hơn (trọng số).</li>
 * </ol>
 * Dùng trong: Cassandra/DynamoDB (partition), Redis Cluster dùng biến thể 16384 hash slot, load balancer sticky theo key.
 * Xem {@code 11-design-and-architecture/02-system-design.md}, Phần 6.3 ("Consistent hashing hoạt động thế nào?") và 3.3.
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.systemdesign.ConsistentHashRing}
 * hoặc {@code java .../systemdesign/ConsistentHashRing.java}. Test: {@code ConsistentHashRingTest}.
 *
 * <p><b>Kết quả mong đợi</b>: 100.000 key chia khá đều cho 3 node (mỗi node ~33%); thêm node thứ 4: consistent hashing di chuyển
 * ~25% key, còn {@code % N} di chuyển ~75%.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Đặt {@code VIRTUAL_NODES = 1}: phân bố lệch hẳn (có node gánh 50–60% key) — lý do phải có virtual node.</li>
 *   <li>Gọi {@code removeNode("node-B")}: chỉ các key của node-B chuyển đi, key của node khác giữ nguyên.</li>
 *   <li>Thay MD5 bằng {@code key.hashCode()}: String.hashCode phân bố kém cho chuỗi gần giống nhau ("ACC-1", "ACC-2"...),
 *       phân bố lệch rõ.</li>
 * </ol>
 */
public class ConsistentHashRing {

    static final int VIRTUAL_NODES = 150;

    private final TreeMap<Long, String> ring = new TreeMap<>();
    private final int virtualNodes;

    public ConsistentHashRing(Collection<String> nodes, int virtualNodes) {
        this.virtualNodes = virtualNodes;
        nodes.forEach(this::addNode);
    }

    public void addNode(String node) {
        for (int i = 0; i < virtualNodes; i++) ring.put(hash(node + "#" + i), node);
    }

    public void removeNode(String node) {
        for (int i = 0; i < virtualNodes; i++) ring.remove(hash(node + "#" + i));
    }

    /** Node phụ trách key: điểm đầu tiên trên vòng có hash >= hash(key); không có thì quay về điểm đầu vòng. */
    public String nodeFor(String key) {
        if (ring.isEmpty()) throw new IllegalStateException("Vòng hash rỗng");
        SortedMap<Long, String> tail = ring.tailMap(hash(key));
        return tail.isEmpty() ? ring.firstEntry().getValue() : tail.get(tail.firstKey());
    }

    /** 64 bit đầu của MD5 — phân bố đều, ổn định giữa các JVM (khác với Object.hashCode). */
    static long hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8));
            long h = 0;
            for (int i = 0; i < 8; i++) h = (h << 8) | (d[i] & 0xFF);
            return h;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);   // MD5 luôn có trong mọi JDK
        }
    }

    static String moduloNode(String key, List<String> nodes) {
        return nodes.get(Math.floorMod(hash(key), nodes.size()));
    }

    public static void main(String[] args) {
        List<String> nodes = new ArrayList<>(List.of("node-A", "node-B", "node-C"));
        List<String> keys = new ArrayList<>();
        for (int i = 0; i < 100_000; i++) keys.add("ACC-" + i);

        ConsistentHashRing ring = new ConsistentHashRing(nodes, VIRTUAL_NODES);
        Map<String, String> before = new HashMap<>(), beforeMod = new HashMap<>();
        Map<String, Integer> load = new TreeMap<>();
        for (String k : keys) {
            String n = ring.nodeFor(k);
            before.put(k, n);
            beforeMod.put(k, moduloNode(k, nodes));
            load.merge(n, 1, Integer::sum);
        }
        System.out.println("[KẾT QUẢ] Phân bố 100.000 key trên 3 node (" + VIRTUAL_NODES + " virtual node/node): " + load);

        ring.addNode("node-D");
        nodes.add("node-D");
        long movedRing = keys.stream().filter(k -> !ring.nodeFor(k).equals(before.get(k))).count();
        long movedMod = keys.stream().filter(k -> !moduloNode(k, nodes).equals(beforeMod.get(k))).count();
        System.out.printf("[KẾT QUẢ] Thêm node-D: consistent hashing di chuyển %.1f%% key (lý tưởng 25%%), hash %% N di chuyển %.1f%%%n",
                movedRing * 100.0 / keys.size(), movedMod * 100.0 / keys.size());
    }
}
