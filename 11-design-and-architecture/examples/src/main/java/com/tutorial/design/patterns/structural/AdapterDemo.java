package com.tutorial.design.patterns.structural;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * ADAPTER: BỌC THƯ VIỆN GATEWAY "KIỂU FIX" CŨ SAU INTERFACE {@code ExchangeGateway} CỦA HỆ THỐNG.
 *
 * <p><b>Minh họa điều gì</b>: tầng nghiệp vụ OMS chỉ biết interface {@code ExchangeGateway.submit(Order) → Ack}. Thư viện
 * kết nối sàn của bên thứ ba ({@code LegacyFixClient}) lại nói "ngôn ngữ" khác: nhận chuỗi tag=value kiểu FIX
 * (35=D|55=FPT|54=1|38=1000|44=120500) và trả về mã số nguyên. Ta không sửa được thư viện, cũng không muốn nghiệp vụ dính
 * tới FIX → viết {@code FixGatewayAdapter} implement interface của ta và dịch hai chiều.
 * <ul>
 *   <li>Đây là "object adapter" (bọc bằng composition) — cách nên dùng trong Java. "Class adapter" (kế thừa) ít dùng.</li>
 *   <li>Trong Hexagonal Architecture, mọi "driven adapter" (JPA, Kafka, REST client) đều là Adapter pattern.</li>
 *   <li>Trong JDK: {@code InputStreamReader} adapt {@code InputStream} (byte) sang {@code Reader} (char);
 *       {@code Arrays.asList} adapt mảng sang {@code List}.</li>
 * </ul>
 * Xem {@code 11-design-and-architecture/01-solid-design-patterns-clean-code.md}, Phần 4.1 (Adapter) và Phần 7.2 (Ports &amp; Adapters).
 *
 * <p><b>Cách chạy</b>:
 * {@code mvn -q -f 11-design-and-architecture/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.design.patterns.structural.AdapterDemo}
 * hoặc {@code java .../structural/AdapterDemo.java}.
 *
 * <p><b>Kết quả mong đợi</b>: in ra message FIX mà adapter tạo, và Ack đã được dịch ngược thành enum của hệ thống.
 *
 * <p><b>Thử chọc ngoáy</b>:
 * <ol>
 *   <li>Viết {@code SimulatorGateway implements ExchangeGateway} trả ACCEPTED luôn, dùng cho môi trường dev: {@code OrderRouter}
 *       không đổi một dòng nào.</li>
 *   <li>Cho {@code LegacyFixClient.send} trả mã 99 (không biết): adapter ném lỗi rõ ràng thay vì để mã lạ rò vào nghiệp vụ.</li>
 * </ol>
 */
public class AdapterDemo {

    // ---------- Phía hệ thống của ta (Target) ----------
    public record Order(String clOrdId, String symbol, boolean buy, long qty, BigDecimal price) { }
    public enum AckStatus { ACCEPTED, REJECTED }
    public record Ack(String clOrdId, AckStatus status, String reason) { }

    public interface ExchangeGateway { Ack submit(Order order); }

    /** Client của interface: không biết gì về FIX. */
    record OrderRouter(ExchangeGateway gateway) {
        Ack route(Order o) { return gateway.submit(o); }
    }

    // ---------- Thư viện bên thứ ba (Adaptee) — giả sử không sửa được ----------
    static class LegacyFixClient {
        /** Trả 0 = chấp nhận, 1 = sai giá, 2 = hết room... */
        int send(String rawFix) {
            System.out.println("   [LegacyFixClient] gửi: " + rawFix);
            return rawFix.contains("|44=0") ? 1 : 0;
        }
    }

    // ---------- Adapter ----------
    public static class FixGatewayAdapter implements ExchangeGateway {
        private final LegacyFixClient client;                 // composition: object adapter
        public FixGatewayAdapter(LegacyFixClient client) { this.client = client; }

        @Override public Ack submit(Order o) {
            Map<Integer, String> tags = new LinkedHashMap<>();
            tags.put(35, "D");                                // MsgType = New Order Single
            tags.put(11, o.clOrdId());
            tags.put(55, o.symbol());
            tags.put(54, o.buy() ? "1" : "2");                // Side: 1 = Buy, 2 = Sell
            tags.put(38, Long.toString(o.qty()));
            tags.put(44, o.price().toPlainString());
            String raw = tags.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining("|"));

            int code = client.send(raw);
            return switch (code) {                            // dịch ngược mã của thư viện sang ngôn ngữ của ta
                case 0 -> new Ack(o.clOrdId(), AckStatus.ACCEPTED, null);
                case 1 -> new Ack(o.clOrdId(), AckStatus.REJECTED, "Giá không hợp lệ");
                case 2 -> new Ack(o.clOrdId(), AckStatus.REJECTED, "Hết room nước ngoài");
                default -> throw new IllegalStateException("Mã phản hồi không xác định từ gateway: " + code);
            };
        }
    }

    public static void main(String[] args) {
        OrderRouter router = new OrderRouter(new FixGatewayAdapter(new LegacyFixClient()));
        System.out.println("[KẾT QUẢ] " + router.route(new Order("C-1", "FPT", true, 1_000, new BigDecimal("120500"))));
        System.out.println("[KẾT QUẢ] " + router.route(new Order("C-2", "VNM", false, 200, BigDecimal.ZERO)));
    }
}
