package com.tutorial.javacore.exceptions;

import java.util.ArrayList;
import java.util.List;

/**
 * <h2>Ba bẫy của finally: return ghi đè, giá trị "chốt" trước finally, exception trong finally che lỗi gốc</h2>
 *
 * <p>Xem {@code 01-java-core/03-generics-exceptions.md}, Phần 8 (8.3 Bẫy 1, 8.4 Bẫy 2, 8.5 Bẫy 3).
 *
 * <p>Khi try kết thúc (bằng return hay exception), JVM ghi nhớ "cách kết thúc" rồi chạy finally. Nếu finally
 * tự kết thúc bằng return/throw, cách kết thúc mới <b>thay thế hoàn toàn</b> cách cũ — exception gốc biến mất
 * không dấu vết. Còn nếu finally chỉ sửa biến, giá trị trả về đã được cất vào chỗ tạm từ trước nên không đổi
 * (nhưng nội dung object mutable thì vẫn sửa được — đúng quy tắc pass-by-value).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.exceptions.FinallyTrapsDemo}. Test: {@code ExceptionsDemoTest}.
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ol>
 *   <li>{@code placeOrderSwallowed()} trả 0 thay vì ném lỗi "Hết sức mua" — exception bị nuốt.</li>
 *   <li>{@code lockedQty()} trả 100, không phải 999.</li>
 *   <li>{@code auditTrail()} trả list CÓ dòng "finally" — sửa nội dung object thì caller thấy.</li>
 *   <li>{@code closeHidesRootCause()} ném lỗi "đóng kết nối thất bại", lỗi thật "timeout gửi lệnh" mất hẳn.</li>
 * </ol>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Xóa dòng {@code return 0;} trong finally của {@code placeOrderSwallowed}: exception hiện ra đúng như mong đợi.</li>
 *   <li>Build với {@code javac -Xlint:finally}: compiler cảnh báo "finally clause cannot complete normally".</li>
 *   <li>Viết lại {@code closeHidesRootCause} bằng try-with-resources (xem {@code TryWithResourcesDemo}): lỗi đóng
 *       sẽ thành suppressed, lỗi gốc được giữ.</li>
 *   <li>Thêm {@code System.exit(0)} trong try của {@code lockedQty}: finally KHÔNG chạy — một trong số ít trường hợp.</li>
 * </ol>
 */
public class FinallyTrapsDemo {

    /** Bẫy 1: return trong finally nuốt exception. */
    @SuppressWarnings("finally")
    static int placeOrderSwallowed() {
        try {
            throw new IllegalStateException("Hết sức mua");
        } finally {
            return 0; // thay thế "cách kết thúc" bằng exception ở trên
        }
    }

    /** Bẫy 2a: giá trị primitive được chốt trước khi finally chạy. */
    static int lockedQty() {
        int qty = 100;
        try {
            return qty;   // 100 được cất vào biến tạm
        } finally {
            qty = 999;    // chỉ đổi biến local, không đổi giá trị đã cất
        }
    }

    /** Bẫy 2b: chốt REFERENCE, nội dung object vẫn sửa được. */
    static List<String> auditTrail() {
        List<String> trail = new ArrayList<>();
        trail.add("try");
        try {
            return trail;
        } finally {
            trail.add("finally"); // caller thấy dòng này
        }
    }

    /** Bẫy 3: exception trong finally che exception gốc (cách viết trước Java 7). */
    @SuppressWarnings("finally")
    static void closeHidesRootCause() {
        try {
            throw new RuntimeException("timeout gửi lệnh tới sàn");   // lỗi THẬT
        } finally {
            throw new IllegalStateException("đóng kết nối thất bại"); // thay thế lỗi thật
        }
    }

    public static void main(String[] args) {
        System.out.println("[KẾT QUẢ] Bẫy 1: placeOrderSwallowed() = " + placeOrderSwallowed()
                + " -> exception 'Hết sức mua' bị nuốt, caller tưởng thành công");
        System.out.println("[KẾT QUẢ] Bẫy 2a: lockedQty() = " + lockedQty() + " -> giá trị chốt trước finally");
        System.out.println("[KẾT QUẢ] Bẫy 2b: auditTrail() = " + auditTrail() + " -> object mutable vẫn bị sửa");
        try {
            closeHidesRootCause();
        } catch (RuntimeException e) {
            System.out.println("[KẾT QUẢ] Bẫy 3: caller nhận '" + e.getMessage() + "', suppressed = "
                    + e.getSuppressed().length + " -> lỗi gốc 'timeout' mất hẳn");
        }
    }
}
