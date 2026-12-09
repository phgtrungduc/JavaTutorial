package com.tutorial.javacore.exceptions;

import java.util.ArrayList;
import java.util.List;

/**
 * <h2>try-with-resources: thứ tự đóng ngược và suppressed exception</h2>
 *
 * <p>Xem {@code 01-java-core/03-generics-exceptions.md}, Phần 9 (9.2 ngữ nghĩa từng bước, 9.3 xem thứ tự đóng
 * và suppressed exception, 9.6 liên hệ JDBC) và Phần 10.2 (exception chaining).
 *
 * <p>Mô phỏng một phiên gửi lệnh: mở {@code Connection} tới sàn, rồi mở {@code OrderSession} trên connection đó.
 * Cả hai đều ném lỗi khi đóng, và thân try cũng ném lỗi gửi lệnh. try-with-resources đảm bảo:
 * <ol>
 *   <li>Đóng theo thứ tự NGƯỢC khai báo (session trước, connection sau) vì cái sau phụ thuộc cái trước.</li>
 *   <li>Lỗi trong thân try là lỗi chính được ném ra; lỗi khi đóng được gắn vào qua {@code addSuppressed}.</li>
 *   <li>Khối catch chạy SAU khi mọi resource đã đóng.</li>
 * </ol>
 * Cuối cùng là exception chaining: bọc lỗi kỹ thuật vào lỗi nghiệp vụ, giữ {@code cause}.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.exceptions.TryWithResourcesDemo}. Test: {@code ExceptionsDemoTest}.
 *
 * <p><b>Kết quả mong đợi:</b> log theo thứ tự {@code open conn, open session, send, close session, close conn, catch};
 * exception chính "Sàn từ chối lệnh" có 2 suppressed; {@code OrderRejectedException} có cause là lỗi gốc.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Cho {@code send} KHÔNG ném lỗi: lúc này lỗi đóng session trở thành exception chính, lỗi đóng connection là
 *       suppressed của nó.</li>
 *   <li>Cho constructor của {@code OrderSession} ném lỗi: chỉ connection được đóng (resource chưa khởi tạo xong thì
 *       không có gì để đóng).</li>
 *   <li>Trong catch, bỏ tham số {@code e} khi tạo {@code OrderRejectedException}: stack trace gốc biến mất — đừng bao giờ
 *       "nuốt" cause khi bọc exception.</li>
 * </ol>
 */
public class TryWithResourcesDemo {

    static final List<String> LOG = new ArrayList<>();

    static final class Connection implements AutoCloseable {
        Connection() {
            LOG.add("open conn");
        }

        @Override
        public void close() {
            LOG.add("close conn");
            throw new IllegalStateException("lỗi đóng connection");
        }
    }

    static final class OrderSession implements AutoCloseable {
        OrderSession(Connection conn) {
            LOG.add("open session");
        }

        void send(String order) {
            LOG.add("send " + order);
            throw new IllegalArgumentException("Sàn từ chối lệnh: " + order);
        }

        @Override
        public void close() {
            LOG.add("close session");
            throw new IllegalStateException("lỗi đóng session");
        }
    }

    /** Exception nghiệp vụ (unchecked), luôn giữ cause. */
    static final class OrderRejectedException extends RuntimeException {
        OrderRejectedException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Trả về exception bắt được để main và test cùng soi. */
    static RuntimeException sendOrder(String order) {
        LOG.clear();
        try (Connection conn = new Connection();
             OrderSession session = new OrderSession(conn)) {
            session.send(order);
            return null;
        } catch (RuntimeException e) {
            LOG.add("catch");               // chạy sau khi cả 2 resource đã đóng
            return e;
        }
    }

    public static void main(String[] args) {
        RuntimeException e = sendOrder("BUY VNM 100@70000");
        System.out.println("[KẾT QUẢ] thứ tự: " + LOG);
        System.out.println("[KẾT QUẢ] exception chính: " + e.getMessage());
        for (Throwable s : e.getSuppressed()) {
            System.out.println("           suppressed: " + s.getMessage());
        }

        OrderRejectedException wrapped = new OrderRejectedException("Đặt lệnh thất bại", e);
        System.out.println("[KẾT QUẢ] chaining: '" + wrapped.getMessage() + "' caused by '"
                + wrapped.getCause().getMessage() + "'");
        System.out.println("\nStack trace đầy đủ (để thấy 'Suppressed:' và 'Caused by:'):");
        wrapped.printStackTrace(System.out);
    }
}
