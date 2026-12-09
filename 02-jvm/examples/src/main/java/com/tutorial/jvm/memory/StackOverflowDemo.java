package com.tutorial.jvm.memory;

/**
 * <h2>StackOverflowError: mỗi thread có một JVM stack kích thước cố định</h2>
 *
 * <p>Xem {@code 02-jvm/01-jvm-memory-gc.md}, Phần 2.3 (JVM Stack: frame, local variables, operand stack) và
 * {@code 02-jvm/02-classloading-jit-tuning.md}, Phần 6.1 (flag bộ nhớ, {@code -Xss}).
 *
 * <p>Mỗi lời gọi method đẩy một <b>frame</b> lên stack của thread (chứa biến local, operand stack, địa chỉ trả về).
 * Đệ quy không có điểm dừng làm stack tràn → {@code StackOverflowError} (là {@code Error}, không phải Exception).
 * Độ sâu tối đa phụ thuộc kích thước stack ({@code -Xss}, mặc định thường 1MB trên Linux/Windows 64-bit) và kích
 * thước frame (nhiều biến local → frame to → ít tầng hơn).
 *
 * <p>Tình huống thật: {@code toString()}/{@code equals()}/{@code hashCode()} của hai entity JPA trỏ hai chiều gọi lẫn
 * nhau, hoặc Jackson serialize quan hệ vòng tròn — demo cuối mô phỏng đúng kiểu lỗi này.
 *
 * <p><b>Cách chạy:</b>
 * <pre>
 * mvn -q -f 02-jvm/examples/pom.xml compile
 * java -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.StackOverflowDemo
 * java -Xss256k -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.StackOverflowDemo
 * java -Xss4m   -cp 02-jvm/examples/target/classes com.tutorial.jvm.memory.StackOverflowDemo
 * </pre>
 *
 * <p><b>Kết quả mong đợi:</b> độ sâu cỡ vài nghìn đến vài chục nghìn tầng (khác nhau mỗi lần chạy và tùy JIT);
 * method nhiều biến local đạt độ sâu thấp hơn; {@code -Xss4m} sâu hơn nhiều so với {@code -Xss256k}; ví dụ
 * toString vòng tròn cũng ném StackOverflowError.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Chạy cùng lệnh nhiều lần: độ sâu dao động vì JIT biên dịch method giữa chừng (frame của code đã biên dịch
 *       khác kích thước frame của interpreter). Thêm {@code -Xint} để thấy con số ổn định hơn.</li>
 *   <li>Đổi đệ quy {@code depth} thành vòng lặp: không bao giờ tràn — Java KHÔNG có tail-call optimization.</li>
 *   <li>Tạo thread mới với stack size riêng: {@code new Thread(null, task, "big", 64 * 1024 * 1024)} — tham số thứ 4
 *       là gợi ý stack size cho riêng thread đó.</li>
 * </ol>
 */
public class StackOverflowDemo {

    static int depth;

    static void recurse() {
        depth++;
        recurse();
    }

    static void recurseFatFrame(long a, long b, long c, long d) {
        long e = a + 1, f = b + 1, g = c + 1, h = d + 1, i = e + f, j = g + h; // thêm biến local → frame to hơn
        depth++;
        recurseFatFrame(e, f, g + i, h + j);
    }

    static final class Account {
        final String id;
        Customer owner;

        Account(String id) {
            this.id = id;
        }

        @Override
        public String toString() {
            return "Account{id=" + id + ", owner=" + owner + "}"; // gọi owner.toString()
        }
    }

    static final class Customer {
        final String name;
        Account account;

        Customer(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return "Customer{name=" + name + ", account=" + account + "}"; // lại gọi account.toString() → vòng tròn
        }
    }

    public static void main(String[] args) {
        depth = 0;
        try {
            recurse();
        } catch (StackOverflowError e) {
            System.out.println("[KẾT QUẢ] đệ quy frame nhỏ: tràn ở độ sâu " + depth);
        }

        depth = 0;
        try {
            recurseFatFrame(1, 2, 3, 4);
        } catch (StackOverflowError e) {
            System.out.println("[KẾT QUẢ] đệ quy frame to : tràn ở độ sâu " + depth + " (thấp hơn vì mỗi frame tốn chỗ hơn)");
        }

        Account acc = new Account("ACC001");
        Customer cus = new Customer("Nguyễn Văn A");
        acc.owner = cus;
        cus.account = acc;
        try {
            System.out.println(acc);
        } catch (StackOverflowError e) {
            System.out.println("[KẾT QUẢ] toString quan hệ hai chiều -> StackOverflowError (lỗi kinh điển với entity JPA/Lombok @Data)");
        }
    }
}
