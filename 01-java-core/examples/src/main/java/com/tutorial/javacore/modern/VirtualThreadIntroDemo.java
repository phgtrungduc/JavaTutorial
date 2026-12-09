package com.tutorial.javacore.modern;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

/**
 * <h2>Virtual threads (Java 21) — giới thiệu nhanh</h2>
 *
 * <p>Xem {@code 01-java-core/04-java8-den-21-features.md}, Phần 12 (12.1 thread quá đắt cho "mỗi request một thread",
 * 12.2 ý tưởng, 12.3 lưu ý chính). Chi tiết (pinning, ThreadLocal, so sánh reactive) nằm ở thư mục
 * {@code 03-concurrency}.
 *
 * <p>Mô phỏng 10_000 yêu cầu "hỏi giá từ sàn", mỗi yêu cầu chờ I/O 100 ms. Với pool 200 platform thread, các yêu cầu
 * phải xếp hàng: 10_000 / 200 × 100 ms ≈ 5 giây. Với virtual thread, mỗi yêu cầu một thread riêng; khi
 * {@code sleep}/chờ I/O, virtual thread "nhả" carrier thread (platform thread bên dưới) cho việc khác → gần như
 * tất cả chạy song song, xong trong khoảng vài trăm ms.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.modern.VirtualThreadIntroDemo}
 *
 * <p><b>Kết quả mong đợi:</b> platform pool ~5000 ms; virtual thread ~100–500 ms (tùy máy). Đây là lợi ích cho tác vụ
 * <b>chờ I/O</b>; với tác vụ tính toán nặng CPU, virtual thread không nhanh hơn.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Thay {@code Thread.sleep} bằng một vòng lặp tính toán nặng: hai cách gần bằng nhau (bị giới hạn bởi số core).</li>
 *   <li>Tăng {@code TASKS} lên 100_000: virtual thread vẫn ổn; thử {@code newFixedThreadPool(100_000)} để thấy
 *       platform thread tốn bộ nhớ thế nào (có thể chậm hẳn hoặc lỗi "unable to create native thread").</li>
 * </ol>
 */
public class VirtualThreadIntroDemo {

    static final int TASKS = 10_000;

    static long run(ExecutorService executor) {
        long t0 = System.nanoTime();
        try (executor) { // Java 19+: ExecutorService là AutoCloseable, close() chờ mọi task xong
            IntStream.range(0, TASKS).forEach(i -> executor.submit(() -> {
                Thread.sleep(Duration.ofMillis(100)); // giả lập chờ phản hồi từ sàn
                return i;
            }));
        }
        return (System.nanoTime() - t0) / 1_000_000;
    }

    public static void main(String[] args) {
        long platformMs = run(Executors.newFixedThreadPool(200));
        long virtualMs = run(Executors.newVirtualThreadPerTaskExecutor());
        System.out.printf("[KẾT QUẢ] %d tác vụ chờ I/O 100ms: pool 200 platform thread = %d ms, virtual thread = %d ms%n",
                TASKS, platformMs, virtualMs);
    }
}
