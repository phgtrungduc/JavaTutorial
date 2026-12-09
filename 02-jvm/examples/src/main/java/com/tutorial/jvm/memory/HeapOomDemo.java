package com.tutorial.jvm.memory;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * <h2>Tái hiện các loại OutOfMemoryError và đọc message để biết vùng nào hết</h2>
 *
 * <p>Xem {@code 02-jvm/01-jvm-memory-gc.md}, Phần 10 (10.1 đọc message để biết vùng nào hết, 10.2 cấu hình nên có
 * trong production, 10.3 có nên catch OOM?) và {@code 02-jvm/02-classloading-jit-tuning.md}, Phần 11.1 (lấy heap dump).
 *
 * <p>Ba chế độ (tham số dòng lệnh):
 * <ul>
 *   <li>{@code heap} (mặc định): giữ lệnh đặt trong một List "sổ lệnh" mãi không xóa → {@code Java heap space}.</li>
 *   <li>{@code array}: xin mảng {@code Integer.MAX_VALUE} phần tử → {@code Requested array size exceeds VM limit}
 *       (vượt giới hạn của VM, không liên quan heap còn bao nhiêu).</li>
 *   <li>{@code direct}: cấp phát off-heap bằng {@code ByteBuffer.allocateDirect} → {@code Cannot reserve ... bytes of
 *       direct buffer memory} (hết vùng direct memory, heap vẫn còn trống — loại OOM hay gặp với Netty/Kafka client).</li>
 * </ul>
 *
 * <p><b>Cách chạy — BẮT BUỘC giới hạn bộ nhớ</b> (không chạy qua {@code exec:java} vì sẽ chạy trong JVM của Maven):
 * <pre>
 * mvn -q -f 02-jvm/examples/pom.xml compile
 * java -Xmx32m -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=oom.hprof -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.HeapOomDemo heap
 * java -Xmx32m -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.HeapOomDemo array
 * java -XX:MaxDirectMemorySize=16m -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.HeapOomDemo direct
 * </pre>
 * (hoặc source-file mode: {@code java -Xmx32m 02-jvm/examples/src/main/java/com/tutorial/jvm/memory/HeapOomDemo.java heap}).
 * Chương trình tự từ chối chạy chế độ heap/direct nếu thấy giới hạn quá lớn (&gt; 256MB), để không ngốn RAM máy bạn.
 * Ví dụ này KHÔNG có trong test tự động.
 *
 * <p><b>Kết quả mong đợi:</b> mỗi chế độ in đúng message tương ứng ở trên. Chế độ heap kèm
 * {@code -XX:+HeapDumpOnOutOfMemoryError} sẽ in "Dumping heap to oom.hprof ..." — mở file bằng Eclipse MAT, xem
 * Dominator Tree sẽ thấy {@code ArrayList} trong {@code ORDER_BOOK} giữ gần hết heap.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Chạy chế độ heap với {@code -Xmx16m} rồi {@code -Xmx64m}: số lệnh giữ được tỷ lệ với heap.</li>
 *   <li>Thêm {@code -XX:+ExitOnOutOfMemoryError} (khuyến nghị cho container): JVM thoát ngay, không tới được khối catch —
 *       để orchestrator (K8s) restart thay vì chạy tiếp ở trạng thái hỏng.</li>
 *   <li>Thêm {@code -Xlog:gc}: trước khi OOM sẽ thấy hàng loạt "Pause Full" liên tiếp — GC cố gắng tuyệt vọng.</li>
 * </ol>
 */
public class HeapOomDemo {

    record Order(long id, String symbol, long qty, long price, byte[] payload) {}

    static final List<Object> ORDER_BOOK = new ArrayList<>(); // static → GC root, không bao giờ được thu hồi

    public static void main(String[] args) {
        String mode = args.length > 0 ? args[0] : "heap";
        long maxHeapMb = Runtime.getRuntime().maxMemory() / 1024 / 1024;
        System.out.println("Chế độ: " + mode + ", max heap = " + maxHeapMb + " MB");

        switch (mode) {
            case "heap" -> {
                guard(maxHeapMb, "-Xmx32m");
                long count = 0;
                try {
                    while (true) {
                        ORDER_BOOK.add(new Order(count, "VNM", 100, 70_000, new byte[1024]));
                        count++;
                    }
                } catch (OutOfMemoryError e) {
                    int kept = ORDER_BOOK.size();
                    ORDER_BOOK.clear(); // nhả bộ nhớ ngay để còn chỗ in kết quả
                    System.out.println("[KẾT QUẢ] OutOfMemoryError: " + e.getMessage() + " sau khi giữ " + kept + " lệnh");
                }
            }
            case "array" -> {
                try {
                    long[] huge = new long[Integer.MAX_VALUE];
                    System.out.println(huge.length);
                } catch (OutOfMemoryError e) {
                    System.out.println("[KẾT QUẢ] OutOfMemoryError: " + e.getMessage());
                }
            }
            case "direct" -> {
                // Mặc định MaxDirectMemorySize ≈ max heap, nên cũng phải giới hạn
                guard(maxHeapMb, "-XX:MaxDirectMemorySize=16m (và/hoặc -Xmx64m)");
                try {
                    while (true) {
                        ORDER_BOOK.add(ByteBuffer.allocateDirect(1024 * 1024)); // 1MB ngoài heap mỗi lần
                    }
                } catch (OutOfMemoryError e) {
                    int kept = ORDER_BOOK.size();
                    ORDER_BOOK.clear();
                    System.out.println("[KẾT QUẢ] OutOfMemoryError: " + e.getMessage() + " sau " + kept + " MB direct");
                }
            }
            default -> System.out.println("Chế độ không hợp lệ, dùng: heap | array | direct");
        }
    }

    private static void guard(long maxHeapMb, String hint) {
        if (maxHeapMb > 256) {
            System.out.println("Heap tối đa đang là " + maxHeapMb + " MB, chạy demo này sẽ ngốn nhiều RAM.");
            System.out.println("Hãy chạy lại với " + hint + ", ví dụ: java -Xmx32m -cp 02-jvm/examples/target/classes "
                    + HeapOomDemo.class.getName());
            System.exit(1);
        }
    }
}
