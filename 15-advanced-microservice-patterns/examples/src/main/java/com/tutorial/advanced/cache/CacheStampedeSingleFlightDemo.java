package com.tutorial.advanced.cache;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * CACHE STAMPEDE và SINGLE-FLIGHT: 100 request cùng miss một key nóng ⇒ 100 lần đè DB; gộp lại còn 1.
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/07-du-lieu-phan-tan-cache-cqrs.md}, Phần 5:
 * 5.1 "flash sale 12h trưa" (stampede), 5.2 "Single-flight (request coalescing) trong một JVM".
 *
 * <p>Bối cảnh: 9:00 ATO, key {@code price:VNM} vừa hết TTL, 100 thread cùng hỏi giá. "DB" chỉ trả kết quả khi CẢ 100
 * thread đã đọc cache và thấy MISS (cổng {@code allArrived}) — mô phỏng truy vấn DB chậm hơn tốc độ request đổ vào,
 * và làm kết quả tất định: ở bản ngây thơ không thread nào kịp thấy cache được điền.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.cache.CacheStampedeSingleFlightDemo} hoặc {@code java .../CacheStampedeSingleFlightDemo.java}
 *
 * <p><b>Kết quả mong đợi:</b> ngây thơ (get → miss → load → put): 100 lần truy vấn DB. Single-flight: đúng 1 lần,
 * 99 thread còn lại chờ chung một {@link CompletableFuture}.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code SingleFlight.load}, chuyển {@code inFlight.remove(key, mine)} lên TRƯỚC {@code mine.complete(v)}:
 *       vẫn đúng ở đây, nhưng nếu loader quên put vào cache thì thread đến muộn sẽ nạp lại — hiểu vì sao loader phải
 *       điền cache trước khi gỡ in-flight.</li>
 *   <li>Cho loader ném exception: mọi thread đang chờ nhận cùng lỗi ngay (không treo) nhờ {@code completeExceptionally}.</li>
 *   <li>Single-flight chỉ gộp trong MỘT JVM: 20 instance CoreGW vẫn tạo 20 lần nạp. Muốn ít hơn cần lock phân tán hoặc
 *       XFetch/stale-while-revalidate (5.3, 5.4).</li>
 * </ol>
 */
public class CacheStampedeSingleFlightDemo {

    static final class SingleFlight<K, V> {
        private final Map<K, CompletableFuture<V>> inFlight = new ConcurrentHashMap<>();

        V load(K key, Supplier<V> loader) {
            CompletableFuture<V> mine = new CompletableFuture<>();
            CompletableFuture<V> existing = inFlight.putIfAbsent(key, mine);
            if (existing != null) return existing.join();        // đã có người đi nạp: chờ chung kết quả
            try {
                V v = loader.get();
                mine.complete(v);
                return v;
            } catch (RuntimeException ex) {
                mine.completeExceptionally(ex);
                throw ex;
            } finally {
                inFlight.remove(key, mine);
            }
        }
    }

    static final class PriceService {
        final Map<String, Long> cache = new ConcurrentHashMap<>();
        final AtomicInteger dbQueries = new AtomicInteger();
        final SingleFlight<String, Long> singleFlight = new SingleFlight<>();
        final CountDownLatch allArrived;
        final boolean useSingleFlight;

        PriceService(int callers, boolean useSingleFlight) {
            this.allArrived = new CountDownLatch(callers);
            this.useSingleFlight = useSingleFlight;
        }

        long loadFromDb(String key) {
            dbQueries.incrementAndGet();
            try { allArrived.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            cache.put(key, 60_000L);                             // điền cache TRƯỚC khi gỡ in-flight
            return 60_000L;
        }

        long getPrice(String key) {
            Long cached = cache.get(key);
            if (cached != null) return cached;
            allArrived.countDown();                              // đã xác nhận MISS (cổng chỉ mở khi cả 100 cùng miss)
            if (!useSingleFlight) return loadFromDb(key);        // mỗi thread miss tự đi nạp
            return singleFlight.load(key, () -> {
                Long again = cache.get(key);                     // kiểm tra lại: có thể vừa được điền xong
                return again != null ? again : loadFromDb(key);
            });
        }
    }

    static int run(boolean useSingleFlight, int callers) throws InterruptedException {
        PriceService svc = new PriceService(callers, useSingleFlight);
        ExecutorService pool = Executors.newFixedThreadPool(callers);
        for (int i = 0; i < callers; i++) pool.submit(() -> svc.getPrice("price:VNM"));
        pool.shutdown();
        pool.awaitTermination(30, TimeUnit.SECONDS);
        return svc.dbQueries.get();
    }

    public static void main(String[] args) throws Exception {
        System.out.println("[KẾT QUẢ] Cache-aside ngây thơ: " + run(false, 100) + " truy vấn DB cho 100 request -> STAMPEDE");
        System.out.println("[KẾT QUẢ] Single-flight       : " + run(true, 100) + " truy vấn DB cho 100 request");
    }
}
