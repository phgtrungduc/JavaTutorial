package com.tutorial.jvm.classloading;

import java.io.IOException;
import java.io.InputStream;

/**
 * <h2>Cây ClassLoader, parent delegation, và "cùng tên nhưng khác class"</h2>
 *
 * <p>Xem {@code 02-jvm/02-classloading-jit-tuning.md}, Phần 2 (2.1 các classloader có sẵn, 2.2 parent delegation,
 * 2.3 danh tính class = tên đầy đủ + classloader, 2.4 phá vỡ parent delegation, 2.5 viết custom classloader).
 *
 * <p>Ba thí nghiệm:
 * <ol>
 *   <li>In classloader của {@code String} (bootstrap → in ra {@code null}), {@code java.sql.Connection} (platform),
 *       và class của chính ta (app), rồi in chuỗi parent từ app loader lên tới đỉnh.</li>
 *   <li>Parent delegation: một custom loader "bình thường" (chỉ override {@code findClass}) được nhờ nạp class của ta
 *       → nó hỏi cha trước, cha (app loader) tìm thấy → trả về ĐÚNG class cũ.</li>
 *   <li>Phá delegation (child-first, kiểu Tomcat webapp): custom loader tự đọc bytecode và {@code defineClass} trước khi
 *       hỏi cha → được một class CÙNG TÊN nhưng KHÁC danh tính; cast sang class gốc ném {@code ClassCastException}
 *       với message kỳ lạ "X cannot be cast to X". Đây là gốc của lỗi này trong app server/hot reload (spring-boot-devtools).</li>
 * </ol>
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 02-jvm/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.jvm.classloading.ClassLoaderHierarchyDemo}
 * hoặc {@code java -cp 02-jvm/examples/target/classes com.tutorial.jvm.classloading.ClassLoaderHierarchyDemo}.
 * Source-file mode ({@code java .../ClassLoaderHierarchyDemo.java}) cũng chạy được — khi đó loader của class ta là
 * {@code MemoryClassLoader} của trình khởi chạy source, một ví dụ nữa về custom classloader.
 * Test: {@code ClassLoadingDemoTest}.
 *
 * <p><b>Kết quả mong đợi:</b> String → null; Connection → PlatformClassLoader; class của ta → AppClassLoader
 * (chạy bằng exec:java thì là loader của Maven — thú vị để so sánh); thí nghiệm 2 → cùng class; thí nghiệm 3 →
 * {@code ==} trả false và ClassCastException.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong {@code ChildFirstLoader}, xóa điều kiện {@code name.equals(target)}: nó sẽ cố tự định nghĩa cả
 *       {@code java.lang.Object} → {@code SecurityException: Prohibited package name} — JVM cấm định nghĩa class
 *       {@code java.*} ngoài bootstrap/platform.</li>
 *   <li>So sánh {@code Class.forName(name, false, loader)} với {@code Class.forName(name)}: tham số {@code false} chỉ nạp
 *       mà không chạy static initializer (xem {@code ClassInitOrderDemo}).</li>
 *   <li>Thêm {@code -verbose:class} (hoặc {@code -Xlog:class+load}) khi chạy bằng {@code java -cp ...}: xem từng class
 *       được nạp, từ đâu, theo thứ tự nào.</li>
 * </ol>
 */
public class ClassLoaderHierarchyDemo {

    /** Class "plugin" sẽ bị nạp hai lần bởi hai loader khác nhau. */
    public static class PricingPlugin {
        public String name() {
            return "pricing-v1";
        }
    }

    /** Loader đúng chuẩn: chỉ override findClass, delegation do loadClass của lớp cha lo. */
    static final class StandardLoader extends ClassLoader {
        StandardLoader(ClassLoader parent) {
            super("standard", parent);
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            throw new ClassNotFoundException(name); // chỉ được gọi khi cha không tìm thấy
        }
    }

    /** Loader child-first cho đúng một class: tự define trước, không hỏi cha. */
    static final class ChildFirstLoader extends ClassLoader {
        private final String target;

        ChildFirstLoader(ClassLoader parent, String target) {
            super("child-first", parent);
            this.target = target;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                if (name.equals(target)) {
                    Class<?> c = findLoadedClass(name);
                    if (c == null) {
                        byte[] bytes = readClassBytes(name);
                        c = defineClass(name, bytes, 0, bytes.length);
                    }
                    return c;
                }
                return super.loadClass(name, resolve); // các class khác vẫn theo parent delegation
            }
        }

        private byte[] readClassBytes(String name) throws ClassNotFoundException {
            String path = name.replace('.', '/') + ".class";
            try (InputStream in = getParent().getResourceAsStream(path)) {
                if (in == null) throw new ClassNotFoundException(name + " (không tìm thấy file .class)");
                return in.readAllBytes();
            } catch (IOException e) {
                throw new ClassNotFoundException(name, e);
            }
        }
    }

    static Class<?> loadViaStandard() throws ClassNotFoundException {
        ClassLoader app = ClassLoaderHierarchyDemo.class.getClassLoader();
        return new StandardLoader(app).loadClass(PricingPlugin.class.getName());
    }

    static Class<?> loadViaChildFirst() throws ClassNotFoundException {
        ClassLoader app = ClassLoaderHierarchyDemo.class.getClassLoader();
        return new ChildFirstLoader(app, PricingPlugin.class.getName()).loadClass(PricingPlugin.class.getName());
    }

    public static void main(String[] args) throws Exception {
        System.out.println("=== 1. Ai nạp class nào ===");
        System.out.println("String.class             -> " + String.class.getClassLoader() + "  (null = bootstrap, viết bằng C++)");
        System.out.println("java.sql.Connection      -> " + java.sql.Connection.class.getClassLoader());
        System.out.println("ClassLoaderHierarchyDemo -> " + ClassLoaderHierarchyDemo.class.getClassLoader());
        System.out.print("Chuỗi parent: ");
        for (ClassLoader cl = ClassLoaderHierarchyDemo.class.getClassLoader(); cl != null; cl = cl.getParent()) {
            System.out.print(cl.getName() + " (" + cl.getClass().getSimpleName() + ") -> ");
        }
        System.out.println("bootstrap");

        System.out.println("\n=== 2. Parent delegation ===");
        Class<?> standard = loadViaStandard();
        System.out.println("[KẾT QUẢ] StandardLoader trả về đúng class cũ? " + (standard == PricingPlugin.class)
                + ", loader = " + standard.getClassLoader().getName());

        System.out.println("\n=== 3. Child-first: cùng tên, khác class ===");
        Class<?> isolated;
        try {
            isolated = loadViaChildFirst();
        } catch (ClassNotFoundException e) {
            System.out.println("Bỏ qua (có thể đang chạy source-file mode): " + e.getMessage());
            return;
        }
        System.out.println("tên giống nhau? " + isolated.getName().equals(PricingPlugin.class.getName())
                + ", cùng class? " + (isolated == PricingPlugin.class)
                + ", loader = " + isolated.getClassLoader().getName());
        Object plugin = isolated.getDeclaredConstructor().newInstance();
        try {
            PricingPlugin p = (PricingPlugin) plugin;
            System.out.println(p.name());
        } catch (ClassCastException e) {
            System.out.println("[KẾT QUẢ] ClassCastException: " + e.getMessage());
        }
    }
}
