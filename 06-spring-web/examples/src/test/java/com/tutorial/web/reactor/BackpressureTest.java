package com.tutorial.web.reactor;

import org.junit.jupiter.api.Test;
import org.reactivestreams.Subscription;
import reactor.core.Exceptions;
import reactor.core.publisher.BaseSubscriber;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Backpressure: subscriber báo "tôi chỉ nhận nổi n phần tử" qua {@code Subscription.request(n)}.
 * Xem 06-spring-web/02-webflux-reactive.md, Phần 2.2 (giao thức) và Phần 2.3 (Backpressure).
 *
 * <p>Bối cảnh OMS: luồng giá (market data) đổ về hàng nghìn tick/giây, consumer (tính toán rủi ro) chậm hơn.
 * Không có backpressure thì buffer phình tới OutOfMemoryError. Các chiến lược: kéo theo nhu cầu
 * (request(n), limitRate), bỏ bớt (onBackpressureDrop / Latest), hoặc buffer có giới hạn rồi báo lỗi.
 *
 * <p>Cách chạy: {@code mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=BackpressureTest}
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Đổi {@code limitRate(10)} thành {@code limitRate(10, 0)}: các lần request sau là 10 thay vì 8 (lowTide = 0 tắt "bổ sung sớm" ở mốc 75%, chờ tiêu thụ hết lô mới xin lô mới).</li>
 *   <li>Đổi {@code onBackpressureDrop(dropped::add)} thành {@code onBackpressureLatest()}: test đỏ sau 5 giây vì
 *       luồng chưa complete - phần tử MỚI NHẤT (100) đang được giữ lại chờ request tiếp, chưa bị bỏ.
 *       Latest hợp với giá chứng khoán: chỉ cần giá mới nhất, bỏ giá cũ.</li>
 * </ul>
 */
class BackpressureTest {

    @Test
    void subscriberChiRequest3_publisherChiPhat3() {
        List<Long> requests = new CopyOnWriteArrayList<>();
        Flux<Integer> ticks = Flux.range(1, 1_000).doOnRequest(requests::add);

        StepVerifier.create(ticks, 0)        // subscribe nhưng CHƯA request gì
                .expectSubscription()
                .expectNoEvent(Duration.ofMillis(50)) // không request -> không có dữ liệu
                .thenRequest(3)
                .expectNext(1, 2, 3)
                .thenCancel()                  // 997 phần tử còn lại không bao giờ được sinh ra
                .verify();
        System.out.println("[KẾT QUẢ] các lần request lên nguồn: " + requests);
        assertThat(requests).containsExactly(3L);
    }

    @Test
    void limitRate_chiaNhuCauThanhTungLo() {
        List<Long> requests = new CopyOnWriteArrayList<>();
        Flux.range(1, 50)
                .doOnRequest(requests::add)   // đo những gì limitRate xin từ nguồn
                .limitRate(10)                // subscriber phía dưới (blockLast) xin unbounded, nguồn chỉ thấy 10, 8, 8...
                .blockLast();
        System.out.println("[KẾT QUẢ] limitRate(10) -> request lên nguồn: " + requests);
        assertThat(requests.get(0)).isEqualTo(10L);
        assertThat(requests).allMatch(n -> n <= 10); // không bao giờ xin Long.MAX_VALUE
    }

    @Test
    void onBackpressureDrop_boPhanTuVuotNhuCau() {
        List<Integer> dropped = new CopyOnWriteArrayList<>();
        Flux<Integer> prices = Flux.range(1, 100).onBackpressureDrop(dropped::add);

        StepVerifier.create(prices, 5)       // consumer chậm: chỉ nhận nổi 5
                .expectNext(1, 2, 3, 4, 5)
                .expectComplete()               // 95 phần tử bị bỏ, luồng vẫn kết thúc bình thường
                .verify(Duration.ofSeconds(5));
        System.out.println("[KẾT QUẢ] onBackpressureDrop: nhận 5, bỏ " + dropped.size());
        assertThat(dropped).hasSize(95).startsWith(6);
    }

    @Test
    void onBackpressureBuffer_coGioiHan_tranThiBaoLoi() {
        List<Integer> received = new CopyOnWriteArrayList<>();
        AtomicReference<Throwable> error = new AtomicReference<>();
        // Subscriber viết tay để điều khiển chính xác LÚC NÀO request (StepVerifier xử lý request lồng trong onNext,
        // khiến demand tới kịp và không bao giờ tràn - một ví dụ cho thấy kết quả backpressure phụ thuộc thời điểm).
        BaseSubscriber<Integer> slowConsumer = new BaseSubscriber<>() {
            @Override protected void hookOnSubscribe(Subscription s) { request(5); }
            @Override protected void hookOnNext(Integer v) { received.add(v); }
            @Override protected void hookOnError(Throwable t) { error.set(t); }
        };

        // range đẩy đồng bộ cả 100 phần tử ngay trong subscribe(): 5 phần tử giao luôn, 10 phần tử vào buffer,
        // phần tử thứ 16 không còn chỗ -> overflow, nguồn bị hủy; lỗi được giữ lại tới khi buffer được giao hết.
        Flux.range(1, 100).onBackpressureBuffer(10).subscribe(slowConsumer);
        assertThat(received).containsExactly(1, 2, 3, 4, 5);
        assertThat(error.get()).as("lỗi chưa tới vì còn hàng trong buffer").isNull();

        slowConsumer.request(100); // consumer "rảnh" trở lại, nhưng đã muộn
        System.out.println("[KẾT QUẢ] onBackpressureBuffer(10): nhận " + received.size()
                + " phần tử rồi lỗi: " + error.get());
        assertThat(received).hasSize(15).endsWith(15); // 5 giao ngay + 10 từ buffer, 85 phần tử còn lại mất
        assertThat(error.get()).matches(Exceptions::isOverflow);
    }
}
