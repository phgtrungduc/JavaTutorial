package com.tutorial.testing.async;

import com.tutorial.testing.async.PriceAlertService.AlertSink;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * Test code bất đồng bộ: Awaitility và {@code verify(mock, timeout(...))} thay cho {@code Thread.sleep}.
 *
 * <p>Xem {@code 10-testing/01-testing-junit-mockito-spring.md}, Phần 3 (mục 3.3) và Phần 4.6
 * ({@code verify(mock, timeout(1000))}).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 10-testing/examples/pom.xml test -Dtest=PriceAlertServiceTest}
 *
 * <p><b>Kết quả mong đợi:</b> mỗi test kết thúc ngay khi điều kiện đúng (thường 50–300 ms, do độ trễ ngẫu nhiên trong
 * {@code PriceAlertService}), không phải chờ cố định. Console in thời gian chờ thực tế, mỗi lần chạy một khác.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Thay {@code await()...} bằng {@code Thread.sleep(100)} rồi assert: test fail NGẪU NHIÊN (khi độ trễ ngẫu nhiên
 *       lớn hơn 100 ms). Chạy vài lần để thấy: đó chính là test flaky.</li>
 *   <li>Giảm {@code atMost} xuống {@code 10ms}: Awaitility fail với thông báo rõ ràng "Condition ... was not fulfilled
 *       within 10 milliseconds".</li>
 *   <li>Trong test âm, đổi {@code after(500)} thành {@code timeout(500)}: test pass ngay lập tức mà chẳng chứng minh được
 *       gì ({@code timeout} + {@code never()} trả về ngay vì "chưa gọi" là đúng ở thời điểm 0). Muốn kiểm tra "không
 *       bao giờ xảy ra" phải dùng {@code after}, nó chờ đủ thời gian rồi mới kết luận.</li>
 * </ol>
 */
class PriceAlertServiceTest {

    private ExecutorService executor;

    @BeforeEach
    void start() { executor = Executors.newFixedThreadPool(2); }

    @AfterEach
    void stop() { executor.shutdownNow(); }

    @Test
    void giaChamNguong_coCanhBao_awaitility() {
        List<String> alerts = new CopyOnWriteArrayList<>();           // phải thread-safe: ghi từ thread khác
        var service = new PriceAlertService(executor, (symbol, price) -> alerts.add(symbol + "@" + price));
        service.watch("VNM", new BigDecimal("70000"));

        long start = System.nanoTime();
        service.onTick("VNM", new BigDecimal("71000"));                // trả về ngay, xử lý ở thread khác
        assertThat(alerts).isEmpty();                                  // ngay lúc này gần như chắc chắn chưa có gì

        await().atMost(Duration.ofSeconds(2))
               .pollInterval(Duration.ofMillis(10))
               .untilAsserted(() -> assertThat(alerts).containsExactly("VNM@71000"));

        System.out.println("[KẾT QUẢ] cảnh báo đến sau ~" + (System.nanoTime() - start) / 1_000_000 + " ms (thay đổi mỗi lần)");
    }

    @Test
    void lastPrice_capNhatBatDongBo_untilGiaTri() {
        var service = new PriceAlertService(executor, mock(AlertSink.class));
        service.onTick("FPT", new BigDecimal("120000"));

        BigDecimal last = await().atMost(Duration.ofSeconds(2))
                                 .until(() -> service.lastPrice("FPT"), p -> p != null);
        assertThat(last).isEqualByComparingTo("120000");
    }

    @Test
    void mockitoVerifyTimeout_choToiKhiDuocGoi() {
        AlertSink sink = mock(AlertSink.class);
        var service = new PriceAlertService(executor, sink);
        service.watch("HPG", new BigDecimal("28000"));

        service.onTick("HPG", new BigDecimal("28500"));

        verify(sink, timeout(2000)).alert("HPG", new BigDecimal("28500"));   // chờ tối đa 2s, xong sớm thì đi tiếp
    }

    @Test
    void giaDuoiNguong_khongBaoGioCanhBao() {
        AlertSink sink = mock(AlertSink.class);
        var service = new PriceAlertService(executor, sink);
        service.watch("HPG", new BigDecimal("28000"));

        service.onTick("HPG", new BigDecimal("27000"));

        // after(): CHỜ ĐỦ 500 ms rồi mới kiểm tra (khác timeout()). Dùng cho khẳng định phủ định.
        verify(sink, after(500).never()).alert(eq("HPG"), any());
    }
}
