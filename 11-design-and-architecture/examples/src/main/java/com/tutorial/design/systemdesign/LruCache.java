package com.tutorial.design.systemdesign;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * LRU CACHE BẰNG {@code LinkedHashMap(accessOrder = true)} + {@code removeEldestEntry}.
 *
 * <p><b>Minh họa điều gì</b>: cache thông tin mã chứng khoán (tên, biên độ, lô) có giới hạn số phần tử; đầy thì loại phần tử
 * LÂU NHẤT CHƯA ĐƯỢC DÙNG (Least Recently Used) — cùng ý tưởng với {@code allkeys-lru} của Redis.
 * <ul>
 *   <li>{@code LinkedHashMap} = HashMap + danh sách liên kết đôi qua mọi entry. Với {@code accessOrder = true}, mỗi
 *       {@code get}/{@code put} đưa entry về CUỐI danh sách → đầu danh sách luôn là entry ít được dùng gần đây nhất.</li>
 *   <li>Sau mỗi {@code put}, LinkedHashMap gọi {@code removeEldestEntry(eldest)}; trả {@code true} thì entry đầu bị xóa.</li>
 *   <li>Mọi thao tác O(1). Câu phỏng vấn "tự cài LRU" thường muốn nghe đúng cấu trúc HashMap + doubly linked list này.</li>
 * </ul>
 * Lưu ý: KHÔNG thread-safe ({@code get} cũng làm thay đổi cấu trúc vì di chuyển entry!). Production dùng Caffeine
 * (W-TinyLFU, tốt hơn LRU) qua Spring Cache.
 * Xem {@code 11-design-and-architecture/02-system-design.md}, Phần 4.1 (các tầng cache), 4.3 (Spring Cache), 4.6 (eviction của Redis).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.systemdesign.LruCache}
 * hoặc {@code java .../systemdesign/LruCache.java}. Test: {@code LruCacheTest}.
 *
 * <p><b>Kết quả mong đợi</b>: cache 3 phần tử FPT, VNM, HPG; đọc FPT (FPT thành "mới dùng"); thêm MWG → VNM bị loại, không phải FPT.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Đổi tham số thứ ba của constructor {@code super(...)} thành {@code false} (insertion order): cache thành FIFO,
 *       thêm MWG sẽ loại FPT dù vừa đọc.</li>
 *   <li>Bọc bằng {@code Collections.synchronizedMap(new LruCache<>(3))} rồi dùng từ nhiều thread: an toàn nhưng mọi get tuần tự hóa —
 *       lý do production dùng Caffeine.</li>
 * </ol>
 */
public class LruCache<K, V> extends LinkedHashMap<K, V> {

    private final int maxEntries;

    public LruCache(int maxEntries) {
        super(16, 0.75f, true);          // accessOrder = true: thứ tự theo lần TRUY CẬP gần nhất, không phải lần chèn
        this.maxEntries = maxEntries;
    }

    @Override
    protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
        return size() > maxEntries;      // vượt giới hạn → bỏ entry đầu danh sách (ít dùng gần đây nhất)
    }

    public static void main(String[] args) {
        LruCache<String, String> cache = new LruCache<>(3);
        cache.put("FPT", "FPT Corp, lô 100");
        cache.put("VNM", "Vinamilk, lô 100");
        cache.put("HPG", "Hòa Phát, lô 100");
        System.out.println("Ban đầu (cũ → mới): " + cache.keySet());

        cache.get("FPT");                 // truy cập → FPT về cuối
        System.out.println("Sau get(FPT):       " + cache.keySet());

        cache.put("MWG", "Thế Giới Di Động, lô 100");
        System.out.println("[KẾT QUẢ] Sau put(MWG): " + cache.keySet() + " -> VNM bị loại vì lâu nhất chưa dùng");
    }
}
