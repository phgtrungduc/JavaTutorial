package com.tutorial.jvm.memory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * <h2>Memory leak trong Java: static cache không giới hạn và listener không hủy đăng ký</h2>
 *
 * <p>Xem {@code 02-jvm/01-jvm-memory-gc.md}, Phần 9 (9.0 leak trong Java nghĩa là gì, 9.1 static collection / cache
 * không giới hạn, 9.3 listener / callback không hủy đăng ký, 9.7 chẩn đoán).
 *
 * <p>Java có GC nên "leak" không phải là quên {@code free}, mà là <b>vô tình giữ tham chiếu</b> từ một GC root
 * (static field, thread đang chạy...) tới object không còn dùng nữa. GC chỉ thu hồi object không reachable, nên
 * object còn bị trỏ tới sẽ sống mãi. Mô phỏng: mỗi "phiên giao dịch" của khách tạo một {@code TradingSession}
 * (giữ buffer 100KB), đăng ký nghe giá từ {@code PriceFeed} (singleton) và được nhét vào cache static. Khi phiên kết
 * thúc:
 * <ul>
 *   <li>chế độ {@code leak}: quên xóa khỏi cache và quên hủy đăng ký listener → heap đã dùng tăng đều sau mỗi đợt.</li>
 *   <li>chế độ {@code fix}: xóa khỏi cache và gọi {@code unsubscribe} → heap đi ngang.</li>
 * </ul>
 *
 * <p><b>Cách chạy:</b>
 * <pre>
 * mvn -q -f 02-jvm/examples/pom.xml compile
 * java -Xmx128m -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.MemoryLeakDemo leak
 * java -Xmx128m -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.MemoryLeakDemo fix
 * </pre>
 * Có thể chạy qua {@code exec:java -Dexec.args=leak} nhưng số đo kém sạch hơn (chung JVM với Maven).
 *
 * <p><b>Kết quả mong đợi:</b> leak: "heap sau GC" tăng khoảng 10MB mỗi đợt (100 phiên × 100KB), listener tăng 100/đợt;
 * fix: heap gần như không đổi, listener = 0. Số chính xác khác nhau tùy máy.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Chạy leak với {@code -Xmx48m}: tới đợt thứ 4–5 sẽ gặp {@code OutOfMemoryError: Java heap space}.</li>
 *   <li>Chế độ leak, chỉ sửa cache (giữ nguyên lỗi listener): heap VẪN tăng — một tham chiếu còn sót là đủ giữ object.</li>
 *   <li>Trong lúc chạy chế độ leak (tăng {@code ROUNDS} để chạy lâu hơn), mở terminal khác:
 *       {@code jcmd <pid> GC.class_histogram | head} → {@code TradingSession} và {@code byte[]} đứng đầu bảng;
 *       hoặc {@code jcmd <pid> GC.heap_dump leak.hprof} rồi mở bằng Eclipse MAT.</li>
 * </ol>
 */
public class MemoryLeakDemo {

    static final int ROUNDS = 5;
    static final int SESSIONS_PER_ROUND = 100;

    /** Cache static — GC root. */
    static final Map<String, TradingSession> SESSION_CACHE = new HashMap<>();

    /** Singleton phát giá; giữ danh sách listener = giữ tham chiếu tới từng session. */
    static final class PriceFeed {
        static final PriceFeed INSTANCE = new PriceFeed();
        final List<Consumer<Long>> listeners = new ArrayList<>();

        void subscribe(Consumer<Long> l) {
            listeners.add(l);
        }

        void unsubscribe(Consumer<Long> l) {
            listeners.remove(l);
        }
    }

    static final class TradingSession {
        final String id;
        final byte[] buffer = new byte[100 * 1024]; // dữ liệu phiên: sổ lệnh, cache giá...
        final Consumer<Long> onPrice = price -> buffer[0] = (byte) (long) price; // lambda bắt "this" → giữ cả session

        TradingSession(String id) {
            this.id = id;
        }
    }

    static long usedHeapAfterGcMb() {
        for (int i = 0; i < 3; i++) System.gc(); // gợi ý GC (không đảm bảo, nhưng HotSpot mặc định có làm)
        Runtime rt = Runtime.getRuntime();
        return (rt.totalMemory() - rt.freeMemory()) / 1024 / 1024;
    }

    public static void main(String[] args) {
        boolean leak = args.length == 0 || args[0].equals("leak");
        System.out.println("Chế độ: " + (leak ? "leak" : "fix") + ", heap sau GC lúc đầu = " + usedHeapAfterGcMb() + " MB");

        for (int round = 1; round <= ROUNDS; round++) {
            for (int i = 0; i < SESSIONS_PER_ROUND; i++) {
                String id = "R" + round + "-S" + i;
                TradingSession s = new TradingSession(id);
                SESSION_CACHE.put(id, s);
                PriceFeed.INSTANCE.subscribe(s.onPrice);

                // ... phiên giao dịch diễn ra rồi kết thúc ...

                if (!leak) {
                    SESSION_CACHE.remove(id);
                    PriceFeed.INSTANCE.unsubscribe(s.onPrice);
                }
            }
            System.out.printf("[KẾT QUẢ] đợt %d: heap sau GC = %3d MB, cache = %d, listener = %d%n",
                    round, usedHeapAfterGcMb(), SESSION_CACHE.size(), PriceFeed.INSTANCE.listeners.size());
        }
        System.out.println(leak
                ? "-> heap tăng đều: session đã 'xong' vẫn reachable từ static cache và từ listener của PriceFeed"
                : "-> heap đi ngang: không còn tham chiếu nào, GC thu hồi được");
    }
}
