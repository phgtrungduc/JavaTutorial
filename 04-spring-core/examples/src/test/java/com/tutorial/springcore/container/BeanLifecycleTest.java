package com.tutorial.springcore.container;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanNameAware;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Thứ tự các callback trong vòng đời bean.
 *
 * <p>Xem {@code 04-spring-core/01-ioc-di-bean.md}, Phần 8 (mục 8.2–8.5) và Phần 9 (BeanPostProcessor).
 *
 * <p><b>Bối cảnh:</b> {@code PriceCache} là cache giá chứng khoán: lúc khởi động cần nạp dữ liệu, lúc tắt cần
 * giải phóng tài nguyên. Nó cài đủ mọi kiểu callback để ta quan sát thứ tự. {@code TracingPostProcessor} là
 * một {@link BeanPostProcessor} tự viết, chỉ ghi log khi gặp {@code PriceCache}.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=BeanLifecycleTest}
 *
 * <p><b>Kết quả mong đợi</b> (in ra console và được assert):
 * <pre>
 * 1. constructor
 * 2. setter injection (@Autowired)
 * 3. BeanNameAware.setBeanName(priceCache)
 * 4. BPP.postProcessBeforeInitialization
 * 5. @PostConstruct
 * 6. InitializingBean.afterPropertiesSet
 * 7. BPP.postProcessAfterInitialization   &lt;- nơi proxy AOP được tạo
 * --- context.close() ---
 * 8. @PreDestroy
 * 9. DisposableBean.destroy
 * </pre>
 * Lưu ý: {@code @PostConstruct} thực chất được gọi BÊN TRONG một BeanPostProcessor có sẵn
 * ({@code CommonAnnotationBeanPostProcessor}) ở pha "before initialization". BPP tự viết của ta không khai báo
 * {@code @Order} nên chạy trước nó; vì vậy dòng 4 đứng trước dòng 5.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đổi {@code PriceCache} thành {@code @Scope("prototype")} (test thứ hai đã làm sẵn với
 *       {@code QuoteSnapshot}): dòng 8–9 không bao giờ xuất hiện, vì container không gọi destroy cho prototype.</li>
 *   <li>Trong {@code @PostConstruct} gọi một method {@code @Transactional} của chính nó: không có transaction,
 *       vì proxy chỉ được tạo ở bước 7 (mục 8.5). Dùng {@code ApplicationRunner} thay thế.</li>
 *   <li>Trong {@code postProcessAfterInitialization} trả về một object khác (ví dụ một wrapper): bean mà
 *       người khác nhận được chính là object đó. Đây là cách Spring AOP thay bean gốc bằng proxy.</li>
 * </ol>
 */
class BeanLifecycleTest {

    static final List<String> EVENTS = new ArrayList<>();

    static void log(String step) {
        EVENTS.add(step);
        System.out.println("[LIFECYCLE] " + EVENTS.size() + ". " + step);
    }

    @Component
    static class MarketDataFeed { }

    @Component
    static class PriceCache implements BeanNameAware, InitializingBean, DisposableBean {

        PriceCache() { log("constructor"); }

        @Autowired
        void setFeed(MarketDataFeed feed) { log("setter injection (@Autowired)"); }

        @Override
        public void setBeanName(String name) { log("BeanNameAware.setBeanName(" + name + ")"); }

        @PostConstruct
        void loadPrices() { log("@PostConstruct"); }

        @Override
        public void afterPropertiesSet() { log("InitializingBean.afterPropertiesSet"); }

        @PreDestroy
        void flush() { log("@PreDestroy"); }

        @Override
        public void destroy() { log("DisposableBean.destroy"); }
    }

    @Component
    @Scope("prototype")
    static class QuoteSnapshot {
        @PostConstruct void init() { log("QuoteSnapshot @PostConstruct"); }
        @PreDestroy void cleanup() { log("QuoteSnapshot @PreDestroy"); }   // sẽ KHÔNG bao giờ chạy
    }

    /** BPP được áp cho MỌI bean; ở đây chỉ log khi gặp PriceCache cho đỡ rối. */
    @Component
    static class TracingPostProcessor implements BeanPostProcessor {
        @Override
        public Object postProcessBeforeInitialization(Object bean, String beanName) {
            if (bean instanceof PriceCache) log("BPP.postProcessBeforeInitialization");
            return bean;
        }

        @Override
        public Object postProcessAfterInitialization(Object bean, String beanName) {
            if (bean instanceof PriceCache) log("BPP.postProcessAfterInitialization");
            return bean;   // AOP auto-proxy creator trả về PROXY ở chính chỗ này
        }
    }

    @BeforeEach
    void reset() { EVENTS.clear(); }

    @Test
    void singleton_thuTuCallbackDayDu() {
        var ctx = new AnnotationConfigApplicationContext(
                TracingPostProcessor.class, MarketDataFeed.class, PriceCache.class);
        System.out.println("[LIFECYCLE] --- context.close() ---");
        ctx.close();

        assertThat(EVENTS).containsExactly(
                "constructor",
                "setter injection (@Autowired)",
                "BeanNameAware.setBeanName(beanLifecycleTest.PriceCache)",
                "BPP.postProcessBeforeInitialization",
                "@PostConstruct",
                "InitializingBean.afterPropertiesSet",
                "BPP.postProcessAfterInitialization",
                "@PreDestroy",
                "DisposableBean.destroy");
    }

    @Test
    void prototype_khongDuocGoiDestroy() {
        var ctx = new AnnotationConfigApplicationContext(QuoteSnapshot.class);
        ctx.getBean(QuoteSnapshot.class);
        ctx.getBean(QuoteSnapshot.class);
        ctx.close();

        System.out.println("[KẾT QUẢ] prototype: " + EVENTS + " -> có init 2 lần, KHÔNG có @PreDestroy");
        assertThat(EVENTS).containsExactly("QuoteSnapshot @PostConstruct", "QuoteSnapshot @PostConstruct");
    }
}
