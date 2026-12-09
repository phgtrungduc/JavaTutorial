package com.tutorial.design.patterns.creational;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.lang.reflect.Constructor;
import java.util.concurrent.atomic.AtomicLong;

/**
 * SINGLETON: VÌ SAO {@code enum} LÀ CÁCH CÀI ĐẶT "KHÓ PHÁ" NHẤT.
 *
 * <p><b>Minh họa điều gì</b>: so sánh singleton kiểu cổ điển (private constructor + static final field) với enum
 * singleton (Effective Java, Item 3) trước hai đòn tấn công hay bị hỏi:
 * <ol>
 *   <li><b>Reflection</b>: {@code setAccessible(true)} rồi gọi private constructor → bản cổ điển bị tạo instance thứ hai;
 *       enum thì JVM cấm ({@code IllegalArgumentException: Cannot reflectively create enum objects}).</li>
 *   <li><b>Serialization</b>: deserialize bản cổ điển (Serializable, không có {@code readResolve}) → ra object MỚI;
 *       enum được serialize theo tên nên deserialize trả về đúng hằng cũ.</li>
 * </ol>
 * Trong ứng dụng Spring nên ưu tiên bean singleton (container quản lý, inject được, mock được) hơn GoF Singleton tĩnh —
 * GoF Singleton về bản chất là biến toàn cục. Lazy + thread-safe (double-checked locking, holder idiom) có demo chạy ở
 * {@code 03-concurrency/examples} ({@code DoubleCheckedLockingDemo}).
 * Xem {@code 11-design-and-architecture/01-solid-design-patterns-clean-code.md}, Phần 3.1.
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.patterns.creational.SingletonDemo}
 * hoặc {@code java .../creational/SingletonDemo.java}.
 *
 * <p><b>Kết quả mong đợi</b>: bản cổ điển "BỊ PHÁ" ở cả hai đòn; enum "AN TOÀN" ở cả hai.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Thêm vào {@code ClassicSequence}: {@code private Object readResolve() { return INSTANCE; }} → đòn serialization hết tác dụng.</li>
 *   <li>Trong constructor của {@code ClassicSequence}, thêm {@code if (INSTANCE != null) throw new IllegalStateException();}
 *       → chặn được reflection (đây là cách vá thủ công, enum thì có sẵn).</li>
 *   <li>Gọi {@code OrderIdSequence.INSTANCE.next()} từ nhiều thread: vẫn đúng vì bên trong dùng AtomicLong — enum chỉ đảm bảo
 *       MỘT instance, không tự làm state bên trong thread-safe.</li>
 * </ol>
 */
public class SingletonDemo {

    /** Singleton cổ điển, eager. */
    static final class ClassicSequence implements Serializable {
        static final ClassicSequence INSTANCE = new ClassicSequence();
        private final AtomicLong seq = new AtomicLong();
        private ClassicSequence() { }
        long next() { return seq.incrementAndGet(); }
    }

    /** Enum singleton: thread-safe khi khởi tạo, chống reflection và serialization miễn phí. */
    public enum OrderIdSequence {
        INSTANCE;
        private final AtomicLong seq = new AtomicLong();
        public String next() { return "ORD-" + seq.incrementAndGet(); }
    }

    public static void main(String[] args) throws Exception {
        System.out.println("Sinh ID: " + OrderIdSequence.INSTANCE.next() + ", " + OrderIdSequence.INSTANCE.next());

        // Đòn 1: reflection
        Constructor<ClassicSequence> c = ClassicSequence.class.getDeclaredConstructor();
        c.setAccessible(true);
        ClassicSequence second = c.newInstance();
        System.out.println("[KẾT QUẢ] Cổ điển + reflection: " + (second != ClassicSequence.INSTANCE ? "BỊ PHÁ (có instance thứ hai)" : "an toàn"));

        try {
            Constructor<OrderIdSequence> ec = OrderIdSequence.class.getDeclaredConstructor(String.class, int.class); // ctor ẩn của enum
            ec.setAccessible(true);
            ec.newInstance("HACK", 1);
            System.out.println("[KẾT QUẢ] Enum + reflection: BỊ PHÁ");
        } catch (IllegalArgumentException e) {
            System.out.println("[KẾT QUẢ] Enum + reflection: AN TOÀN — " + e.getMessage());
        }

        // Đòn 2: serialization
        System.out.println("[KẾT QUẢ] Cổ điển + serialization: "
                + (roundTrip(ClassicSequence.INSTANCE) != ClassicSequence.INSTANCE ? "BỊ PHÁ (deserialize ra object mới)" : "an toàn"));
        System.out.println("[KẾT QUẢ] Enum + serialization: "
                + (roundTrip(OrderIdSequence.INSTANCE) == OrderIdSequence.INSTANCE ? "AN TOÀN (vẫn là INSTANCE cũ)" : "BỊ PHÁ"));
    }

    static Object roundTrip(Object o) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) { out.writeObject(o); }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) { return in.readObject(); }
    }
}
