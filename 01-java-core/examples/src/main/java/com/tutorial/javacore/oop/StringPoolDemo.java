package com.tutorial.javacore.oop;

/**
 * <h2>String pool, {@code ==} vs {@code equals}, immutability và StringBuilder</h2>
 *
 * <p>Xem {@code 01-java-core/01-oop-va-ngon-ngu-co-ban.md}, Phần 4 (4.1 String là immutable, 4.2 String pool,
 * 4.3 String/StringBuilder/StringBuffer).
 *
 * <p>{@code ==} trên object so sánh <b>tham chiếu</b> (cùng một object trong heap hay không), còn
 * {@code equals} so sánh <b>nội dung</b>. Với String, kết quả của {@code ==} phụ thuộc chuỗi đến từ đâu:
 * literal được intern vào String pool (dùng chung), còn chuỗi tạo lúc runtime ({@code new}, nối biến,
 * đọc từ mạng/DB) là object mới. Vì vậy code so sánh bằng {@code ==} có thể "chạy được" khi test với literal
 * rồi hỏng khi dữ liệu thật đến từ request — một bug kinh điển.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 01-java-core/examples/pom.xml compile exec:java
 * -Dexec.mainClass=com.tutorial.javacore.oop.StringPoolDemo}
 * hoặc {@code java 01-java-core/examples/src/main/java/com/tutorial/javacore/oop/StringPoolDemo.java}.
 *
 * <p><b>Kết quả mong đợi</b> (giải thích ngay cạnh từng dòng in ra):
 * literal == literal: true; literal == new String: false; hằng compile-time nối nhau == literal: true
 * (compiler gộp sẵn); nối với biến lúc runtime: false; sau {@code intern()}: true.
 * Phần cuối đo thời gian nối chuỗi bằng {@code +} trong vòng lặp so với StringBuilder.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Bỏ {@code final} ở biến {@code prefix}: dòng "hằng compile-time" chuyển từ true sang false, vì không còn là
 *       constant expression nên compiler không gộp được nữa.</li>
 *   <li>Tăng {@code N} lên 50_000: nối bằng {@code +} trong vòng lặp chậm theo cấp số (O(n²) do mỗi vòng tạo chuỗi
 *       mới và chép lại toàn bộ), StringBuilder gần như không đổi.</li>
 *   <li>Thử {@code s.toUpperCase()} rồi in lại {@code s}: s không đổi — mọi method "sửa" String đều trả object mới.</li>
 * </ol>
 */
public class StringPoolDemo {

    public static void main(String[] args) {
        String a = "VNM";
        String b = "VNM";
        String c = new String("VNM");
        final String prefix = "VN";          // final + giá trị literal → compile-time constant
        String d = prefix + "M";             // compiler gộp thành "VNM" ngay lúc compile
        String part = "VN";
        String e = part + "M";               // nối lúc runtime → object mới trên heap

        System.out.println("a == b (literal vs literal)           : " + (a == b) + "  -> cùng một object trong pool");
        System.out.println("a == c (literal vs new String)        : " + (a == c) + " -> new luôn tạo object mới");
        System.out.println("a.equals(c)                           : " + a.equals(c) + "  -> nội dung giống nhau");
        System.out.println("a == d (nối hằng compile-time)        : " + (a == d) + "  -> compiler đã gộp thành literal");
        System.out.println("a == e (nối với biến lúc runtime)     : " + (a == e) + " -> chuỗi tạo lúc chạy, không vào pool");
        System.out.println("a == e.intern()                       : " + (a == e.intern()) + "  -> intern trả về bản trong pool");

        // Immutability: "sửa" String thực chất là tạo String mới
        String s = "order";
        String upper = s.toUpperCase();
        System.out.println("[KẾT QUẢ] s = " + s + ", upper = " + upper + " -> s không bị đổi (immutable)");

        // Nối chuỗi trong vòng lặp: + tạo chuỗi mới mỗi vòng (O(n²)), StringBuilder nối vào buffer (O(n))
        final int N = 20_000;
        long t0 = System.nanoTime();
        String slow = "";
        for (int i = 0; i < N; i++) {
            slow += i % 10;
        }
        long plusMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < N; i++) {
            sb.append(i % 10);
        }
        String fast = sb.toString();
        long sbMs = (System.nanoTime() - t0) / 1_000_000;

        System.out.printf("[KẾT QUẢ] nối %d ký tự: '+' = %d ms, StringBuilder = %d ms (cùng nội dung: %s)%n",
                N, plusMs, sbMs, slow.equals(fast));
        System.out.println("           (số đo phụ thuộc máy; quan trọng là chênh lệch tăng nhanh khi N lớn)");
    }
}
