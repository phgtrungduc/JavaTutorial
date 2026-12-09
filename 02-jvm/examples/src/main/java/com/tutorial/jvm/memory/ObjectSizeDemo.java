package com.tutorial.jvm.memory;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;

/**
 * <h2>Vì sao {@code List<Integer>} tốn bộ nhớ hơn {@code int[]} nhiều lần?</h2>
 *
 * <p>Xem {@code 02-jvm/01-jvm-memory-gc.md}, Phần 3 (3.1 bài toán, 3.2 cấu trúc một object HotSpot 64-bit,
 * 3.3 Compressed Oops).
 *
 * <p>Mỗi object có header (mark word 8 byte + class pointer 4 byte khi bật compressed class pointers) và được căn lề
 * 8 byte. Một {@code Integer} = 12 byte header + 4 byte int = 16 byte. {@code ArrayList<Integer>} còn có mảng
 * {@code Object[]} chứa tham chiếu 4 byte (compressed oops) tới từng Integer, cộng phần dư do mảng tăng 1.5 lần.
 * Tổng ~20+ byte/phần tử so với 4 byte/phần tử của {@code int[]}.
 *
 * <p>Đo bằng {@code com.sun.management.ThreadMXBean#getCurrentThreadAllocatedBytes()}: số byte thread hiện tại đã
 * cấp phát (tính cả rác), chính xác hơn nhiều so với đo "heap đã dùng" vì không bị GC chen ngang.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 02-jvm/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.jvm.memory.ObjectSizeDemo}
 * hoặc {@code java 02-jvm/examples/src/main/java/com/tutorial/jvm/memory/ObjectSizeDemo.java}.
 *
 * <p><b>Kết quả mong đợi</b> (JDK 21–26, heap &lt; 32GB): {@code int[]} ≈ 4 byte/phần tử; {@code ArrayList<Integer>}
 * khoảng 20–28 byte/phần tử (phần tử đầu dư do mảng tăng dần và các mảng cũ bị bỏ lại); có sẵn capacity thì ≈ 20.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Chạy với {@code -XX:-UseCompressedOops}: tham chiếu thành 8 byte, class pointer cũng to hơn → List tốn hơn hẳn.
 *       Đây là lý do "đừng đặt heap 33GB" (vượt ~32GB JVM tự tắt compressed oops).</li>
 *   <li>Đổi giá trị thêm vào thành {@code i % 100}: Integer nằm trong cache -128..127 nên không cấp phát object mới,
 *       chỉ còn tốn mảng tham chiếu ≈ 4 byte/phần tử.</li>
 *   <li>Trên JDK 25+ thử {@code -XX:+UseCompactObjectHeaders} (JEP 519, header còn 8 byte): Integer vẫn 16 byte
 *       (8 + 4 rồi căn lề 8), nhưng object có hai field int sẽ giảm từ 24 xuống 16 byte. Thử thay Integer bằng
 *       {@code record Px(int price, int qty)} rồi đo lại với và không có flag.</li>
 * </ol>
 */
public class ObjectSizeDemo {

    static final int N = 1_000_000;
    static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    static long allocated(Runnable r) {
        long before = THREADS.getCurrentThreadAllocatedBytes();
        r.run();
        return THREADS.getCurrentThreadAllocatedBytes() - before;
    }

    static int[] keepArray;
    static List<Integer> keepList;

    public static void main(String[] args) {
        allocated(() -> {}); // làm nóng phép đo

        long arrayBytes = allocated(() -> {
            int[] a = new int[N];
            for (int i = 0; i < N; i++) a[i] = 1000 + i;
            keepArray = a;
        });
        long listBytes = allocated(() -> {
            List<Integer> l = new ArrayList<>();
            for (int i = 0; i < N; i++) l.add(1000 + i); // autoboxing → Integer.valueOf → object mới (ngoài cache)
            keepList = l;
        });
        long presizedBytes = allocated(() -> {
            List<Integer> l = new ArrayList<>(N);
            for (int i = 0; i < N; i++) l.add(1000 + i);
            keepList = l;
        });

        System.out.printf("[KẾT QUẢ] int[%d]                   : %,12d byte ≈ %.1f byte/phần tử%n", N, arrayBytes, (double) arrayBytes / N);
        System.out.printf("[KẾT QUẢ] ArrayList<Integer>         : %,12d byte ≈ %.1f byte/phần tử%n", listBytes, (double) listBytes / N);
        System.out.printf("[KẾT QUẢ] ArrayList<Integer>(N) có sẵn: %,12d byte ≈ %.1f byte/phần tử%n", presizedBytes, (double) presizedBytes / N);
        System.out.println("-> mỗi Integer là một object 16 byte + 4 byte tham chiếu trong mảng; int[] chỉ 4 byte/phần tử");
    }
}
