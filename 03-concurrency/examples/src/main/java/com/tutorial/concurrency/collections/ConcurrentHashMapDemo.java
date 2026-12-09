package com.tutorial.concurrency.collections;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiConsumer;

/**
 * CONCURRENTHASHMAP: THAO TÁC NGUYÊN TỬ ({@code merge}, {@code compute}, {@code computeIfAbsent}) VS "get rồi put".
 *
 * <p><b>Minh họa điều gì</b>: cộng dồn khối lượng khớp theo mã chứng khoán từ 8 thread.
 * <ul>
 *   <li>{@code HashMap}: sai số liệu (và trong lịch sử Java 7 còn có thể vòng lặp vô hạn khi resize).</li>
 *   <li>{@code ConcurrentHashMap} + {@code get} rồi {@code put}: VẪN SAI. Từng lệnh get/put thread-safe, nhưng
 *       chuỗi "đọc → tính → ghi" thì không nguyên tử (check-then-act) — y hệt {@code count++}.</li>
 *   <li>{@code merge(key, delta, Long::sum)} và {@code compute}: đúng, vì cả bước đọc-tính-ghi chạy trong khóa của bin.</li>
 *   <li>{@code computeIfAbsent(key, k -> new LongAdder()).increment()}: mẫu đếm hiệu năng cao.</li>
 * </ul>
 * Xem {@code 03-concurrency/04-concurrent-collections-virtual-threads.md}, Phần 1.1, 1.4 và 1.6 (thao tác nguyên tử và pitfall).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 03-concurrency/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.concurrency.collections.ConcurrentHashMapDemo}
 *
 * <p><b>Kết quả mong đợi</b>: HashMap và CHM get+put ra tổng NHỎ HƠN mong đợi (mỗi lần chạy một số khác — xác suất);
 * merge / compute / LongAdder luôn đúng.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Thử {@code map.put("FPT", null)} trên CHM: ném NullPointerException. CHM cấm null để {@code get()} trả null
 *       chỉ có một nghĩa là "không có key" (Phần 1.5).</li>
 *   <li>Trong hàm của {@code compute}, gọi {@code map.put(...)} vào CHÍNH map đó với key khác cùng bin, hoặc
 *       {@code computeIfAbsent} đệ quy: có thể ném IllegalStateException("Recursive update") hoặc treo. Hàm trong
 *       compute phải ngắn và không đụng lại map.</li>
 *   <li>Đổi {@code SYMBOLS} thành chỉ một mã: tranh chấp dồn vào một bin, merge chậm hơn rõ còn LongAdder vẫn nhanh.</li>
 * </ol>
 */
public class ConcurrentHashMapDemo {

    static final List<String> SYMBOLS = List.of("FPT", "VNM", "HPG", "MWG");
    static final int THREADS = 8, FILLS_PER_THREAD = 200_000;

    public static void main(String[] args) throws InterruptedException {
        long expected = (long) THREADS * FILLS_PER_THREAD;   // mỗi lần khớp cộng 1 lot
        System.out.printf("Mong đợi tổng khối lượng = %,d%n%n", expected);

        Map<String, Long> plain = new HashMap<>();
        report("HashMap + get/put", run((sym, qty) -> {
            Long cur = plain.get(sym);
            plain.put(sym, cur == null ? qty : cur + qty);
        }, plain), expected);

        Map<String, Long> chmGetPut = new ConcurrentHashMap<>();
        report("CHM + get rồi put (SAI)", run((sym, qty) -> {
            Long cur = chmGetPut.get(sym);                       // T1, T2 cùng đọc 10
            chmGetPut.put(sym, cur == null ? qty : cur + qty);   // cùng ghi 11 → mất một lần cộng
        }, chmGetPut), expected);

        Map<String, Long> chmMerge = new ConcurrentHashMap<>();
        report("CHM + merge", run((sym, qty) -> chmMerge.merge(sym, qty, Long::sum), chmMerge), expected);

        Map<String, Long> chmCompute = new ConcurrentHashMap<>();
        report("CHM + compute", run((sym, qty) -> chmCompute.compute(sym, (k, v) -> v == null ? qty : v + qty), chmCompute), expected);

        ConcurrentHashMap<String, LongAdder> adders = new ConcurrentHashMap<>();
        run((sym, qty) -> adders.computeIfAbsent(sym, k -> new LongAdder()).add(qty), Map.of());
        long adderTotal = adders.values().stream().mapToLong(LongAdder::sum).sum();
        report("CHM<String,LongAdder>", adderTotal, expected);
    }

    /** Chạy THREADS thread, mỗi thread ghi FILLS_PER_THREAD lần khớp xoay vòng qua các mã; trả về tổng. */
    static long run(BiConsumer<String, Long> recordFill, Map<String, Long> map) throws InterruptedException {
        try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
            for (int t = 0; t < THREADS; t++) {
                pool.submit(() -> {
                    for (int i = 0; i < FILLS_PER_THREAD; i++) recordFill.accept(SYMBOLS.get(i % SYMBOLS.size()), 1L);
                });
            }
        }
        return map.values().stream().mapToLong(Long::longValue).sum();
    }

    static void report(String label, long actual, long expected) {
        System.out.printf("[KẾT QUẢ] %-25s tổng = %,9d  %s%n", label, actual,
                actual == expected ? "ĐÚNG" : "SAI -> mất " + String.format("%,d", expected - actual) + " lần cộng");
    }
}
