package com.tutorial.design.systemdesign;

import java.time.Instant;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.LongSupplier;

/**
 * BỘ SINH ID PHÂN TÁN KIỂU SNOWFLAKE: 64 BIT = 1 BIT DẤU | 41 BIT THỜI GIAN | 10 BIT MÃ MÁY | 12 BIT SỐ THỨ TỰ.
 *
 * <p><b>Minh họa điều gì</b>: khi đã shard DB, auto-increment của từng DB không còn duy nhất toàn cục; UUIDv4 thì duy nhất nhưng
 * ngẫu nhiên (index B-tree phân mảnh, không sắp theo thời gian). Snowflake (Twitter) sinh ID:
 * <ul>
 *   <li><b>41 bit timestamp</b> (ms tính từ một epoch riêng) → ~69 năm; ID tăng dần theo thời gian → sắp xếp được, index thân thiện.</li>
 *   <li><b>10 bit workerId</b> → 1024 instance sinh ID độc lập, không cần hỏi nhau (không có điểm nghẽn tập trung).</li>
 *   <li><b>12 bit sequence</b> → 4096 ID mỗi ms mỗi instance; hết thì CHỜ sang ms kế tiếp.</li>
 *   <li><b>Đồng hồ chạy lùi</b> (NTP chỉnh giờ) là rủi ro số 1: sinh tiếp có thể trùng ID → bản này ném exception
 *       (thực tế: chờ nếu lùi ít, báo động nếu lùi nhiều).</li>
 * </ul>
 * Dùng cho mã lệnh, message ID (sắp theo thời gian), short URL. Xem {@code 11-design-and-architecture/02-system-design.md},
 * Phần 6.3 (ID toàn cục khi sharding), 9.1 (URL shortener) và 9.5 (message ID).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.systemdesign.SnowflakeIdGenerator}
 * hoặc {@code java .../systemdesign/SnowflakeIdGenerator.java}. Test: {@code SnowflakeIdGeneratorTest} (dùng đồng hồ giả).
 *
 * <p><b>Kết quả mong đợi</b>: in vài ID và phần giải mã (thời điểm, worker, sequence); 8 thread x 50.000 ID không trùng cái nào.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Bỏ {@code synchronized} ở {@code nextId()}: phần kiểm tra trùng trong {@code main} sẽ báo có ID trùng.</li>
 *   <li>Cho hai instance cùng {@code workerId} chạy song song: ID trùng — workerId phải được cấp duy nhất (từ config,
 *       ZooKeeper/etcd, hay số thứ tự pod của StatefulSet trong Kubernetes).</li>
 *   <li>Đổi {@code SEQUENCE_BITS} thành 2 (4 ID/ms): vẫn duy nhất nhưng chậm hẳn vì liên tục phải chờ sang ms mới.</li>
 * </ol>
 */
public class SnowflakeIdGenerator {

    static final long CUSTOM_EPOCH = Instant.parse("2024-01-01T00:00:00Z").toEpochMilli();
    static final int WORKER_BITS = 10, SEQUENCE_BITS = 12;
    static final long MAX_WORKER = (1L << WORKER_BITS) - 1;      // 1023
    static final long MAX_SEQUENCE = (1L << SEQUENCE_BITS) - 1;  // 4095

    private final long workerId;
    private final LongSupplier millisClock;
    private long lastMillis = -1;
    private long sequence;

    public SnowflakeIdGenerator(long workerId, LongSupplier millisClock) {
        if (workerId < 0 || workerId > MAX_WORKER) throw new IllegalArgumentException("workerId phải trong [0, " + MAX_WORKER + "]");
        this.workerId = workerId;
        this.millisClock = millisClock;
    }

    public SnowflakeIdGenerator(long workerId) { this(workerId, System::currentTimeMillis); }

    public synchronized long nextId() {
        long now = millisClock.getAsLong();
        if (now < lastMillis) {
            throw new IllegalStateException("Đồng hồ chạy lùi " + (lastMillis - now) + " ms — từ chối sinh ID để tránh trùng");
        }
        if (now == lastMillis) {
            sequence = (sequence + 1) & MAX_SEQUENCE;
            if (sequence == 0) {                                  // hết 4096 số trong ms này → chờ ms kế tiếp
                while ((now = millisClock.getAsLong()) <= lastMillis) Thread.onSpinWait();
            }
        } else {
            sequence = 0;
        }
        lastMillis = now;
        return ((now - CUSTOM_EPOCH) << (WORKER_BITS + SEQUENCE_BITS)) | (workerId << SEQUENCE_BITS) | sequence;
    }

    /** Giải mã ngược: thời điểm, worker, sequence. */
    public record Parts(Instant time, long workerId, long sequence) { }

    public static Parts decode(long id) {
        long seq = id & MAX_SEQUENCE;
        long worker = (id >>> SEQUENCE_BITS) & MAX_WORKER;
        long millis = (id >>> (WORKER_BITS + SEQUENCE_BITS)) + CUSTOM_EPOCH;
        return new Parts(Instant.ofEpochMilli(millis), worker, seq);
    }

    public static void main(String[] args) throws InterruptedException {
        SnowflakeIdGenerator gen = new SnowflakeIdGenerator(7);
        for (int i = 0; i < 3; i++) {
            long id = gen.nextId();
            System.out.println("[KẾT QUẢ] id = " + id + " -> " + decode(id));
        }

        Set<Long> ids = ConcurrentHashMap.newKeySet();
        int threads = 8, perThread = 50_000;
        long start = System.nanoTime();
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            for (int t = 0; t < threads; t++) pool.submit(() -> { for (int i = 0; i < perThread; i++) ids.add(gen.nextId()); });
        }
        long ms = (System.nanoTime() - start) / 1_000_000;
        System.out.printf("[KẾT QUẢ] %d thread x %,d ID trong %d ms: %,d ID duy nhất (%s)%n", threads, perThread, ms, ids.size(),
                ids.size() == threads * perThread ? "không trùng" : "CÓ TRÙNG!");
    }
}
