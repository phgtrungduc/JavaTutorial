package com.tutorial.web.reactor;

import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Code reactive chạy trên thread nào; publishOn vs subscribeOn; vì sao {@code block()} là xấu.
 * Xem 06-spring-web/02-webflux-reactive.md: Phần 7 (Schedulers, publishOn, subscribeOn), Phần 8.2
 * (block event loop là thảm họa), Phần 9.1 (bọc code blocking).
 *
 * <p>Ghi nhớ:
 * <ul>
 *   <li>Mặc định: không có gì đổi thread - mọi thứ chạy trên thread gọi subscribe().</li>
 *   <li>{@code publishOn(s)}: đổi thread cho các operator PHÍA SAU nó (downstream).</li>
 *   <li>{@code subscribeOn(s)}: đổi thread nơi NGUỒN được subscribe, đặt ở đâu trong chuỗi cũng vậy.</li>
 *   <li>Thread của {@code Schedulers.parallel()} (và event loop Netty) là "non-blocking": gọi block() trên đó
 *       Reactor ném IllegalStateException ngay để bảo vệ bạn.</li>
 * </ul>
 *
 * <p>Cách chạy: {@code mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=SchedulersAndBlockingTest}
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Trong {@link #publishOn_doiThreadChoPhanSau}, chèn thêm {@code .subscribeOn(Schedulers.single())} ở CUỐI
 *       chuỗi: bước "trước publishOn" chuyển sang thread single-1, bước sau vẫn parallel.</li>
 *   <li>Trong {@link #boc_codeBlocking_dungCach}, đổi boundedElastic thành parallel: vẫn chạy, nhưng mỗi lệnh
 *       JDBC/HTTP blocking sẽ chiếm một trong số ít thread parallel (= số core) -> nghẽn cả hệ thống.</li>
 * </ul>
 */
class SchedulersAndBlockingTest {

    static String thread() {
        return Thread.currentThread().getName();
    }

    @Test
    void macDinh_chayTrenThreadGoiSubscribe() {
        String t = Mono.fromCallable(SchedulersAndBlockingTest::thread).block();
        assertThat(t).isEqualTo(thread()); // thread của JUnit, không có "magic" async nào
    }

    @Test
    void publishOn_doiThreadChoPhanSau() {
        List<String> seen = new CopyOnWriteArrayList<>();
        Flux.just("FPT")
                .doOnNext(x -> seen.add("trước publishOn: " + thread()))
                .publishOn(Schedulers.parallel())
                .doOnNext(x -> seen.add("sau publishOn:  " + thread()))
                .blockLast();
        seen.forEach(s -> System.out.println("[KẾT QUẢ] " + s));
        assertThat(seen.get(0)).endsWith(thread());
        assertThat(seen.get(1)).contains("parallel-");
    }

    @Test
    void subscribeOn_doiThreadCuaNguon_dauDatOCuoiChuoi() {
        List<String> seen = new CopyOnWriteArrayList<>();
        Mono.fromCallable(() -> { seen.add("nguồn: " + thread()); return 1; })
                .map(i -> { seen.add("map:   " + thread()); return i; })
                .subscribeOn(Schedulers.boundedElastic()) // đặt cuối nhưng vẫn tác động lên nguồn ở đầu
                .block();
        seen.forEach(s -> System.out.println("[KẾT QUẢ] " + s));
        assertThat(seen).allMatch(s -> s.contains("boundedElastic-"));
    }

    @Test
    void block_trenThreadNonBlocking_biReactorChan() {
        // Giả lập code "lỡ tay" gọi block() bên trong pipeline chạy trên thread non-blocking (như event loop Netty)
        Mono<Integer> bad = Mono.fromCallable(() -> Mono.just(1).delayElement(Duration.ofMillis(10)).block())
                .subscribeOn(Schedulers.parallel());

        StepVerifier.create(bad)
                .expectErrorSatisfies(e -> {
                    System.out.println("[KẾT QUẢ] " + e);
                    assertThat(e).isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("block()/blockFirst()/blockLast() are blocking");
                })
                .verify();
    }

    @Test
    void boc_codeBlocking_dungCach() {
        // Thư viện blocking (JDBC, SDK cũ): bọc bằng fromCallable + subscribeOn(boundedElastic) - Phần 9.1
        Mono<String> legacyCall = Mono.fromCallable(() -> {
                    Thread.sleep(50); // giả lập JDBC query
                    return "balance=1_000_000 on " + thread();
                })
                .subscribeOn(Schedulers.boundedElastic());

        StepVerifier.create(legacyCall)
                .expectNextMatches(s -> s.contains("boundedElastic-"))
                .verifyComplete();
    }
}
