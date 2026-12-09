package com.tutorial.microservices.resilience;

import io.github.resilience4j.bulkhead.Bulkhead;
import io.github.resilience4j.bulkhead.BulkheadConfig;
import io.github.resilience4j.bulkhead.BulkheadFullException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Bulkhead (vách ngăn): giới hạn số call ĐỒNG THỜI tới từng dependency.
 * Xem 09-microservices/01-microservices-spring-cloud.md, Phần 8.5.
 *
 * <p>Tình huống: cổng sàn đang chậm (mỗi call 1 giây). 8 request đặt lệnh đến cùng lúc. Bulkhead "exchange"
 * chỉ cho 3 call chạy song song, không cho chờ ({@code maxWaitDuration = 0}). Đồng thời, dịch vụ giá
 * (bulkhead "marketData" riêng) vẫn phải trả lời bình thường – một khoang thủng không làm chìm cả tàu.
 *
 * <p><b>Cách chạy:</b>
 * {@code mvn -q -f 09-microservices/examples/pom.xml compile exec:java -Dexec.mainClass=com.tutorial.microservices.resilience.BulkheadDemo}
 *
 * <p><b>Kết quả mong đợi:</b> 3 lệnh được gửi (sau ~1 giây), 5 lệnh bị từ chối ngay bằng {@code BulkheadFullException};
 * call lấy giá vẫn thành công ngay lập tức. Thứ tự in có thể khác mỗi lần (các thread chạy song song).
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi {@code maxWaitDuration(Duration.ZERO)} thành {@code Duration.ofMillis(1500)}: 5 lệnh còn lại chờ chỗ trống
 *       thay vì bị từ chối – 6 lệnh thành công (2 đợt), 2 lệnh vẫn hết thời gian chờ.</li>
 *   <li>Cho call lấy giá dùng chung bulkhead "exchange": nó cũng bị từ chối – đó là lý do mỗi dependency một bulkhead.</li>
 *   <li>So sánh với rate limiter: 8 request/giây có thể dưới ngưỡng rate limit, nhưng vì mỗi call kéo dài 1 giây nên
 *       vẫn có 8 call đồng thời. Chỉ bulkhead chặn được tình huống "dependency chậm".</li>
 * </ol>
 */
public class BulkheadDemo {

    public static void main(String[] args) throws Exception {
        BulkheadConfig config = BulkheadConfig.custom()
                .maxConcurrentCalls(3)
                .maxWaitDuration(Duration.ZERO)
                .build();
        Bulkhead exchange = Bulkhead.of("exchange", config);
        Bulkhead marketData = Bulkhead.of("marketData", config);

        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<String>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 1; i <= 8; i++) {
                int orderNo = i;
                results.add(pool.submit(() -> {
                    startGate.await();                       // cho cả 8 request xuất phát cùng lúc
                    try {
                        return exchange.executeCallable(() -> slowExchangeCall(orderNo));
                    } catch (BulkheadFullException e) {
                        return "Lệnh #" + orderNo + ": TỪ CHỐI NGAY – " + e.getMessage();
                    }
                }));
            }
            startGate.countDown();
            Thread.sleep(100); // để 3 call kịp chiếm chỗ của bulkhead "exchange"
            String quote = marketData.executeSupplier(() -> "VNM giá 70.00");
            System.out.println("[Giá] trong lúc sàn đang nghẽn, dịch vụ giá vẫn trả lời: " + quote);

            long ok = 0;
            for (Future<String> f : results) {
                String r = f.get();
                if (r.contains("ĐÃ GỬI")) ok++;
                System.out.println(r);
            }
            System.out.printf("[KẾT QUẢ] %d/8 lệnh được gửi; số chỗ trống còn lại của bulkhead: %d%n",
                    ok, exchange.getMetrics().getAvailableConcurrentCalls());
        }
    }

    private static String slowExchangeCall(int orderNo) throws InterruptedException {
        Thread.sleep(1000); // cổng sàn đang chậm
        return "Lệnh #" + orderNo + ": ĐÃ GỬI sàn";
    }
}
