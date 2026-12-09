package com.tutorial.javacore.collections;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * <h2>Iterator fail-fast, ConcurrentModificationException và cách xóa đúng khi duyệt</h2>
 *
 * <p>Xem {@code 01-java-core/02-collections-framework.md}, Phần 9 (9.1 hiện tượng, 9.2 cơ chế {@code modCount},
 * 9.3 cách xóa đúng, 9.4 fail-safe: snapshot).
 *
 * <p>ArrayList giữ một bộ đếm {@code modCount}, tăng mỗi lần thay đổi cấu trúc (add/remove). Iterator nhớ
 * {@code expectedModCount} lúc tạo; mỗi lần {@code next()} nó so hai số, lệch là ném CME. Vòng for-each
 * chính là iterator trá hình, nên {@code list.remove(x)} trong for-each làm lệch bộ đếm.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.collections.FailFastIteratorDemo}. Test: {@code CollectionsDemoTest}.
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ol>
 *   <li>Xóa lệnh đã hủy trong for-each → CME.</li>
 *   <li>Xóa đúng PHẦN TỬ ÁP CHÓT → KHÔNG có CME nhưng phần tử cuối bị bỏ qua không được kiểm tra! (vì
 *       {@code hasNext()} so {@code cursor != size} và trả false sớm). Đây là câu follow-up hay bị hỏi:
 *       "fail-fast chỉ là best-effort, không được dựa vào nó để phát hiện lỗi".</li>
 *   <li>{@code Iterator.remove()} và {@code removeIf} → đúng.</li>
 *   <li>CopyOnWriteArrayList: duyệt trên snapshot, sửa thoải mái, không CME, nhưng vòng lặp không thấy phần tử mới.</li>
 * </ol>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code removeInForEach}, đổi trạng thái của lệnh áp chót/lệnh cuối để xem lúc nào CME, lúc nào lặng lẽ sai.</li>
 *   <li>Thay {@code list.remove(o)} bằng {@code list.set(i, ...)}: set không đổi cấu trúc (không tăng modCount) → không CME.</li>
 *   <li>Đổi {@code ArrayList} thành {@code CopyOnWriteArrayList} trong {@code removeInForEach}: hết CME, nhưng mỗi lần
 *       ghi chép lại cả mảng — chỉ hợp khi đọc nhiều ghi ít (danh sách listener).</li>
 * </ol>
 */
public class FailFastIteratorDemo {

    record Order(String id, String status) {
        boolean cancelled() {
            return status.equals("CANCELLED");
        }
    }

    /** Cách SAI: remove trong for-each. Trả về danh sách còn lại (nếu không bị CME). */
    static List<Order> removeInForEach(List<Order> source) {
        List<Order> list = new ArrayList<>(source);
        for (Order o : list) {
            if (o.cancelled()) {
                list.remove(o); // tăng modCount → next() kế tiếp ném CME
            }
        }
        return list;
    }

    /** Cách ĐÚNG 1: Iterator.remove() đồng bộ lại expectedModCount. */
    static List<Order> removeWithIterator(List<Order> source) {
        List<Order> list = new ArrayList<>(source);
        for (Iterator<Order> it = list.iterator(); it.hasNext(); ) {
            if (it.next().cancelled()) {
                it.remove();
            }
        }
        return list;
    }

    /** Cách ĐÚNG 2 (Java 8+): removeIf — gọn và nhanh hơn (dồn mảng một lần). */
    static List<Order> removeWithRemoveIf(List<Order> source) {
        List<Order> list = new ArrayList<>(source);
        list.removeIf(Order::cancelled);
        return list;
    }

    public static void main(String[] args) {
        List<Order> orders = List.of(
                new Order("O1", "NEW"),
                new Order("O2", "CANCELLED"),
                new Order("O3", "NEW"),
                new Order("O4", "FILLED"));
        try {
            removeInForEach(orders);
        } catch (ConcurrentModificationException e) {
            System.out.println("[KẾT QUẢ] remove trong for-each -> ConcurrentModificationException");
        }

        // Áp chót bị hủy, phần tử cuối CŨNG bị hủy: không CME nhưng O4 lọt lưới
        List<Order> tricky = List.of(
                new Order("O1", "NEW"),
                new Order("O3", "CANCELLED"),
                new Order("O4", "CANCELLED"));
        System.out.println("[KẾT QUẢ] xóa phần tử áp chót -> không CME, còn lại: " + removeInForEach(tricky)
                + "  <- O4 CANCELLED vẫn còn! (hasNext() trả false sớm vì size giảm)");

        System.out.println("[KẾT QUẢ] Iterator.remove(): " + removeWithIterator(orders));
        System.out.println("[KẾT QUẢ] removeIf()       : " + removeWithRemoveIf(orders));

        List<Order> cow = new CopyOnWriteArrayList<>(orders);
        int seen = 0;
        for (Order o : cow) {          // iterator duyệt trên mảng snapshot lúc bắt đầu
            seen++;
            cow.add(new Order(o.id() + "-copy", "NEW"));
        }
        System.out.println("[KẾT QUẢ] CopyOnWriteArrayList: duyệt " + seen + " phần tử, size sau = " + cow.size()
                + " -> không CME, vòng lặp không thấy phần tử thêm vào (snapshot)");
    }
}
