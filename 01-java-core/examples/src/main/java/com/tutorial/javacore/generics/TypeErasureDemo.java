package com.tutorial.javacore.generics;

import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * <h2>Type erasure: generic chỉ tồn tại lúc compile</h2>
 *
 * <p>Xem {@code 01-java-core/03-generics-exceptions.md}, Phần 2 (2.2 compiler kiểm tra rồi xóa, 2.3 bridge method,
 * 2.4 hệ quả, 2.5 thông tin generic nào còn lại lúc runtime).
 *
 * <p>Compiler kiểm tra kiểu, chèn cast cần thiết, rồi XÓA tham số kiểu: {@code List<String>} và
 * {@code List<Integer>} lúc chạy cùng là {@code ArrayList}. Hệ quả: không {@code new T()}, không
 * {@code instanceof List<String>}, không overload {@code f(List<String>)} và {@code f(List<Integer>)}.
 * Tuy nhiên kiểu generic ghi trong <b>khai báo</b> (field, method signature, superclass) vẫn nằm trong file
 * .class (attribute Signature) và đọc được bằng reflection — đây là mẹo mà Jackson {@code TypeReference},
 * Spring {@code ParameterizedTypeReference} dùng.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.generics.TypeErasureDemo}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ol>
 *   <li>{@code strings.getClass() == ints.getClass()} → true.</li>
 *   <li>Qua raw type, nhét được Integer vào {@code List<String>}; lỗi chỉ nổ ra ở chỗ ĐỌC (ClassCastException
 *       tại cast ẩn do compiler chèn), cách xa chỗ gây lỗi.</li>
 *   <li>Bridge method: class {@code PriceComparator implements Comparator<Long>} có HAI method {@code compare}:
 *       {@code compare(Long, Long)} và {@code compare(Object, Object)} (synthetic, bridge = true).</li>
 *   <li>Reflection đọc được {@code List<java.lang.Long>} từ khai báo của subclass ẩn danh (super type token).</li>
 * </ol>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Bỏ comment dòng {@code if (any instanceof List<String>)}: lỗi compile — runtime không có thông tin để kiểm.</li>
 *   <li>Chạy {@code javap -p -c -cp 01-java-core/examples/target/classes
 *       'com.tutorial.javacore.generics.TypeErasureDemo$PriceComparator'} để thấy bridge method gọi sang method thật.</li>
 *   <li>Bỏ {@code {}} ở {@code new TypeToken<List<Long>>() {}}: không còn subclass ẩn danh → không có generic superclass
 *       để đọc, mẹo super type token không hoạt động (thực ra sẽ lỗi compile vì TypeToken là abstract).</li>
 * </ol>
 */
public class TypeErasureDemo {

    static class PriceComparator implements Comparator<Long> {
        @Override
        public int compare(Long a, Long b) {
            return Long.compare(a, b);
        }
    }

    /** Super type token: subclass ẩn danh "đóng băng" tham số kiểu vào khai báo superclass. */
    abstract static class TypeToken<T> {
        java.lang.reflect.Type type() {
            return ((ParameterizedType) getClass().getGenericSuperclass()).getActualTypeArguments()[0];
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void main(String[] args) {
        List<String> strings = new ArrayList<>();
        List<Integer> ints = new ArrayList<>();
        System.out.println("[KẾT QUẢ] cùng class lúc runtime? " + (strings.getClass() == ints.getClass())
                + " (" + strings.getClass().getName() + ")");
        Object any = strings;
        // if (any instanceof List<String>) {}  // lỗi compile: Object không thể cast an toàn sang List<String>
        System.out.println("           any instanceof List<?> = " + (any instanceof List<?>)
                + " (chỉ kiểm được phần 'List', không kiểm được <String>)");

        List raw = strings;   // raw type: tắt kiểm tra kiểu
        raw.add(42);          // compile chỉ cảnh báo unchecked, runtime không chặn vì List chỉ chứa Object
        System.out.println("           đã nhét Integer vào List<String>, size = " + strings.size());
        try {
            String first = strings.get(0); // compiler chèn (String) ở đây → nổ tại chỗ đọc
            System.out.println(first);
        } catch (ClassCastException e) {
            System.out.println("[KẾT QUẢ] ClassCastException ở chỗ ĐỌC, không phải chỗ ghi: " + e.getMessage());
        }

        System.out.println("Các method compare của PriceComparator:");
        for (Method m : PriceComparator.class.getDeclaredMethods()) {
            System.out.printf("   compare(%s, %s) bridge=%s synthetic=%s%n",
                    m.getParameterTypes()[0].getSimpleName(), m.getParameterTypes()[1].getSimpleName(),
                    m.isBridge(), m.isSynthetic());
        }

        java.lang.reflect.Type captured = new TypeToken<List<Long>>() {}.type();
        System.out.println("[KẾT QUẢ] super type token đọc được: " + captured
                + " -> generic trong KHAI BÁO vẫn còn trong .class");
    }
}
