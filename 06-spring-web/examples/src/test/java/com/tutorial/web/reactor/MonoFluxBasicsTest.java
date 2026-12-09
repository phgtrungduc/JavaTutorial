package com.tutorial.web.reactor;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Mono/Flux cơ bản: lazy, cold vs hot (cache), map vs flatMap vs concatMap, xử lý lỗi/retry/timeout.
 * Xem 06-spring-web/02-webflux-reactive.md: Phần 3.1 ("Nothing happens until you subscribe"), Phần 4.1-4.4,
 * Phần 5 (lỗi, retry, timeout), Phần 6 (cold vs hot), Phần 14.1 (StepVerifier, virtual time).
 *
 * <p>Cách chạy: {@code mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=MonoFluxBasicsTest}. Test thuần
 * Reactor, không khởi động Spring nên chạy rất nhanh.
 *
 * <p>Virtual time: {@code StepVerifier.withVirtualTime} thay scheduler thời gian bằng đồng hồ ảo, nên test
 * "chờ 10 giây" chạy xong trong vài mili giây. Publisher PHẢI được tạo bên trong supplier.
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Trong {@link #flatMap_khongGiuThuTu_concatMap_giuThuTu}, đổi {@code flatMap} thành {@code flatMapSequential}:
 *       chạy song song như flatMap nhưng phát ra đúng thứ tự gốc 3,1,2.</li>
 *   <li>Trong {@link #cold_moiSubscriberChayLai_cache_chiChayMotLan}, bỏ {@code .cache()}: "gọi API" 2 lần - đây là
 *       lý do WebClient bị gọi HTTP hai lần khi subscribe hai lần.</li>
 *   <li>Đổi {@code retry(2)} thành {@code retry(1)}: lần thứ 3 không được thử, test nhận lỗi thay vì "FILLED".</li>
 * </ul>
 */
class MonoFluxBasicsTest {

    /** Giả lập gọi một service chậm/tốn kém, đếm số lần bị gọi thật. */
    static String callPriceService(AtomicInteger calls) {
        calls.incrementAndGet();
        return "FPT=120000";
    }

    @Test
    void lazy_khongSubscribeThiKhongChay() {
        AtomicInteger calls = new AtomicInteger();
        Mono<String> lazy = Mono.fromCallable(() -> callPriceService(calls)); // chỉ là "công thức"
        assertThat(calls).hasValue(0);

        Mono<String> eager = Mono.just(callPriceService(calls)); // just(): đối số đã được tính NGAY
        assertThat(calls).hasValue(1);

        StepVerifier.create(lazy).expectNext("FPT=120000").verifyComplete(); // subscribe -> mới chạy
        assertThat(calls).hasValue(2);
        System.out.println("[KẾT QUẢ] Mono.just tính ngay lúc khai báo, Mono.fromCallable chỉ chạy khi subscribe; eager="
                + eager.block());
    }

    @Test
    void cold_moiSubscriberChayLai_cache_chiChayMotLan() {
        AtomicInteger calls = new AtomicInteger();
        Mono<String> cold = Mono.fromCallable(() -> callPriceService(calls));
        cold.subscribe();
        cold.subscribe();
        assertThat(calls).as("cold: mỗi subscriber chạy lại nguồn").hasValue(2);

        calls.set(0);
        Mono<String> shared = Mono.fromCallable(() -> callPriceService(calls)).cache();
        shared.subscribe();
        shared.subscribe();
        assertThat(calls).as("cache(): chạy nguồn một lần, phát lại kết quả").hasValue(1);
    }

    @Test
    void map_dongBo_flatMap_choHamTraVePublisher() {
        // map: T -> R (đồng bộ). flatMap: T -> Mono<R> (bất đồng bộ, vd gọi WebClient).
        Mono<Integer> qty = Mono.just("FPT").map(String::length);
        Mono<String> price = Mono.just("FPT").flatMap(sym -> Mono.just(sym + "=120000"));
        // Nếu dùng map với hàm trả Mono, bạn nhận Mono<Mono<String>> và Mono bên trong KHÔNG BAO GIỜ được subscribe.
        Mono<Mono<String>> wrong = Mono.just("FPT").map(sym -> Mono.just(sym + "=120000"));

        StepVerifier.create(qty).expectNext(3).verifyComplete();
        StepVerifier.create(price).expectNext("FPT=120000").verifyComplete();
        StepVerifier.create(wrong).expectNextMatches(inner -> inner instanceof Mono).verifyComplete();
    }

    @Test
    void flatMap_khongGiuThuTu_concatMap_giuThuTu() {
        // Phần tử i "mất" i giây (giả lập gọi API chậm khác nhau)
        // flatMap: subscribe cả 3 cùng lúc, ai xong trước phát trước -> 1 (giây 1), 2 (giây 2), 3 (giây 3)
        StepVerifier.withVirtualTime(() -> Flux.just(3, 1, 2)
                        .flatMap(i -> Mono.just(i).delayElement(Duration.ofSeconds(i))))
                .expectSubscription()
                .expectNoEvent(Duration.ofSeconds(1)).expectNext(1)
                .expectNoEvent(Duration.ofSeconds(1)).expectNext(2)
                .expectNoEvent(Duration.ofSeconds(1)).expectNext(3)   // tổng 3s vì chạy song song
                .expectComplete()
                .verify(Duration.ofSeconds(5)); // luôn đặt timeout thật cho verify để test sai không treo mãi

        // concatMap: xong cái trước mới subscribe cái sau -> giữ thứ tự 3, 1, 2 nhưng tổng 3+1+2 = 6s
        StepVerifier.withVirtualTime(() -> Flux.just(3, 1, 2)
                        .concatMap(i -> Mono.just(i).delayElement(Duration.ofSeconds(i))))
                .expectSubscription()
                .expectNoEvent(Duration.ofSeconds(3)).expectNext(3)
                .expectNoEvent(Duration.ofSeconds(1)).expectNext(1)
                .expectNoEvent(Duration.ofSeconds(2)).expectNext(2)
                .expectComplete()
                .verify(Duration.ofSeconds(5));
    }

    @Test
    void rong_switchIfEmpty_defaultIfEmpty() {
        Mono<String> notFound = Mono.empty();
        StepVerifier.create(notFound.defaultIfEmpty("N/A")).expectNext("N/A").verifyComplete();
        StepVerifier.create(notFound.switchIfEmpty(Mono.error(new IllegalArgumentException("order not found"))))
                .expectErrorMessage("order not found")
                .verify();
    }

    @Test
    void loiLaSignal_onErrorResume_retry_timeout() {
        // onErrorResume: fallback khi lỗi (vd lấy giá từ cache khi service giá chết)
        StepVerifier.create(Mono.<String>error(new IllegalStateException("price service down"))
                        .onErrorResume(e -> Mono.just("cached:FPT=119000")))
                .expectNext("cached:FPT=119000").verifyComplete();

        // retry: subscribe LẠI nguồn. Chỉ có nghĩa với nguồn lazy (fromCallable/defer), không với Mono.just
        AtomicInteger attempts = new AtomicInteger();
        Mono<String> flaky = Mono.fromCallable(() -> {
            if (attempts.incrementAndGet() < 3) throw new IllegalStateException("timeout #" + attempts.get());
            return "FILLED";
        });
        StepVerifier.create(flaky.retry(2)).expectNext("FILLED").verifyComplete();
        assertThat(attempts).hasValue(3);

        // timeout: không có phản hồi trong 2s -> TimeoutException (virtual time, không phải chờ thật)
        StepVerifier.withVirtualTime(() -> Mono.never().timeout(Duration.ofSeconds(2)))
                .thenAwait(Duration.ofSeconds(2))
                .expectError(TimeoutException.class)
                .verify();
    }
}
