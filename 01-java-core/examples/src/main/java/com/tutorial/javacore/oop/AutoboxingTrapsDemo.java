package com.tutorial.javacore.oop;

import java.util.HashMap;
import java.util.Map;

/**
 * <h2>Wrapper class &amp; autoboxing: Integer cache, NPE khi unboxing, bẫy toán tử ba ngôi</h2>
 *
 * <p>Xem {@code 01-java-core/01-oop-va-ngon-ngu-co-ban.md}, Phần 12 (12.2 autoboxing/unboxing và NPE,
 * 12.3 Integer cache -128..127, 12.5 bẫy với toán tử ba ngôi).
 *
 * <p>{@code Integer x = 127} được compiler dịch thành {@code Integer.valueOf(127)}. {@code valueOf} trả object
 * có sẵn trong cache cho khoảng -128..127, ngoài khoảng đó tạo object mới. Vì thế {@code ==} giữa hai Integer
 * "đúng" với số nhỏ và "sai" với số lớn — bug chỉ xuất hiện khi khối lượng lệnh vượt 127!
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.oop.AutoboxingTrapsDemo}
 *
 * <p><b>Kết quả mong đợi:</b> 127 == 127 → true; 1000 == 1000 → false; equals → true;
 * unboxing một {@code null} từ Map → NullPointerException; biểu thức ba ngôi trộn {@code Integer} và {@code int}
 * cũng ném NPE dù nhìn qua không có phép tính nào.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Chạy với {@code -XX:AutoBoxCacheMax=2000} (vd {@code java -XX:AutoBoxCacheMax=2000 <file>.java}):
 *       1000 == 1000 thành true. Chứng tỏ đây là chi tiết cài đặt, không được dựa vào.</li>
 *   <li>Trong bẫy ba ngôi, đổi {@code 0} thành {@code Integer.valueOf(0)}: hai nhánh cùng kiểu Integer nên
 *       không còn unboxing, hết NPE.</li>
 *   <li>Đổi {@code Map<String, Integer>} sang {@code getOrDefault(symbol, 0)}: cách an toàn để tránh NPE.</li>
 * </ol>
 */
public class AutoboxingTrapsDemo {

    public static void main(String[] args) {
        Integer small1 = 127, small2 = 127;
        Integer big1 = 1000, big2 = 1000;
        System.out.println("[KẾT QUẢ] Integer 127 == 127   : " + (small1 == small2) + "  -> cùng object trong cache");
        System.out.println("[KẾT QUẢ] Integer 1000 == 1000 : " + (big1 == big2) + " -> hai object khác nhau");
        System.out.println("[KẾT QUẢ] 1000 equals 1000     : " + big1.equals(big2) + "  -> luôn dùng equals cho wrapper");

        Map<String, Integer> filledQty = new HashMap<>();
        filledQty.put("VNM", 500);
        try {
            int qty = filledQty.get("FPT"); // get trả null, unboxing null.intValue() → NPE
            System.out.println("không tới được đây " + qty);
        } catch (NullPointerException ex) {
            System.out.println("[KẾT QUẢ] unboxing null -> NPE: " + ex.getMessage());
        }

        Integer cachedQty = null;
        boolean useCache = true;
        try {
            // Hai nhánh là Integer và int → kiểu của cả biểu thức là int → cachedQty bị unbox → NPE
            Integer result = useCache ? cachedQty : 0;
            System.out.println("không tới được đây " + result);
        } catch (NullPointerException ex) {
            System.out.println("[KẾT QUẢ] bẫy ba ngôi Integer/int -> NPE dù gán vào Integer");
        }
    }
}
