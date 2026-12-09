package com.tutorial.javacore.exceptions;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.function.Function;

/**
 * <h2>Checked vs unchecked, và vì sao checked exception "đánh nhau" với lambda</h2>
 *
 * <p>Xem {@code 01-java-core/03-generics-exceptions.md}, Phần 7 (7.1 ý tưởng ban đầu, 7.2 vì sao checked exception
 * gây tranh cãi, 7.3 bọc checked exception trong lambda) và Phần 12.1 ({@code @Transactional} rollback rule).
 *
 * <p>Checked exception (con của {@code Exception} nhưng không phải {@code RuntimeException}) bắt buộc phải catch
 * hoặc khai báo {@code throws}. Các functional interface chuẩn như {@code Function.apply} không khai báo
 * {@code throws}, nên lambda gọi method ném {@code IOException} sẽ không compile. Ba cách xử lý:
 * <ol>
 *   <li>try-catch ngay trong lambda và bọc thành {@code UncheckedIOException} (JDK có sẵn lớp này cho đúng mục đích).</li>
 *   <li>Viết helper {@code unchecked(...)} nhận một functional interface riêng có {@code throws Exception}.</li>
 *   <li>Không dùng stream cho đoạn đó — vòng for thường xử lý checked exception tự nhiên hơn.</li>
 * </ol>
 * Liên hệ Spring: mặc định {@code @Transactional} chỉ rollback với unchecked exception/Error; checked exception thì
 * COMMIT — một lý do nữa để code Spring hiện đại ưa unchecked.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.exceptions.CheckedInLambdaDemo}
 *
 * <p><b>Kết quả mong đợi:</b> tải giá thành công cho VNM, FPT; với mã "XXX" nhận {@code UncheckedIOException} có
 * cause là {@code IOException} gốc.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Bỏ comment dòng {@code .map(CheckedInLambdaDemo::loadPrice)}: lỗi compile "unreported exception IOException".</li>
 *   <li>Đổi {@code IOException} thành {@code IllegalArgumentException} trong {@code loadPrice}: không cần bọc gì nữa
 *       — đó chính là sự tiện lợi (và nguy hiểm: dễ quên xử lý) của unchecked.</li>
 * </ol>
 */
public class CheckedInLambdaDemo {

    static long loadPrice(String symbol) throws IOException {
        if (symbol.equals("XXX")) {
            throw new IOException("Không tìm thấy giá cho mã " + symbol);
        }
        return symbol.length() * 10_000L;
    }

    /** Functional interface riêng cho phép ném checked exception. */
    @FunctionalInterface
    interface ThrowingFunction<T, R> {
        R apply(T t) throws Exception;
    }

    static <T, R> Function<T, R> unchecked(ThrowingFunction<T, R> f) {
        return t -> {
            try {
                return f.apply(t);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
    }

    public static void main(String[] args) {
        // List.of("VNM").stream().map(CheckedInLambdaDemo::loadPrice).toList(); // không compile

        List<Long> prices = List.of("VNM", "FPT").stream()
                .map(unchecked(CheckedInLambdaDemo::loadPrice))
                .toList();
        System.out.println("[KẾT QUẢ] giá: " + prices);

        try {
            List.of("VNM", "XXX").stream().map(unchecked(CheckedInLambdaDemo::loadPrice)).toList();
        } catch (UncheckedIOException e) {
            System.out.println("[KẾT QUẢ] " + e.getClass().getSimpleName() + ", cause = "
                    + e.getCause().getClass().getSimpleName() + ": " + e.getCause().getMessage());
        }
    }
}
