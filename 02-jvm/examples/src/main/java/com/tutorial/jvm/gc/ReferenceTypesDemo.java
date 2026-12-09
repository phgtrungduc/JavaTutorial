package com.tutorial.jvm.gc;

import java.lang.ref.Cleaner;
import java.lang.ref.PhantomReference;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.SoftReference;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * <h2>Strong, soft, weak, phantom reference + WeakHashMap + Cleaner</h2>
 *
 * <p>Xem {@code 02-jvm/01-jvm-memory-gc.md}, Phần 8 (8.2 bốn loại reference, 8.3 Cleaner, 8.4 vì sao cache bằng
 * SoftReference thường là ý tưởng tồi) và {@code 01-java-core/02-collections-framework.md}, Phần 11.2 (WeakHashMap).
 *
 * <p>Mức độ "giữ sống" giảm dần:
 * <ul>
 *   <li><b>Strong</b> (biến bình thường): còn trỏ là còn sống.</li>
 *   <li><b>Soft</b>: GC chỉ dọn khi sắp hết bộ nhớ (trước khi ném OOM). Heap còn rộng thì sống sót qua GC.</li>
 *   <li><b>Weak</b>: dọn ở lần GC kế tiếp nếu không còn strong reference nào. Dùng cho metadata gắn kèm object
 *       (WeakHashMap, ThreadLocalMap).</li>
 *   <li><b>Phantom</b>: {@code get()} luôn trả null; chỉ dùng để được báo qua {@code ReferenceQueue} khi object đã chết,
 *       để dọn tài nguyên ngoài heap. {@code Cleaner} là API tiện dụng xây trên cơ chế này.</li>
 * </ul>
 * Lưu ý: {@code System.gc()} chỉ là GỢI Ý. Với HotSpot mặc định nó chạy full GC, nên demo ổn định, nhưng nếu chạy với
 * {@code -XX:+DisableExplicitGC} thì kết quả weak/phantom sẽ khác.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 02-jvm/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.jvm.gc.ReferenceTypesDemo}. Test: {@code ReferenceTypesDemoTest}.
 *
 * <p><b>Kết quả mong đợi:</b> sau GC: strong còn, soft còn (heap còn rộng), weak bị dọn (null), phantom được đưa vào
 * queue; WeakHashMap tự mất entry khi key (đơn hàng) không còn ai giữ; Cleaner chạy hành động dọn dẹp.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Chạy với {@code -Xmx16m} và thêm vòng lặp cấp phát lớn sau khi tạo SoftReference: soft bị dọn trước khi OOM.</li>
 *   <li>Trong {@code weakHashMapEntryRemovedAfterGc}, bỏ dòng {@code orderKey = null} và in {@code orderKey} sau
 *       {@code gcUntil}: key còn strong reference nên entry không bị xóa, kết quả thành false.</li>
 *   <li>Đổi WeakHashMap thành HashMap: entry còn mãi → đây chính là leak "cache metadata theo object".</li>
 *   <li>Chạy với {@code -XX:+DisableExplicitGC}: System.gc() bị bỏ qua, weak reference không bị dọn.</li>
 * </ol>
 */
public class ReferenceTypesDemo {

    record Order(String id, byte[] payload) {
        Order(String id) {
            this(id, new byte[1024]);
        }
    }

    /** Gọi GC vài lần cho tới khi điều kiện đúng (System.gc() không đảm bảo dọn ngay trong một lần). */
    static boolean gcUntil(java.util.function.BooleanSupplier condition) {
        for (int i = 0; i < 10 && !condition.getAsBoolean(); i++) {
            System.gc();
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return condition.getAsBoolean();
    }

    static boolean weakReferenceClearedAfterGc() {
        WeakReference<Order> weak = new WeakReference<>(new Order("W1")); // không có strong ref nào khác
        return gcUntil(() -> weak.get() == null);
    }

    static boolean weakHashMapEntryRemovedAfterGc() {
        Map<Order, String> auditNotes = new WeakHashMap<>();
        Order orderKey = new Order("O1");
        auditNotes.put(orderKey, "đã kiểm tra hạn mức");
        orderKey = null; // bỏ strong reference duy nhất tới key
        return gcUntil(auditNotes::isEmpty); // isEmpty() dọn các entry có key đã bị GC (expungeStaleEntries)
    }

    public static void main(String[] args) throws InterruptedException {
        Order strongOrder = new Order("S1");
        SoftReference<Order> soft = new SoftReference<>(new Order("SOFT"));
        WeakReference<Order> weak = new WeakReference<>(new Order("WEAK"));
        ReferenceQueue<Order> queue = new ReferenceQueue<>();
        PhantomReference<Order> phantom = new PhantomReference<>(new Order("PHANTOM"), queue);

        System.out.println("trước GC: soft=" + (soft.get() != null) + ", weak=" + (weak.get() != null)
                + ", phantom.get()=" + phantom.get() + " (phantom luôn trả null)");
        gcUntil(() -> weak.get() == null);
        Reference<? extends Order> enqueued = queue.remove(1000);

        System.out.println("[KẾT QUẢ] sau GC: strong còn = " + (strongOrder != null)
                + ", soft còn = " + (soft.get() != null)
                + ", weak còn = " + (weak.get() != null)
                + ", phantom vào queue = " + (enqueued == phantom));

        System.out.println("[KẾT QUẢ] WeakHashMap tự xóa entry khi key chết: " + weakHashMapEntryRemovedAfterGc());

        Cleaner cleaner = Cleaner.create();
        Object nativeHandleOwner = new Object();
        // Hành động dọn KHÔNG được tham chiếu tới nativeHandleOwner, nếu không object sẽ không bao giờ chết
        Cleaner.Cleanable cleanable = cleaner.register(nativeHandleOwner,
                () -> System.out.println("[KẾT QUẢ] Cleaner: đã giải phóng 'kết nối native' của object bị GC"));
        nativeHandleOwner = null;
        System.gc();
        Thread.sleep(200); // Cleaner chạy trên thread riêng
        cleanable.clean(); // gọi tường minh cũng an toàn: hành động chỉ chạy đúng một lần
    }
}
