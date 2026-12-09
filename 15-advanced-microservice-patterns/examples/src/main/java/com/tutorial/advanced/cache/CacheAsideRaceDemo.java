package com.tutorial.advanced.cache;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;

/**
 * RACE "STALE SET" CỦA CACHE-ASIDE: reader chậm ghi giá trị cũ vào cache SAU khi writer đã xóa cache.
 * Sửa bằng version: writer đẩy bản mới kèm version, cache chỉ nhận bản có version lớn hơn.
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/07-du-lieu-phan-tan-cache-cqrs.md}, Phần 4:
 * 4.2 "race condition kinh điển của cache-aside", 4.5 "version — chỉ ghi vào cache nếu mới hơn"
 * (lưu ý trong 4.5: version chỉ có tác dụng khi writer PUT bản mới thay vì DEL).
 *
 * <p>Bối cảnh: giá tham chiếu của mã VNM trong cache. Ban đầu DB = 100 (version 1), cache trống.
 * Hai {@link CountDownLatch} ép timeline xảy ra đúng thứ tự xấu nhất — tất định 100%:
 * <pre>
 * Reader R: miss ── đọc DB → 100 (v1) ──────(bị chậm: GC pause)────────────── SET cache = 100
 * Writer W:                         UPDATE DB = 80 (v2) ─ COMMIT ─ DEL cache
 * </pre>
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.cache.CacheAsideRaceDemo} hoặc {@code java .../CacheAsideRaceDemo.java}
 *
 * <p><b>Kết quả mong đợi:</b> bản ngây thơ: DB = 80, cache = 100 (sai tới khi hết TTL). Bản version: cache = 80 (v2),
 * lệnh set của reader chậm mang v1 bị từ chối.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Ở bản version, cho writer DEL cache thay vì {@code putIfNewer}: cache trống nên reader chậm lại set được 100 —
 *       đúng cảnh báo trong 4.5.</li>
 *   <li>Bỏ {@code writerDone.await()} trong reader: race không còn được ép, đa số lần chạy cho kết quả đúng — đó là lý
 *       do bug này hiếm gặp trên máy dev nhưng xảy ra hằng ngày với key nóng ở production.</li>
 * </ol>
 */
public class CacheAsideRaceDemo {

    record Versioned(long price, long version) {}

    static final class Db {
        volatile Versioned row = new Versioned(100, 1);
        synchronized Versioned update(long price) { row = new Versioned(price, row.version() + 1); return row; }
    }

    static final class Cache {
        final Map<String, Versioned> map = new ConcurrentHashMap<>();
        void set(String k, Versioned v) { map.put(k, v); }
        void delete(String k) { map.remove(k); }
        /** Tương đương script Lua SET_IF_NEWER: so version và ghi NGUYÊN TỬ (compute khóa theo key). */
        boolean putIfNewer(String k, Versioned v) {
            Versioned after = map.compute(k, (key, cur) -> cur != null && cur.version() >= v.version() ? cur : v);
            return after == v;
        }
    }

    /** Chạy timeline xấu nhất; trả giá trị cuối cùng trong cache. */
    static Versioned run(boolean useVersion) throws InterruptedException {
        Db db = new Db();
        Cache cache = new Cache();
        String key = "price:VNM";
        CountDownLatch readerReadDb = new CountDownLatch(1), writerDone = new CountDownLatch(1);

        Thread reader = new Thread(() -> {
            if (cache.map.get(key) == null) {                    // miss
                Versioned fromDb = db.row;                       // đọc được 100 (v1)
                readerReadDb.countDown();
                awaitQuietly(writerDone);                        // "GC pause": writer chạy xong trong lúc này
                if (useVersion) cache.putIfNewer(key, fromDb); else cache.set(key, fromDb);
            }
        }, "reader");
        reader.start();

        readerReadDb.await();
        Versioned updated = db.update(80);                       // UPDATE + COMMIT
        if (useVersion) cache.putIfNewer(key, updated);          // sau commit: đẩy bản mới kèm version
        else cache.delete(key);                                  // sau commit: xóa cache (đang trống — vô tác dụng)
        writerDone.countDown();
        reader.join();
        return cache.map.get(key);
    }

    static void awaitQuietly(CountDownLatch l) {
        try { l.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    public static void main(String[] args) throws Exception {
        System.out.println("[KẾT QUẢ] Cache-aside ngây thơ (DEL sau commit): DB = 80, cache = " + run(false) + " -> STALE");
        System.out.println("[KẾT QUẢ] Put-if-newer theo version          : DB = 80, cache = " + run(true) + " -> đúng");
    }
}
