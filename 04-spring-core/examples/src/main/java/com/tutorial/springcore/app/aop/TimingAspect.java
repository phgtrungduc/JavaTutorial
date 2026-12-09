package com.tutorial.springcore.app.aop;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Aspect {@code @Around} đo thời gian các method gắn {@link Timed}.
 * Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 2 (mục 2.2–2.4).
 *
 * <p>Ngoài việc in log, aspect ghi tên method vào {@link #records()} để test assert được "advice có chạy hay không".
 */
@Aspect
@Component
public class TimingAspect {

    private final List<String> records = new CopyOnWriteArrayList<>();

    @Around("@annotation(com.tutorial.springcore.app.aop.Timed)")
    public Object measure(ProceedingJoinPoint pjp) throws Throwable {
        long start = System.nanoTime();
        try {
            return pjp.proceed();   // BẮT BUỘC gọi và return; quên dòng này thì method gốc không bao giờ chạy
        } finally {
            long ms = (System.nanoTime() - start) / 1_000_000;
            String name = pjp.getSignature().toShortString();
            records.add(name);
            System.out.println("[TIMING] " + name + " took " + ms + " ms");
        }
    }

    public List<String> records() { return records; }
}
