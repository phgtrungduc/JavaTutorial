package com.tutorial.devops;

import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.Map;

/** API nhỏ để có thứ gì đó mà gọi khi chạy trong container. */
@RestController
@RequestMapping("/api")
public class OrderController {

    private final ExchangeProperties exchange;
    private final Environment env;

    public OrderController(ExchangeProperties exchange, Environment env) {
        this.exchange = exchange;
        this.env = env;
    }

    @GetMapping("/orders/{id}")
    public Map<String, Object> order(@PathVariable long id) {
        return Map.of("id", id, "symbol", "VNM", "status", "NEW");
    }

    /** Request chậm có chủ đích, để quan sát graceful shutdown: tắt app trong lúc request này đang chạy. */
    @GetMapping("/orders/slow")
    public Map<String, Object> slow(@RequestParam(defaultValue = "5000") long ms) throws InterruptedException {
        Thread.sleep(ms);
        return Map.of("status", "DONE", "tookMs", ms);
    }

    /** Xem app đang nhận cấu hình gì – kiểm tra nhanh ConfigMap/Secret/env đã vào đúng chưa (không bao giờ trả secret!). */
    @GetMapping("/config")
    public Map<String, Object> config() {
        return Map.of(
                "exchangeBaseUrl", exchange.baseUrl(),
                "exchangeTimeout", exchange.timeout().toString(),
                "activeProfiles", Arrays.asList(env.getActiveProfiles()),
                "datasourceUrl", env.getProperty("spring.datasource.url", "(H2 in-memory tự cấu hình)"));
    }
}
