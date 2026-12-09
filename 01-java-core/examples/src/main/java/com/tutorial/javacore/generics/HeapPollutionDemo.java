package com.tutorial.javacore.generics;

import java.util.Arrays;
import java.util.List;

/**
 * <h2>Heap pollution với varargs generic và vì sao cần {@code @SafeVarargs}</h2>
 *
 * <p>Xem {@code 01-java-core/03-generics-exceptions.md}, Phần 5 (5.1 raw type, 5.2 heap pollution và varargs
 * generic, 5.3 unchecked warning).
 *
 * <p><b>Heap pollution</b> = một biến kiểu tham số hóa (vd {@code List<String>}) trỏ tới object không thật sự
 * thuộc kiểu đó. Varargs generic {@code T...} thực chất là một mảng; do erasure, mảng đó có kiểu runtime là
 * {@code Object[]} (hoặc kiểu bound) chứ không phải {@code T[]}. Hai kịch bản:
 * <ol>
 *   <li><b>Trả mảng varargs ra ngoài</b>: {@code toArray(T... a)} được gọi từ trong một method generic khác →
 *       mảng tạo ra là {@code Object[]}, gán vào {@code String[]} → ClassCastException ở nơi KHÔNG có cast nào
 *       nhìn thấy được.</li>
 *   <li><b>Ghi vào mảng varargs</b>: {@code List<String>... lists} bị coi như {@code Object[]} rồi nhét
 *       {@code List<Integer>} vào → đọc ra thì nổ.</li>
 * </ol>
 * {@code @SafeVarargs} chỉ là lời hứa của lập trình viên "tôi không ghi vào và không để lộ mảng varargs";
 * {@code List.of(E...)}, {@code Arrays.asList(T...)} giữ lời hứa đó nên an toàn.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.generics.HeapPollutionDemo}
 *
 * <p><b>Kết quả mong đợi:</b> cả hai kịch bản in ra ClassCastException kèm giải thích.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Gọi trực tiếp {@code String[] arr = toArray("A", "B")} trong main: KHÔNG lỗi, vì tại chỗ gọi compiler biết
 *       T = String nên tạo đúng {@code String[]}. Lỗi chỉ xuất hiện khi đi qua thêm một tầng generic.</li>
 *   <li>Xóa {@code @SuppressWarnings} và build với {@code -Xlint:unchecked}: compiler cảnh báo "possible heap pollution".</li>
 *   <li>Sửa {@code pickTwo} trả về {@code List<T>} bằng {@code List.of(a, b)}: an toàn hoàn toàn — ưu tiên List hơn mảng generic.</li>
 * </ol>
 */
public class HeapPollutionDemo {

    @SafeVarargs // NÓI DỐI: method này để lộ mảng varargs ra ngoài — chính là thứ @SafeVarargs cấm
    static <T> T[] toArray(T... items) {
        return items;
    }

    static <T> T[] pickTwo(T a, T b) {
        return toArray(a, b); // ở đây T đã bị erase → compiler tạo new Object[]{a, b}
    }

    @SuppressWarnings("unchecked")
    static void dangerous(List<String>... lists) {
        Object[] array = lists;               // mảng covariant: gán được
        array[0] = List.of(42);               // heap pollution: List<Integer> nằm trong "List<String>[]"
        String s = lists[0].get(0);           // cast ẩn sang String → nổ
        System.out.println(s);
    }

    public static void main(String[] args) {
        try {
            String[] pair = pickTwo("VNM", "FPT"); // cast ẩn Object[] → String[]
            System.out.println(Arrays.toString(pair));
        } catch (ClassCastException e) {
            System.out.println("[KẾT QUẢ] kịch bản 1 (lộ mảng varargs): " + e.getMessage());
        }

        try {
            dangerous(List.of("VNM"));
        } catch (ClassCastException e) {
            System.out.println("[KẾT QUẢ] kịch bản 2 (ghi vào mảng varargs): " + e.getMessage());
        }
    }
}
