package com.tutorial.javacore.collections;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.ListIterator;
import java.util.function.Supplier;

/**
 * <h2>ArrayList vs LinkedList: benchmark đơn giản phá "huyền thoại" LinkedList chèn nhanh</h2>
 *
 * <p>Xem {@code 01-java-core/02-collections-framework.md}, Phần 2 (2.1–2.3 so sánh và thực tế,
 * 2.4 bẫy {@code remove(int)} vs {@code remove(Object)}).
 *
 * <p>Sách giáo khoa nói "LinkedList chèn/xóa O(1)". Đúng — nhưng chỉ KHI ĐÃ ĐỨNG Ở node đó. Muốn tới vị trí
 * giữa danh sách phải đi bộ O(n) qua các node rải rác trong heap (cache miss liên tục), trong khi ArrayList
 * dùng {@code System.arraycopy} trên vùng nhớ liền kề, CPU chép cực nhanh. Thực tế ArrayList (hoặc ArrayDeque
 * cho hàng đợi) thắng gần như mọi trường hợp.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.collections.ArrayListVsLinkedListDemo}
 *
 * <p><b>Kết quả mong đợi</b> (số đo khác nhau tùy máy, đây KHÔNG phải benchmark chuẩn — muốn đo nghiêm túc
 * phải dùng JMH, xem 02-jvm về JIT warm-up):
 * <ul>
 *   <li>get(i) ngẫu nhiên: ArrayList nhanh hơn hàng trăm/nghìn lần.</li>
 *   <li>Chèn vào giữa bằng {@code add(index, x)}: ArrayList vẫn thắng, vì LinkedList tốn thời gian "đi bộ" tới index.</li>
 *   <li>Chèn đầu danh sách: LinkedList thắng (đây là trường hợp hiếm hoi nó có lợi — nhưng ArrayDeque còn tốt hơn).</li>
 *   <li>Bẫy {@code remove}: với {@code List<Integer>}, {@code remove(1)} xóa theo INDEX, không phải giá trị 1.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Tăng {@code SIZE} lên 200_000: khoảng cách get(i) càng lớn vì LinkedList đi bộ dài hơn.</li>
 *   <li>So hai dòng {@code add(size/2, x)} và {@code ListIterator.add ở giữa}: khi đã đứng sẵn ở node (iterator),
 *       LinkedList mới thật sự O(1) mỗi lần chèn và có thể thắng. Tăng {@code OPS} lên 20_000 để thấy rõ hơn.</li>
 *   <li>Đổi {@code list.remove(1)} thành {@code list.remove(Integer.valueOf(1))} và xem kết quả khác thế nào.</li>
 * </ol>
 */
public class ArrayListVsLinkedListDemo {

    static final int SIZE = 50_000;
    static final int OPS = 2_000;

    static List<Integer> filled(Supplier<List<Integer>> factory) {
        List<Integer> list = factory.get();
        for (int i = 0; i < SIZE; i++) list.add(i);
        return list;
    }

    static long randomGet(List<Integer> list) {
        long t0 = System.nanoTime();
        long sum = 0;
        java.util.Random rnd = new java.util.Random(1);
        for (int i = 0; i < OPS; i++) sum += list.get(rnd.nextInt(list.size()));
        if (sum == -1) System.out.println(sum);
        return (System.nanoTime() - t0) / 1_000;
    }

    static long insertMiddle(List<Integer> list) {
        long t0 = System.nanoTime();
        for (int i = 0; i < OPS; i++) list.add(list.size() / 2, i);
        return (System.nanoTime() - t0) / 1_000;
    }

    static long insertMiddleWithIterator(List<Integer> list) {
        long t0 = System.nanoTime();
        ListIterator<Integer> it = list.listIterator(list.size() / 2); // đi bộ tới giữa đúng MỘT lần
        for (int i = 0; i < OPS; i++) it.add(i);
        return (System.nanoTime() - t0) / 1_000;
    }

    static long insertHead(List<Integer> list) {
        long t0 = System.nanoTime();
        for (int i = 0; i < OPS; i++) list.add(0, i);
        return (System.nanoTime() - t0) / 1_000;
    }

    static void row(String name, java.util.function.ToLongFunction<List<Integer>> op) {
        // chạy 2 lần, lấy lần sau cho JIT kịp biên dịch (vẫn chỉ là ước lượng)
        op.applyAsLong(filled(ArrayList::new));
        op.applyAsLong(filled(LinkedList::new));
        long a = op.applyAsLong(filled(ArrayList::new));
        long l = op.applyAsLong(filled(LinkedList::new));
        System.out.printf("%-32s ArrayList = %8d µs | LinkedList = %8d µs%n", name, a, l);
    }

    public static void main(String[] args) {
        System.out.println("SIZE = " + SIZE + ", mỗi phép thử " + OPS + " thao tác");
        row("get(i) ngẫu nhiên", ArrayListVsLinkedListDemo::randomGet);
        row("add(size/2, x)", ArrayListVsLinkedListDemo::insertMiddle);
        row("ListIterator.add ở giữa", ArrayListVsLinkedListDemo::insertMiddleWithIterator);
        row("add(0, x) chèn đầu", ArrayListVsLinkedListDemo::insertHead);

        List<Integer> list = new ArrayList<>(List.of(10, 20, 1, 30));
        list.remove(1); // gọi remove(int index) — overload khớp chính xác với int được ưu tiên hơn boxing
        System.out.println("[KẾT QUẢ] [10, 20, 1, 30].remove(1) = " + list + " -> xóa phần tử ở INDEX 1, không phải số 1");
    }
}
