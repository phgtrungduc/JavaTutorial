package com.tutorial.javacore.collections;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * <h2>LRU cache trong 10 dòng với LinkedHashMap(accessOrder = true)</h2>
 *
 * <p>Xem {@code 01-java-core/02-collections-framework.md}, Phần 4 (4.2 HashMap cộng chuỗi liên kết,
 * 4.3 làm LRU cache trong 10 dòng, 4.4 lưu ý khi dùng thật).
 *
 * <p>LinkedHashMap có thêm một danh sách liên kết đôi xuyên qua các entry. Với {@code accessOrder = true},
 * mỗi lần {@code get}/{@code put} một key, entry đó bị chuyển xuống cuối danh sách → đầu danh sách luôn là
 * entry lâu nhất không được dùng. Override {@code removeEldestEntry} để tự xóa đầu danh sách khi vượt sức chứa.
 * Bối cảnh: cache giá tham chiếu (reference price) của vài mã hay giao dịch nhất.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.collections.LruCacheDemo}. Test: {@code CollectionsDemoTest}.
 *
 * <p><b>Kết quả mong đợi:</b> sức chứa 3; put VNM, FPT, HPG; get VNM (VNM thành "mới dùng"); put SSI →
 * FPT bị loại (lâu nhất không dùng), còn [HPG, VNM, SSI].
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi {@code accessOrder} thành {@code false}: thành cache FIFO, VNM bị loại dù vừa được đọc.</li>
 *   <li>Bỏ dòng {@code cache.get("VNM")}: VNM là cũ nhất nên bị loại thay FPT.</li>
 *   <li>Cho 2 thread cùng get/put: LinkedHashMap không thread-safe, và với accessOrder thì ngay cả {@code get}
 *       cũng sửa cấu trúc. Production nên dùng Caffeine thay vì tự viết (xem 4.4).</li>
 * </ol>
 */
public class LruCacheDemo {

    static final class LruCache<K, V> extends LinkedHashMap<K, V> {
        private final int capacity;

        LruCache(int capacity) {
            super(16, 0.75f, true); // tham số thứ 3 = accessOrder: true = thứ tự truy cập, false = thứ tự chèn
            this.capacity = capacity;
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
            return size() > capacity; // được gọi sau mỗi put; true → xóa entry đầu danh sách
        }
    }

    public static void main(String[] args) {
        LruCache<String, Long> cache = new LruCache<>(3);
        cache.put("VNM", 70_000L);
        cache.put("FPT", 120_000L);
        cache.put("HPG", 27_000L);
        System.out.println("sau 3 put           : " + cache.keySet());

        cache.get("VNM"); // VNM được "chạm" → chuyển xuống cuối
        System.out.println("sau get(VNM)        : " + cache.keySet());

        cache.put("SSI", 35_000L); // vượt sức chứa → loại entry đầu danh sách
        System.out.println("[KẾT QUẢ] sau put(SSI): " + cache.keySet() + " -> FPT bị loại vì lâu nhất không dùng");
    }
}
