package com.tutorial.testing.async;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Xử lý tick giá BẤT ĐỒNG BỘ: {@link #onTick} trả về ngay, việc so ngưỡng chạy trên thread khác với độ trễ ngẫu
 * nhiên 50–300 ms (giả lập gọi market data / tính toán). Khi giá chạm ngưỡng thì gọi {@link AlertSink}.
 *
 * <p>Đây là loại code mà test bằng {@code Thread.sleep} sẽ vừa chậm vừa flaky; xem {@code PriceAlertServiceTest}.
 */
public class PriceAlertService {

    public interface AlertSink {
        void alert(String symbol, BigDecimal price);
    }

    private final ExecutorService executor;
    private final AlertSink sink;
    private final Map<String, BigDecimal> thresholds = new ConcurrentHashMap<>();
    private final Map<String, BigDecimal> lastPrices = new ConcurrentHashMap<>();

    public PriceAlertService(ExecutorService executor, AlertSink sink) {
        this.executor = executor;
        this.sink = sink;
    }

    public void watch(String symbol, BigDecimal threshold) {
        thresholds.put(symbol, threshold);
    }

    public void onTick(String symbol, BigDecimal price) {
        executor.submit(() -> {
            sleep(ThreadLocalRandom.current().nextLong(50, 300));
            lastPrices.put(symbol, price);
            BigDecimal threshold = thresholds.get(symbol);
            if (threshold != null && price.compareTo(threshold) >= 0) {
                sink.alert(symbol, price);
            }
        });
    }

    public BigDecimal lastPrice(String symbol) {
        return lastPrices.get(symbol);
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
