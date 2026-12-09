package com.tutorial.javacore.oop;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * <h2>equals/hashCode sai làm HashSet/HashMap "mất" phần tử</h2>
 *
 * <p>Xem {@code 01-java-core/01-oop-va-ngon-ngu-co-ban.md}, Phần 3 (3.2 tìm object "bằng nhau" trong
 * HashSet nhưng không thấy, 3.3 HashMap dùng hashCode và equals thế nào, 3.5 contract hashCode),
 * và {@code 01-java-core/02-collections-framework.md}, Phần 3.9 (key mutable: lỗi production kinh điển).
 *
 * <p>HashMap tìm key theo HAI bước: (1) dùng {@code hashCode()} để chọn bucket, (2) trong bucket đó mới dùng
 * {@code equals()} để so. Nếu hai object "bằng nhau" theo equals mà hashCode khác nhau, bước (1) đã đi sai
 * bucket nên bước (2) không bao giờ được chạy → "không tìm thấy".
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.oop.EqualsHashCodeDemo}. Test: {@code EqualsHashCodeDemoTest}.
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ol>
 *   <li>{@code BrokenTicker} (chỉ override equals): {@code equals} trả true nhưng {@code contains} trả false,
 *       và Set chứa 2 phần tử "trùng nhau".</li>
 *   <li>{@code GoodTicker}: contains true, Set chỉ 1 phần tử.</li>
 *   <li>{@code MutableOrderKey}: sau khi đổi field tham gia hashCode, {@code map.get(key)} trả null dù
 *       key vẫn nằm trong map (duyệt entrySet vẫn thấy) — map "rò rỉ" một entry không ai lấy ra được.</li>
 * </ol>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Thêm {@code hashCode()} vào {@code BrokenTicker} (dùng {@code Objects.hash(symbol)}): kết quả 1 hết sai.</li>
 *   <li>Cho {@code hashCode()} của GoodTicker trả hằng số {@code 42}: vẫn ĐÚNG (contract cho phép) nhưng mọi
 *       key dồn vào một bucket → HashMap thoái hóa thành list/cây, chậm hẳn. Đúng ≠ tốt.</li>
 *   <li>Đổi {@code MutableOrderKey} thành {@code record}: field là final, không thể đổi sau khi put → lỗi biến mất.
 *       Đây là lý do key của Map nên immutable.</li>
 * </ol>
 */
public class EqualsHashCodeDemo {

    /** SAI: override equals nhưng quên hashCode → dùng hashCode của Object (theo identity). */
    static final class BrokenTicker {
        final String symbol;

        BrokenTicker(String symbol) {
            this.symbol = symbol;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof BrokenTicker other && symbol.equals(other.symbol);
        }
        // thiếu hashCode() — vi phạm contract: equals true thì hashCode phải bằng nhau
    }

    /** ĐÚNG: equals và hashCode cùng dựa trên một tập field. */
    static final class GoodTicker {
        final String symbol;

        GoodTicker(String symbol) {
            this.symbol = symbol;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof GoodTicker other && symbol.equals(other.symbol);
        }

        @Override
        public int hashCode() {
            return symbol.hashCode();
        }
    }

    /** equals/hashCode viết đúng, NHƯNG field mutable → nguy hiểm khi làm key. */
    static final class MutableOrderKey {
        String account;
        String symbol;

        MutableOrderKey(String account, String symbol) {
            this.account = account;
            this.symbol = symbol;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof MutableOrderKey k && account.equals(k.account) && symbol.equals(k.symbol);
        }

        @Override
        public int hashCode() {
            return Objects.hash(account, symbol);
        }
    }

    static boolean brokenSetContains() {
        Set<BrokenTicker> set = new HashSet<>();
        set.add(new BrokenTicker("VNM"));
        return set.contains(new BrokenTicker("VNM"));
    }

    static boolean goodSetContains() {
        Set<GoodTicker> set = new HashSet<>();
        set.add(new GoodTicker("VNM"));
        return set.contains(new GoodTicker("VNM"));
    }

    /** Trả về map sau khi key đã bị "đột biến" — dùng cho cả main lẫn test. */
    static Map<MutableOrderKey, Long> mapWithMutatedKey(MutableOrderKey key) {
        Map<MutableOrderKey, Long> positions = new HashMap<>();
        positions.put(key, 1_000L);
        key.symbol = "FPT"; // hashCode đổi, nhưng entry vẫn nằm ở bucket tính theo hash CŨ
        return positions;
    }

    public static void main(String[] args) {
        BrokenTicker b1 = new BrokenTicker("VNM");
        BrokenTicker b2 = new BrokenTicker("VNM");
        Set<BrokenTicker> brokenSet = new HashSet<>(Set.of(b1));
        brokenSet.add(b2);
        System.out.println("[BrokenTicker] equals = " + b1.equals(b2)
                + ", hashCode = " + b1.hashCode() + " vs " + b2.hashCode());
        System.out.println("[KẾT QUẢ] contains = " + brokenSetContains() + ", size = " + brokenSet.size()
                + " (mong đợi true / 1) -> sai vì thiếu hashCode, hai object rơi vào hai bucket khác nhau");

        System.out.println("[KẾT QUẢ] GoodTicker contains = " + goodSetContains() + " -> đúng");

        MutableOrderKey key = new MutableOrderKey("ACC001", "VNM");
        Map<MutableOrderKey, Long> positions = mapWithMutatedKey(key);
        System.out.println("[KẾT QUẢ] sau khi đổi key.symbol: get(key) = " + positions.get(key)
                + ", containsKey = " + positions.containsKey(key)
                + ", size = " + positions.size());
        boolean foundByScan = positions.keySet().stream().anyMatch(k -> k == key);
        System.out.println("           duyệt keySet vẫn thấy key? " + foundByScan
                + " -> entry 'mồ côi': có trong map nhưng tra theo hash không ra (memory leak tiềm tàng)");
    }
}

enum Operation {
    PLUS("+") {
        @Override public double apply(double a, double b) { return a + b; }
    },
    MINUS("-") {
        @Override public double apply(double a, double b) { return a - b; }
    };

    MULTI("*") {
        @Override public double apply(double a, double b) { return a * b; }
    };

    private final String symbol;

    Operation(String symbol) { this.symbol = symbol; } // constructor của enum ngầm là private

    public abstract double apply(double a, double b);  // mỗi hằng BẮT BUỘC cài đặt
    // (gọi là constant-specific method)
    public String symbol() { return symbol; }

    // Tra cứu ngược theo symbol: tạo map một lần, lưu trong static field
    private static final java.util.Map<String, Operation> BY_SYMBOL =
            java.util.Arrays.stream(values())
                    .collect(java.util.stream.Collectors.toMap(Operation::symbol, op -> op));

    public static java.util.Optional<Operation> fromSymbol(String s) {
        return java.util.Optional.ofNullable(BY_SYMBOL.get(s));
    }
}

enum Operation2 {
    PLUS("+"),
    MINUS("-"),

    MULTI("*");
    private final String symbol;

    Operation2(String symbol) {
        this.symbol = symbol;
    }
}

class Check {
    public void check(Operation2 a) {
        switch (a) {
            case Operation2.PLUS:
                return;
            case Operation2.MINUS:
                System.out.println(1);
                return;
            case Operation2.MULTI:
                System.out.println(2);
                return;
        }


    }
}
