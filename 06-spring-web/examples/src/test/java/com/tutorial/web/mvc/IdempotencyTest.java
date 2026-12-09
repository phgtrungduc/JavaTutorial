package com.tutorial.web.mvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tutorial.web.order.Order;
import com.tutorial.web.order.OrderService;
import com.tutorial.web.order.PlaceOrderRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Header {@code Idempotency-Key} biến POST (vốn không idempotent) thành an toàn khi client retry.
 * Xem 01-spring-mvc-rest-api.md, Phần 7.2 và 7.3.
 *
 * <p>Tình huống: app gửi lệnh mua, server tạo lệnh xong nhưng response mất do mạng; app timeout và retry.
 * Không có key -> 2 lệnh mua (khách mua gấp đôi). Có key -> lần 2 nhận lại đúng lệnh cũ.
 *
 * <p>Cách chạy: {@code mvn -q -f 06-spring-web/examples/pom.xml test -Dtest=IdempotencyTest}
 *
 * <p>Thử chọc ngoáy: trong OrderService#place, thay computeIfAbsent bằng
 * {@code if (!idempotency.containsKey(k)) { Thread.sleep(5); idempotency.put(k, ...) }} rồi chạy
 * {@link #songSong_cungKey_chiTaoMotLenh}: thường thấy nhiều hơn 1 id (race "check-then-act";
 * kết quả có thể khác mỗi lần).
 */
@SpringBootTest
@AutoConfigureMockMvc
class IdempotencyTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired OrderService service;

    static final String BODY = """
            {"symbol":"ACB","side":"BUY","quantity":1000,"price":25000}""";

    long postOrder(String key, String body, String expectReplayed) throws Exception {
        var req = post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) req.header("Idempotency-Key", key);
        MvcResult r = mvc.perform(req)
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", expectReplayed))
                .andReturn();
        JsonNode node = json.readTree(r.getResponse().getContentAsString());
        return node.get("id").asLong();
    }

    @Test
    void khongCoKey_retry_taoHaiLenhTrung() throws Exception {
        long first = postOrder(null, BODY, "false");
        long second = postOrder(null, BODY, "false");
        System.out.printf("[KẾT QUẢ] không có key: id lần 1 = %d, lần 2 = %d -> khách bị đặt TRÙNG lệnh%n", first, second);
        assertThat(second).isNotEqualTo(first);
    }

    @Test
    void cungKey_retry_traLaiLenhCu() throws Exception {
        String key = UUID.randomUUID().toString(); // client sinh 1 key cho 1 THAO TÁC, retry dùng lại
        long first = postOrder(key, BODY, "false");
        long retry = postOrder(key, BODY, "true");
        System.out.printf("[KẾT QUẢ] cùng key: id lần 1 = %d, retry = %d -> chỉ một lệnh%n", first, retry);
        assertThat(retry).isEqualTo(first);
    }

    @Test
    void cungKey_khacBody_tra422() throws Exception {
        String key = UUID.randomUUID().toString();
        postOrder(key, BODY, "false");
        mvc.perform(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", key)
                        .content(BODY.replace("1000", "2000")))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void songSong_cungKey_chiTaoMotLenh() throws Exception {
        String key = UUID.randomUUID().toString();
        var req = new PlaceOrderRequest("SSI", Order.Side.BUY, 100, new BigDecimal("30000"));
        Set<Long> ids = ConcurrentHashMap.newKeySet();
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(16)) {
            for (int i = 0; i < 16; i++) {
                pool.submit(() -> {
                    start.await();          // 16 thread cùng xuất phát -> tối đa khả năng chen nhau
                    ids.add(service.place(req, key).order().id());
                    return null;
                });
            }
            start.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
        System.out.println("[KẾT QUẢ] 16 request song song cùng key -> các id nhận được: " + ids);
        assertThat(ids).hasSize(1);
    }
}
