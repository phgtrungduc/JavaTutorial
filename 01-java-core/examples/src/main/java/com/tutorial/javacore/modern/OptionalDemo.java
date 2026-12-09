package com.tutorial.javacore.modern;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * <h2>Optional dùng đúng và dùng sai; orElse vs orElseGet</h2>
 *
 * <p>Xem {@code 01-java-core/04-java8-den-21-features.md}, Phần 7 (7.1 ý tưởng, 7.2 {@code orElse} vs
 * {@code orElseGet}, 7.3 nên và không nên).
 *
 * <p>Optional sinh ra để làm <b>kiểu trả về</b> của method "có thể không có kết quả", buộc caller phải nghĩ tới
 * trường hợp rỗng. Bẫy hay bị hỏi nhất: {@code orElse(x)} LUÔN tính {@code x} (đối số được tính trước khi gọi
 * method), còn {@code orElseGet(supplier)} chỉ gọi supplier khi rỗng. Nếu {@code x} là một lời gọi DB/HTTP thì
 * {@code orElse} gây truy vấn thừa ngay cả khi đã có giá trị.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.modern.OptionalDemo}. Test: {@code ModernJavaDemoTest}.
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ol>
 *   <li>Tìm thấy tài khoản ACC001, nhưng {@code orElse(loadFromCore())} vẫn gọi core 1 lần; {@code orElseGet} gọi 0 lần.</li>
 *   <li>Chuỗi {@code map/filter/orElseThrow} thay cho if-null lồng nhau.</li>
 *   <li>{@code Optional.of(null)} ném NPE; {@code get()} trên Optional rỗng ném {@code NoSuchElementException}.</li>
 * </ol>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi id tìm kiếm thành "ACC999": giờ cả hai cách đều gọi core 1 lần, kết quả giống nhau.</li>
 *   <li>Thử viết {@code if (opt.isPresent()) return opt.get();}: chạy được nhưng chỉ là null-check dài hơn — anti-pattern.</li>
 *   <li>Đổi field của một record/entity thành {@code Optional<String>}: không nên — Optional không Serializable, tốn object,
 *       và không được thiết kế cho field/tham số (xem 7.3).</li>
 * </ol>
 */
public class OptionalDemo {

    record Account(String id, String owner, long cashBalance) {}

    static final Map<String, Account> CACHE = Map.of("ACC001", new Account("ACC001", "Nguyễn Văn A", 50_000_000));
    static final AtomicInteger CORE_CALLS = new AtomicInteger();

    static Optional<Account> findInCache(String id) {
        return Optional.ofNullable(CACHE.get(id)); // ofNullable: chấp nhận null → Optional.empty()
    }

    /** Giả lập gọi hệ thống core — đắt. */
    static Account loadFromCore() {
        CORE_CALLS.incrementAndGet();
        return new Account("UNKNOWN", "từ core", 0);
    }

    static int coreCallsWithOrElse(String id) {
        CORE_CALLS.set(0);
        findInCache(id).orElse(loadFromCore());        // loadFromCore() chạy TRƯỚC khi orElse được gọi
        return CORE_CALLS.get();
    }

    static int coreCallsWithOrElseGet(String id) {
        CORE_CALLS.set(0);
        findInCache(id).orElseGet(OptionalDemo::loadFromCore); // chỉ gọi khi rỗng
        return CORE_CALLS.get();
    }

    static long buyingPower(String id) {
        return findInCache(id)
                .filter(a -> a.cashBalance() > 0)
                .map(Account::cashBalance)
                .orElseThrow(() -> new IllegalArgumentException("Tài khoản không tồn tại hoặc hết tiền: " + id));
    }

    public static void main(String[] args) {
        System.out.println("[KẾT QUẢ] orElse    gọi core " + coreCallsWithOrElse("ACC001") + " lần (dù cache có sẵn)");
        System.out.println("[KẾT QUẢ] orElseGet gọi core " + coreCallsWithOrElseGet("ACC001") + " lần");

        System.out.println("[KẾT QUẢ] sức mua ACC001 = " + buyingPower("ACC001"));
        try {
            buyingPower("ACC999");
        } catch (IllegalArgumentException e) {
            System.out.println("[KẾT QUẢ] " + e.getMessage());
        }

        try {
            Optional.of(null);
        } catch (NullPointerException e) {
            System.out.println("[KẾT QUẢ] Optional.of(null) -> NPE, phải dùng ofNullable");
        }
        try {
            findInCache("ACC999").get();
        } catch (java.util.NoSuchElementException e) {
            System.out.println("[KẾT QUẢ] get() trên Optional rỗng -> " + e.getMessage());
        }
    }
}
