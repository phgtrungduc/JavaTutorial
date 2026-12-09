package com.tutorial.concurrency.executor;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * COMPLETABLEFUTURE: thenApply / thenCompose / thenCombine / allOf / exceptionally / handle / timeout, VÀ THREAD NÀO CHẠY.
 *
 * <p><b>Minh họa điều gì</b>: màn hình "chi tiết lệnh" cần gọi song song ba service chậm (lệnh, giá thị trường, sức mua).
 * <ol>
 *   <li>Mặc định {@code supplyAsync(supplier)} chạy trên {@code ForkJoinPool.commonPool()} — pool dùng chung cả JVM,
 *       kích thước ~ số core − 1. Đem I/O chặn vào đó là làm nghẽn mọi thứ khác (parallel stream cũng dùng nó).
 *       Luôn truyền executor riêng cho I/O.</li>
 *   <li>{@code thenApply} = map (đồng bộ), {@code thenCompose} = flatMap (bước sau cũng async — tránh
 *       {@code CompletableFuture<CompletableFuture<T>>}), {@code thenCombine} = gộp hai nhánh độc lập,
 *       {@code allOf} = chờ tất cả.</li>
 *   <li>Lỗi: {@code exceptionally} chỉ chạy khi lỗi, {@code handle} chạy cả hai trường hợp; ngoại lệ bị bọc trong
 *       {@code CompletionException}, {@code join()} ném unchecked còn {@code get()} ném checked {@code ExecutionException}.</li>
 *   <li>Timeout (Java 9+): {@code orTimeout} → hoàn tất bằng TimeoutException; {@code completeOnTimeout} → giá trị mặc định.</li>
 * </ol>
 * Xem {@code 03-concurrency/03-executor-completablefuture.md}, Phần 8.2–8.8 (đặc biệt 8.5 xử lý lỗi, 8.6 thread nào chạy
 * callback, 8.7 timeout) và Phần 9.4 (common pool).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 03-concurrency/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.concurrency.executor.CompletableFutureDemo}
 *
 * <p><b>Kết quả mong đợi</b>: ba lời gọi 300 ms chạy song song → tổng ~300 ms chứ không phải 900 ms; dòng thread in ra
 * "ForkJoinPool.commonPool-worker-..." cho bản không truyền executor và "io-..." cho bản có executor; lỗi được thay bằng
 * giá trị dự phòng; lời gọi chậm bị cắt bởi timeout.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Đổi {@code thenCompose} thành {@code thenApply} ở bước sức mua: kiểu trả về thành
 *       {@code CompletableFuture<CompletableFuture<Long>>} — compile lỗi ở dòng gán, đó là lý do có thenCompose.</li>
 *   <li>Bỏ {@code .exceptionally(...)} ở nhánh giá: {@code join()} ném {@code CompletionException} bọc
 *       IllegalStateException, kéo theo cả kết quả gộp thất bại.</li>
 *   <li>Đổi {@code thenApply} thành {@code thenApplyAsync} (không executor): callback chuyển sang chạy trên commonPool.
 *       Không có "Async", callback chạy trên thread hoàn tất future, hoặc thread gọi nếu future đã xong sẵn.</li>
 *   <li>Đổi {@code orTimeout(200, ...)} thành 500 ms: lời gọi 400 ms kịp trả về, không còn timeout.</li>
 * </ol>
 */
public class CompletableFutureDemo {

    record OrderDetail(String orderId, String symbol, long qty, long marketPrice, long buyingPower) { }

    static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
    }

    static String thread() { return Thread.currentThread().getName(); }

    public static void main(String[] args) {
        AtomicInteger seq = new AtomicInteger();
        // Executor riêng cho I/O: kích thước có giới hạn, đặt tên thread để dễ đọc log/thread dump.
        ExecutorService io = Executors.newFixedThreadPool(8, r -> new Thread(r, "io-" + seq.incrementAndGet()));
        try {
            // 1. Không truyền executor → chạy trên commonPool
            String where = CompletableFuture.supplyAsync(CompletableFutureDemo::thread).join();
            System.out.println("[KẾT QUẢ] supplyAsync không executor chạy trên: " + where);

            // 2. Ghép ba lời gọi song song
            long start = System.nanoTime();
            CompletableFuture<String> orderF = CompletableFuture.supplyAsync(() -> { sleep(300); return "ORD-1:FPT:1000"; }, io);
            CompletableFuture<Long> priceF = CompletableFuture
                    .supplyAsync(() -> { sleep(300); return 120_000L; }, io);
            CompletableFuture<Long> buyingPowerF = CompletableFuture
                    .supplyAsync(() -> { sleep(300); return "ACC-9"; }, io)                       // lấy account trước
                    .thenCompose(acc -> CompletableFuture.supplyAsync(() -> 500_000_000L, io));  // rồi gọi async tiếp, phẳng hóa

            CompletableFuture<OrderDetail> detailF = orderF
                    .thenApply(s -> s.split(":"))                                                  // map đồng bộ
                    .thenCombine(priceF, (parts, price) -> new long[]{Long.parseLong(parts[2]), price})
                    .thenCombine(buyingPowerF, (qp, bp) -> new OrderDetail("ORD-1", "FPT", qp[0], qp[1], bp));
            System.out.printf("[KẾT QUẢ] %s sau %d ms (3 lời gọi 300 ms chạy song song)%n",
                    detailF.join(), (System.nanoTime() - start) / 1_000_000);

            // 3. allOf: chờ cả danh sách, rồi gom kết quả (allOf trả về Void nên phải join từng cái)
            List<CompletableFuture<Long>> quotes = List.of("FPT", "VNM", "HPG").stream()
                    .map(sym -> CompletableFuture.supplyAsync(() -> { sleep(100); return (long) sym.hashCode() % 1000; }, io))
                    .toList();
            List<Long> all = CompletableFuture.allOf(quotes.toArray(CompletableFuture[]::new))
                    .thenApply(v -> quotes.stream().map(CompletableFuture::join).toList())
                    .join();
            System.out.println("[KẾT QUẢ] allOf giá 3 mã: " + all);

            // 4. Lỗi: exceptionally thay bằng giá dự phòng; handle thấy cả kết quả lẫn lỗi
            long fallbackPrice = CompletableFuture
                    .supplyAsync(() -> { if (true) throw new IllegalStateException("price-service 503"); return 0L; }, io)
                    .exceptionally(ex -> {
                        // ex ở đây thường là CompletionException bọc lỗi gốc → lấy getCause() để log đúng
                        Throwable root = ex instanceof CompletionException && ex.getCause() != null ? ex.getCause() : ex;
                        System.out.println("   exceptionally nhận: " + ex.getClass().getSimpleName() + " / lỗi gốc = " + root.getMessage());
                        return -1L;
                    })
                    .join();
            System.out.println("[KẾT QUẢ] giá dự phòng = " + fallbackPrice);

            try {
                CompletableFuture.supplyAsync(() -> { throw new IllegalArgumentException("qty âm"); }, io).join();
            } catch (CompletionException e) {
                System.out.println("[KẾT QUẢ] join() ném CompletionException, cause = " + e.getCause());
            }

            String handled = CompletableFuture.supplyAsync(() -> 42, io)
                    .handle((v, ex) -> ex == null ? "OK " + v : "LỖI " + ex.getMessage())
                    .join();
            System.out.println("[KẾT QUẢ] handle: " + handled);

            // 5. Timeout
            CompletableFuture<Long> slow = CompletableFuture.supplyAsync(() -> { sleep(400); return 1L; }, io);
            try {
                slow.orTimeout(200, TimeUnit.MILLISECONDS).join();
            } catch (CompletionException e) {
                System.out.println("[KẾT QUẢ] orTimeout: " + (e.getCause() instanceof TimeoutException ? "TimeoutException sau 200 ms" : e));
            }
            long withDefault = CompletableFuture.supplyAsync(() -> { sleep(400); return 1L; }, io)
                    .completeOnTimeout(0L, 200, TimeUnit.MILLISECONDS)
                    .join();
            System.out.println("[KẾT QUẢ] completeOnTimeout trả mặc định: " + withDefault
                    + " (lưu ý: task gốc vẫn tiếp tục chạy trên thread io, timeout không hủy được nó)");

            // 6. Callback không "Async" chạy ở đâu?
            CompletableFuture<String> done = CompletableFuture.completedFuture("x");
            System.out.println("[KẾT QUẢ] thenApply trên future đã xong chạy ở thread: " + done.thenApply(s -> thread()).join());
        } finally {
            io.shutdown();
        }
    }
}
