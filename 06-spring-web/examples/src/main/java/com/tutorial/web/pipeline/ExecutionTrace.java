package com.tutorial.web.pipeline;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * Ghi lại các bước một request đi qua (filter, interceptor, controller) để test và log console thấy thứ tự.
 * CHỈ dùng cho demo: list static dùng chung, không phân biệt request, không dùng trong production.
 */
public final class ExecutionTrace {
    private static final Logger log = LoggerFactory.getLogger(ExecutionTrace.class);
    private static final List<String> STEPS = new ArrayList<>();

    private ExecutionTrace() {}

    public static synchronized void add(String step) {
        if (STEPS.size() > 1_000) STEPS.clear(); // app chạy lâu (spring-boot:run) không phình bộ nhớ
        STEPS.add(step);
        log.info("[TRACE] {} (thread={})", step, Thread.currentThread().getName());
    }

    public static synchronized List<String> snapshot() {
        return List.copyOf(STEPS);
    }

    public static synchronized void clear() {
        STEPS.clear();
    }
}
