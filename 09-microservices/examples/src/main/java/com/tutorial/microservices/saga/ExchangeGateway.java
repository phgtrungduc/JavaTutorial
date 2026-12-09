package com.tutorial.microservices.saga;

import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Cổng sàn giả lập: từ chối lệnh của mã đang bị tạm ngừng giao dịch. */
@Component
public class ExchangeGateway {

    private final Set<String> haltedSymbols = ConcurrentHashMap.newKeySet();
    private final AtomicInteger sequence = new AtomicInteger(1000);

    public String submit(String orderId, String symbol, int quantity) {
        if (haltedSymbols.contains(symbol)) {
            throw new ExchangeRejectedException("Mã " + symbol + " đang tạm ngừng giao dịch");
        }
        return "EX-" + sequence.incrementAndGet();
    }

    public void halt(String symbol) { haltedSymbols.add(symbol); }
    public void resumeAll() { haltedSymbols.clear(); }
}
