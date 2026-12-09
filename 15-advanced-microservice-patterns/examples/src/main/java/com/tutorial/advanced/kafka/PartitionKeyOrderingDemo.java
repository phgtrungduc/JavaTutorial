package com.tutorial.advanced.kafka;

import java.util.ArrayList;
import java.util.List;

/**
 * PARTITION KEY GIỮ THỨ TỰ THEO KEY — và tăng số partition khi còn lag thì PHÁ thứ tự đó.
 *
 * <p>Xem {@code 15-advanced-microservice-patterns/03-kafka-nang-cao-van-hanh.md}: Phần 3 (3.2 "Vì sao key
 * quyết định partition", 3.5 "Tăng số partition phá thứ tự như thế nào").
 *
 * <p>Mô phỏng "MiniKafka": topic là danh sách partition, mỗi partition là một log FIFO; mỗi partition chỉ
 * có một consumer đọc tuần tự (đúng quy tắc của consumer group). Kafka thật dùng
 * {@code murmur2(keyBytes) % numPartitions}; ở đây dùng {@code floorMod(key.hashCode(), n)} — cùng bản chất
 * "hàm băm của key modulo số partition". Để kết quả tất định, ta không chạy thread thật mà mô phỏng việc
 * một partition bị LAG: các partition khác được đọc hết trước, partition lag được đọc sau cùng.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 15-advanced-microservice-patterns/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.advanced.kafka.PartitionKeyOrderingDemo} hoặc {@code java .../PartitionKeyOrderingDemo.java}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ol>
 *   <li>Không có key (round-robin): các sự kiện của tài khoản 058C000001 rải ra nhiều partition; partition lag
 *       đọc sau ⇒ thứ tự xử lý bị đảo (vd "khớp" trước "đặt").</li>
 *   <li>Có key = custody: mọi sự kiện cùng tài khoản vào CÙNG partition ⇒ thứ tự 1..8 giữ nguyên dù partition lag.</li>
 *   <li>Tăng 12 → 16 partition khi partition cũ còn 5 message chưa đọc: message mới của cùng key đi sang
 *       partition khác đang rảnh ⇒ 6,7,8 được xử lý trước 1..5.</li>
 * </ol>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code repartitionWhileLagging}, gọi {@code drain} cho partition cũ TRƯỚC khi đổi số partition
 *       (cách "drain trước" của 3.5): thứ tự được giữ.</li>
 *   <li>Đổi 16 thành 24: với key được chọn sao cho {@code h%12 != h%24}, thứ tự vẫn vỡ; hãy đếm xem bao nhiêu % key
 *       đổi partition khi đi từ 12 lên 24 (gợi ý: chỉ ~50%, vì 24 là bội của 12).</li>
 * </ol>
 */
public class PartitionKeyOrderingDemo {

    record Event(String key, int seq) {}

    static final class Topic {
        final List<List<Event>> partitions = new ArrayList<>();
        int roundRobin;
        Topic(int n) { resize(n); }
        void resize(int n) { while (partitions.size() < n) partitions.add(new ArrayList<>()); } // chỉ tăng, không giảm (như Kafka)
        int partitionFor(String key) { return Math.floorMod(key.hashCode(), partitions.size()); }
        void send(Event e, boolean useKey) {
            int p = useKey ? partitionFor(e.key()) : (roundRobin++ % partitions.size());
            partitions.get(p).add(e);
        }
    }

    /** Đọc hết mọi partition, riêng partition lagging đọc sau cùng; trả thứ tự seq của key đã xử lý. */
    static List<Integer> consumeWithLag(Topic t, int laggingPartition, String key) {
        List<Integer> seen = new ArrayList<>();
        for (int p = 0; p < t.partitions.size(); p++) if (p != laggingPartition) drain(t, p, key, seen);
        drain(t, laggingPartition, key, seen);
        return seen;
    }

    static void drain(Topic t, int p, String key, List<Integer> seen) {
        for (Event e : t.partitions.get(p)) if (e.key().equals(key)) seen.add(e.seq());
        t.partitions.get(p).clear();
    }

    static List<Integer> sendAndConsume(boolean useKey) {
        Topic t = new Topic(4);
        String acc = "058C000001";
        for (int seq = 1; seq <= 8; seq++) t.send(new Event(acc, seq), useKey);
        int lagging = useKey ? t.partitionFor(acc) : 0;   // partition chứa sự kiện đầu tiên bị lag
        return consumeWithLag(t, lagging, acc);
    }

    /** Tìm một custody mà partition ở 12 khác ở 16 (đa số key đều như vậy). */
    static String keyThatMoves(int from, int to) {
        for (int i = 0; ; i++) {
            String k = String.format("058C%06d", i);
            if (Math.floorMod(k.hashCode(), from) != Math.floorMod(k.hashCode(), to)) return k;
        }
    }

    static List<Integer> repartitionWhileLagging() {
        Topic t = new Topic(12);
        String acc = keyThatMoves(12, 16);
        for (int seq = 1; seq <= 5; seq++) t.send(new Event(acc, seq), true);
        int oldPartition = t.partitionFor(acc);           // 5 message nằm đây, consumer chưa kịp đọc (lag)
        t.resize(16);                                     // kafka-topics --alter --partitions 16
        for (int seq = 6; seq <= 8; seq++) t.send(new Event(acc, seq), true);
        return consumeWithLag(t, oldPartition, acc);
    }

    static double percentKeysMoved(int from, int to, int keys) {
        int moved = 0;
        for (int i = 0; i < keys; i++) {
            int h = String.format("058C%06d", i).hashCode();
            if (Math.floorMod(h, from) != Math.floorMod(h, to)) moved++;
        }
        return 100.0 * moved / keys;
    }

    public static void main(String[] args) {
        System.out.println("[KẾT QUẢ] Không key (round-robin), partition 0 lag: thứ tự xử lý = " + sendAndConsume(false) + " -> ĐẢO");
        System.out.println("[KẾT QUẢ] Key = custody, partition của key lag   : thứ tự xử lý = " + sendAndConsume(true) + " -> giữ nguyên");
        System.out.println("[KẾT QUẢ] Tăng 12 -> 16 partition khi còn lag    : thứ tự xử lý = " + repartitionWhileLagging() + " -> VỠ thứ tự theo key");
        System.out.printf("[KẾT QUẢ] %.1f%% custody đổi partition khi 12 -> 16%n", percentKeysMoved(12, 16, 100_000));
    }
}
