package com.tutorial.concurrency.locks;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.concurrent.locks.StampedLock;

/**
 * NHIỀU NGƯỜI ĐỌC, ÍT NGƯỜI GHI: {@code ReentrantReadWriteLock} VÀ {@code StampedLock} (optimistic read).
 *
 * <p><b>Minh họa điều gì</b>:
 * <ol>
 *   <li>{@code PriceCache} dùng ReentrantReadWriteLock: nhiều thread đọc giá CÙNG LÚC được (read lock dùng chung),
 *       còn cập nhật giá thì độc quyền (write lock). Phần đầu demo đo: 4 reader mỗi người giữ read lock 200 ms
 *       → tổng chỉ ~200 ms (song song), chứ không phải 800 ms.</li>
 *   <li>Lock downgrading hợp lệ (đang giữ write → lấy read → nhả write) và lock UPGRADING bị cấm
 *       (đang giữ read mà gọi writeLock().lock() → tự deadlock). Demo kiểm tra bằng {@code tryLock()} để không treo.</li>
 *   <li>{@code BestBidAsk} dùng StampedLock: đọc lạc quan không khóa, ghi chép lại "stamp", đọc xong
 *       {@code validate(stamp)}; nếu có ghi xen vào thì đọc lại bằng read lock thật.</li>
 * </ol>
 * Xem {@code 03-concurrency/02-java-memory-model-locks-atomic.md}, Phần 7.1–7.3.
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 03-concurrency/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.concurrency.locks.ReadWriteLockDemo}
 *
 * <p><b>Kết quả mong đợi</b>: ~200 ms cho 4 reader; "upgrade read → write: KHÔNG được"; StampedLock: phần lớn
 * lần đọc lạc quan thành công, một số lần phải fallback do writer chen vào, và KHÔNG bao giờ thấy cặp bid/ask
 * bị "xé" (bid > ask).
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Trong {@code PriceCache.get}, đổi {@code rw.readLock()} thành {@code rw.writeLock()}: 4 reader mất ~800 ms
 *       vì giờ phải xếp hàng từng người.</li>
 *   <li>Trong {@code tryUpgrade}, thay {@code tryLock()} bằng {@code lock()}: chương trình TREO vĩnh viễn —
 *       write lock chờ mọi read lock nhả, kể cả read lock của chính mình. (Ctrl+C để thoát.)</li>
 *   <li>Trong {@code BestBidAsk.read}, bỏ khối {@code if (!sl.validate(stamp))}: thỉnh thoảng sẽ thấy bid > ask
 *       — đọc được nửa cũ nửa mới. Đây là lý do validate là bắt buộc.</li>
 * </ol>
 */
public class ReadWriteLockDemo {

    /** Cache giá theo mã chứng khoán, đọc nhiều ghi ít. */
    public static class PriceCache {
        private final Map<String, Long> prices = new HashMap<>();
        private final ReentrantReadWriteLock rw = new ReentrantReadWriteLock();

        public Long get(String symbol, long holdMs) throws InterruptedException {
            rw.readLock().lock();
            try {
                Thread.sleep(holdMs);   // giả lập đọc chậm để thấy rõ nhiều reader chạy song song
                return prices.get(symbol);
            } finally {
                rw.readLock().unlock();
            }
        }

        public void put(String symbol, long price) {
            rw.writeLock().lock();
            try { prices.put(symbol, price); } finally { rw.writeLock().unlock(); }
        }

        /** Downgrade hợp lệ: giữ write → lấy read → nhả write. Các thread khác không chen vào giữa được. */
        public long putAndRead(String symbol, long price) {
            rw.writeLock().lock();
            try {
                prices.put(symbol, price);
                rw.readLock().lock();
            } finally {
                rw.writeLock().unlock();  // giờ chỉ còn giữ read lock
            }
            try { return prices.get(symbol); } finally { rw.readLock().unlock(); }
        }

        /** Upgrade read → write KHÔNG được hỗ trợ: tryLock trả về false (lock() sẽ treo mãi). */
        public boolean tryUpgrade() {
            rw.readLock().lock();
            try {
                boolean gotWrite = rw.writeLock().tryLock();
                if (gotWrite) rw.writeLock().unlock();
                return gotWrite;
            } finally {
                rw.readLock().unlock();
            }
        }
    }

    /** Giá mua/bán tốt nhất; bất biến nghiệp vụ: bid < ask. */
    public static class BestBidAsk {
        private final StampedLock sl = new StampedLock();
        private long bid = 99, ask = 101;
        long optimisticHits, fallbacks;   // chỉ reader thread ghi hai biến này

        public void update(long newBid, long newAsk) {
            long stamp = sl.writeLock();
            try { bid = newBid; ask = newAsk; } finally { sl.unlockWrite(stamp); }
        }

        public long[] read() {
            long stamp = sl.tryOptimisticRead();   // không khóa gì cả, chỉ lấy "số phiên bản"
            long b = bid, a = ask;                 // đọc vào biến cục bộ
            if (!sl.validate(stamp)) {             // có writer chen vào → bản đọc có thể bị xé, đọc lại bằng read lock
                fallbacks++;
                stamp = sl.readLock();
                try { b = bid; a = ask; } finally { sl.unlockRead(stamp); }
            } else {
                optimisticHits++;
            }
            return new long[]{b, a};
        }
    }

    public static void main(String[] args) throws Exception {
        PriceCache cache = new PriceCache();
        cache.put("VNM", 70_000);

        Thread[] readers = new Thread[4];
        long start = System.nanoTime();
        for (int i = 0; i < readers.length; i++) {
            readers[i] = new Thread(() -> {
                try { cache.get("VNM", 200); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            });
            readers[i].start();
        }
        for (Thread r : readers) r.join();
        System.out.printf("[KẾT QUẢ] 4 reader, mỗi người giữ read lock 200 ms -> tổng %d ms (song song)%n",
                (System.nanoTime() - start) / 1_000_000);

        System.out.println("[KẾT QUẢ] downgrade write → read: đọc lại được " + cache.putAndRead("VNM", 71_000));
        System.out.println("[KẾT QUẢ] upgrade read → write: " + (cache.tryUpgrade() ? "được" : "KHÔNG được (lock() sẽ tự deadlock)"));

        BestBidAsk quote = new BestBidAsk();
        Thread writer = new Thread(() -> {
            // Giá nhảy qua lại giữa hai mức, mỗi cặp đều hợp lệ (bid < ask). Nhưng nếu đọc bid của cặp
            // (200,202) rồi đọc ask của cặp (100,102) thì thấy bid=200 > ask=102: dữ liệu bị "xé".
            for (int i = 0; i < 300_000; i++) {
                if (i % 2 == 0) quote.update(100, 102); else quote.update(200, 202);
            }
        });
        writer.start();
        long torn = 0, reads = 0;
        while (writer.isAlive()) {
            long[] q = quote.read();
            reads++;
            if (q[0] >= q[1]) torn++;
        }
        System.out.printf("[KẾT QUẢ] StampedLock: %,d lần đọc, optimistic thành công %,d, fallback %,d, bị xé (bid>=ask) %d%n",
                reads, quote.optimisticHits, quote.fallbacks, torn);
    }
}
