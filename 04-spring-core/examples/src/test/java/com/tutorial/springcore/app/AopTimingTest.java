package com.tutorial.springcore.app;

import com.tutorial.springcore.app.aop.PricingEngine;
import com.tutorial.springcore.app.aop.QuoteService;
import com.tutorial.springcore.app.aop.TimingAspect;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AOP: aspect {@code @Around} đo thời gian, class name của proxy, và self-invocation với aspect tự viết.
 *
 * <p>Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 2 (aspect), Phần 3.4 (Spring chọn proxy nào),
 * Phần 4 (self-invocation áp dụng cho MỌI annotation chạy bằng proxy).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=AopTimingTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>{@code [TIMING] QuoteService.bestPrice(..) took ~20 ms} khi gọi từ bên ngoài.</li>
 *   <li>Gọi {@code quoteBoard(3 mã)}: KHÔNG có dòng TIMING nào, vì 3 lời gọi {@code bestPrice} là {@code this.bestPrice}.</li>
 *   <li>Class của bean: {@code QuoteService$$SpringCGLIB$$0}. {@code PricingEngine} có interface nhưng vẫn là CGLIB,
 *       vì Spring Boot mặc định {@code spring.aop.proxy-target-class=true}.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Thêm {@code spring.aop.proxy-target-class=false} vào application.properties: {@code PricingEngine} thành JDK
 *       proxy ({@code jdk.proxy..$ProxyNN}), test cuối fail. Thử thêm {@code @Autowired SimplePricingEngine} vào test
 *       này: context không khởi động được ("is expected to be of type SimplePricingEngine but was actually of type
 *       jdk.proxy...").</li>
 *   <li>Đổi {@code @Retention(RUNTIME)} của {@code @Timed} thành {@code CLASS}: không còn dòng TIMING nào, và
 *       QuoteService không còn là proxy.</li>
 *   <li>Trong {@code TimingAspect}, xóa {@code return} trước {@code pjp.proceed()} (chỉ gọi, trả về null): method
 *       {@code bestPrice} trả về null cho caller dù code gốc vẫn chạy.</li>
 * </ol>
 */
@SpringBootTest
class AopTimingTest {

    @Autowired QuoteService quoteService;
    @Autowired PricingEngine pricingEngine;
    @Autowired TimingAspect aspect;

    @BeforeEach
    void reset() { aspect.records().clear(); }

    @Test
    void goiTuBenNgoai_aspectChay() {
        BigDecimal price = quoteService.bestPrice("VNM");
        assertThat(price).isEqualByComparingTo("85.5");
        assertThat(aspect.records()).containsExactly("QuoteService.bestPrice(..)");
    }

    @Test
    void selfInvocation_aspectKhongChay() {
        quoteService.quoteBoard(List.of("VNM", "FPT", "HPG"));
        System.out.println("[KẾT QUẢ] quoteBoard gọi bestPrice 3 lần nội bộ, aspect ghi nhận: " + aspect.records());
        assertThat(aspect.records()).isEmpty();
    }

    @Test
    void tenClassCuaProxy() {
        System.out.println("[KẾT QUẢ] QuoteService  bean class = " + quoteService.getClass().getName());
        System.out.println("[KẾT QUẢ] PricingEngine bean class = " + pricingEngine.getClass().getName());

        assertThat(quoteService.getClass().getName()).contains("$$SpringCGLIB$$");
        assertThat(AopUtils.isCglibProxy(pricingEngine)).isTrue();   // có interface vẫn CGLIB (mặc định của Boot)
        assertThat(pricingEngine.fee(new BigDecimal("10000000"))).isEqualByComparingTo("15000");
    }
}
