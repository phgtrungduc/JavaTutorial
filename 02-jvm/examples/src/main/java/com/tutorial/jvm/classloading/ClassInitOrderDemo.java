package com.tutorial.jvm.classloading;

import java.util.ArrayList;
import java.util.List;

/**
 * <h2>Class initialization: khi nào static init chạy, thứ tự khởi tạo, holder idiom, class "hỏng vĩnh viễn"</h2>
 *
 * <p>Xem {@code 02-jvm/02-classloading-jit-tuning.md}, Phần 1.4 (Initialization: active use vs passive use, thread-safety,
 * holder idiom, bẫy static initializer) và {@code 01-java-core/01-oop-va-ngon-ngu-co-ban.md}, Phần 5.1 (static).
 *
 * <p>Mỗi kịch bản dùng bộ class RIÊNG, vì static init của một class chỉ chạy đúng một lần trong đời JVM —
 * dùng lại class ở kịch bản sau sẽ không thấy gì nữa. Mọi sự kiện được ghi vào {@code EVENTS} để in và để test.
 * <ol>
 *   <li><b>Passive use</b> (y hệt ví dụ trong .md): {@code Child.value} chỉ init {@code Parent}; đọc hằng
 *       compile-time, tạo mảng, lấy {@code .class} không init gì.</li>
 *   <li><b>Thứ tự đầy đủ khi {@code new}</b>: static cha → static con → (field + khối instance + constructor) của cha →
 *       của con. Lần {@code new} thứ hai không chạy lại static.</li>
 *   <li><b>Holder idiom</b>: nạp {@code PriceCache} không tạo singleton; chỉ khi gọi {@code getInstance()} lần đầu.</li>
 *   <li><b>Static init ném exception</b>: lần đầu {@code ExceptionInInitializerError}, các lần sau
 *       {@code NoClassDefFoundError: Could not initialize class} — đừng đi tìm jar thiếu!</li>
 * </ol>
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 02-jvm/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.jvm.classloading.ClassInitOrderDemo}
 * hoặc {@code java 02-jvm/examples/src/main/java/com/tutorial/jvm/classloading/ClassInitOrderDemo.java}.
 * Test: {@code ClassLoadingDemoTest}.
 *
 * <p><b>Kết quả mong đợi:</b> xem nhãn [KẾT QUẢ] của từng kịch bản; quan trọng nhất: "Child init" KHÔNG xuất hiện ở
 * kịch bản 1, và kịch bản 4 cho hai lỗi khác nhau ở lần 1 và lần 2.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Bỏ {@code final} ở {@code Parent.CONST}: không còn là compile-time constant → đọc nó sẽ init Parent.</li>
 *   <li>Đổi {@code CONST} thành {@code static final String CONST = String.valueOf("constant")}: vẫn final nhưng không
 *       phải constant expression → cũng init Parent.</li>
 *   <li>Thêm {@code Class.forName(ClassInitOrderDemo.class.getName() + "$Child")} vào kịch bản 1: forName mặc định
 *       INIT class → "Parent init", "Child init" xuất hiện. Dùng {@code Class.forName(name, false, loader)} thì không.</li>
 *   <li>Trong {@code Base}, gọi một method bị override từ constructor: method của lớp con chạy khi field của con chưa
 *       được gán (thấy null/0) — lý do không gọi method overridable trong constructor.</li>
 * </ol>
 */
public class ClassInitOrderDemo {

    static final List<String> EVENTS = new ArrayList<>();

    static void log(String event) {
        EVENTS.add(event);
    }

    // ---------- Kịch bản 1: passive use ----------
    static class Parent {
        static { log("Parent init"); }
        static int value = 10;
        static final String CONST = "constant"; // compile-time constant → được chép thẳng vào nơi dùng
    }

    static class Child extends Parent {
        static { log("Child init"); }
    }

    static List<String> passiveUse() {
        EVENTS.clear();
        log("value=" + Child.value);         // field khai báo ở Parent → chỉ init Parent
        log("CONST=" + Parent.CONST);        // không đụng tới Parent lúc chạy
        Parent[] arr = new Parent[10];       // tạo class mảng, không init Parent
        Class<?> c = Child.class;            // class literal không phải active use
        log("arr=" + arr.length + ", class=" + c.getSimpleName());
        return List.copyOf(EVENTS);
    }

    // ---------- Kịch bản 2: thứ tự khởi tạo đầy đủ ----------
    static class Base {
        static { log("Base: static block"); }
        private final String baseField = trace("Base: field");
        { log("Base: instance block"); }

        Base() {
            log("Base: constructor");
        }

        static String trace(String s) {
            log(s);
            return s;
        }
    }

    static class LimitOrder extends Base {
        static { log("LimitOrder: static block"); }
        private final String orderField = trace("LimitOrder: field");

        LimitOrder() {
            super(); // tường minh cho rõ: constructor cha chạy TRƯỚC field của con
            log("LimitOrder: constructor");
        }
    }

    static List<String> fullInitOrder() {
        EVENTS.clear();
        new LimitOrder();
        log("--- new lần 2 ---");
        new LimitOrder();
        return List.copyOf(EVENTS);
    }

    // ---------- Kịch bản 3: holder idiom ----------
    static final class PriceCache {
        static { log("PriceCache: class init"); }

        private PriceCache() {
            log("PriceCache: tạo INSTANCE");
        }

        private static final class Holder {
            static final PriceCache INSTANCE = new PriceCache(); // JVM đảm bảo chạy đúng 1 lần, thread-safe
        }

        static PriceCache getInstance() {
            return Holder.INSTANCE;
        }

        static void warmUp() {
            log("PriceCache.warmUp() — chưa đụng Holder");
        }
    }

    static List<String> holderIdiom() {
        EVENTS.clear();
        PriceCache.warmUp();
        PriceCache a = PriceCache.getInstance();
        PriceCache b = PriceCache.getInstance();
        log("cùng instance? " + (a == b));
        return List.copyOf(EVENTS);
    }

    // ---------- Kịch bản 4: static init lỗi ----------
    static class TradingConfig {
        static final int MAX_QTY = Integer.parseInt(System.getProperty("trading.maxQty", "không-phải-số"));
    }

    static List<String> brokenStaticInit() {
        EVENTS.clear();
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                log("MAX_QTY=" + TradingConfig.MAX_QTY);
            } catch (Throwable t) {
                // ExceptionInInitializerError không có message, lỗi thật nằm ở getCause()
                String detail = t.getMessage() != null ? t.getMessage() : "cause = " + t.getCause();
                log("lần " + attempt + ": " + t.getClass().getSimpleName() + " - " + detail);
            }
        }
        return List.copyOf(EVENTS);
    }

    public static void main(String[] args) {
        System.out.println("=== 1. Passive use ===");
        passiveUse().forEach(e -> System.out.println("   " + e));
        System.out.println("[KẾT QUẢ] không có 'Child init': chỉ class KHAI BÁO field được init");

        System.out.println("\n=== 2. Thứ tự khởi tạo khi new ===");
        fullInitOrder().forEach(e -> System.out.println("   " + e));
        System.out.println("[KẾT QUẢ] static chỉ chạy lần đầu; mỗi new: field/khối instance/constructor cha rồi mới tới con");

        System.out.println("\n=== 3. Holder idiom ===");
        holderIdiom().forEach(e -> System.out.println("   " + e));
        System.out.println("[KẾT QUẢ] INSTANCE chỉ được tạo khi getInstance() chạm vào Holder");

        System.out.println("\n=== 4. Static init ném exception ===");
        brokenStaticInit().forEach(e -> System.out.println("   " + e));
        System.out.println("[KẾT QUẢ] lần 2 là NoClassDefFoundError — nguyên nhân thật nằm ở ExceptionInInitializerError lần 1");
    }
}
