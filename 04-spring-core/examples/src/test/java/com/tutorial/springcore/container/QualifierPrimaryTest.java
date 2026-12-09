package com.tutorial.springcore.container;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.NoUniqueBeanDefinitionException;
import org.springframework.beans.factory.UnsatisfiedDependencyException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Primary;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Nhiều bean cùng kiểu: Spring chọn bean nào? {@code @Primary}, {@code @Qualifier}, inject List/Map.
 *
 * <p>Xem {@code 04-spring-core/01-ioc-di-bean.md}, Phần 5 (mục 5.1–5.3).
 *
 * <p><b>Bối cảnh:</b> interface {@code ExchangeGateway} có hai cài đặt: {@code HoseGateway} (sàn HOSE) và
 * {@code HnxGateway} (sàn HNX).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=QualifierPrimaryTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>Không có {@code @Primary}/{@code @Qualifier}: khởi động lỗi {@code NoUniqueBeanDefinitionException}
 *       ("expected single matching bean but found 2").</li>
 *   <li>Có {@code @Primary} trên HOSE: chỗ nào không nói gì nhận HOSE; chỗ có {@code @Qualifier("hnx")} nhận HNX.
 *       {@code @Qualifier} thắng {@code @Primary}.</li>
 *   <li>Inject {@code List<ExchangeGateway>}: nhận cả hai, theo thứ tự {@code @Order}.
 *       {@code Map<String, ExchangeGateway>}: key là tên bean.</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đặt {@code @Primary} lên cả hai gateway: lỗi "more than one 'primary' bean found".</li>
 *   <li>Đổi tên tham số constructor của {@code SmartRouter} thành {@code hnx} và bỏ {@code @Qualifier}: Spring vẫn
 *       chọn được nhờ khớp tên tham số với tên bean (cần biên dịch với {@code -parameters}, Boot parent đã bật).
 *       Nhưng nếu có {@code @Primary} thì {@code @Primary} được ưu tiên hơn tên tham số.</li>
 *   <li>Đổi {@code @Order(1)}/{@code @Order(2)} cho nhau: thứ tự trong List đảo lại.</li>
 * </ol>
 */
class QualifierPrimaryTest {

    interface ExchangeGateway { String exchange(); }

    @Component("hose") @Order(1)
    static class HoseGateway implements ExchangeGateway { public String exchange() { return "HOSE"; } }

    @Component("hnx") @Order(2)
    static class HnxGateway implements ExchangeGateway { public String exchange() { return "HNX"; } }

    @Component("hose") @Order(1) @Primary
    static class PrimaryHoseGateway implements ExchangeGateway { public String exchange() { return "HOSE"; } }

    @Component
    static class DefaultRouter {
        final ExchangeGateway gateway;
        DefaultRouter(ExchangeGateway gateway) { this.gateway = gateway; }
    }

    @Component
    static class SmartRouter {
        final ExchangeGateway gateway;
        SmartRouter(@Qualifier("hnx") ExchangeGateway gateway) { this.gateway = gateway; }
    }

    @Component
    static class FanOutRouter {
        final List<ExchangeGateway> all;
        final Map<String, ExchangeGateway> byName;
        FanOutRouter(List<ExchangeGateway> all, Map<String, ExchangeGateway> byName) {
            this.all = all;
            this.byName = byName;
        }
    }

    @Test
    void haiBeanCungKieu_khongChiDinh_thiLoi() {
        assertThatThrownBy(() -> new AnnotationConfigApplicationContext(
                HoseGateway.class, HnxGateway.class, DefaultRouter.class))
                .isInstanceOf(UnsatisfiedDependencyException.class)
                .hasRootCauseInstanceOf(NoUniqueBeanDefinitionException.class)
                .satisfies(e -> System.out.println("[KẾT QUẢ] lỗi khi khởi động: " + e.getCause().getMessage()));
    }

    @Test
    void primaryLaMacDinh_qualifierThangPrimary() {
        try (var ctx = new AnnotationConfigApplicationContext(
                PrimaryHoseGateway.class, HnxGateway.class, DefaultRouter.class, SmartRouter.class)) {
            String byDefault = ctx.getBean(DefaultRouter.class).gateway.exchange();
            String byQualifier = ctx.getBean(SmartRouter.class).gateway.exchange();
            System.out.println("[KẾT QUẢ] DefaultRouter -> " + byDefault + ", SmartRouter(@Qualifier hnx) -> " + byQualifier);

            assertThat(byDefault).isEqualTo("HOSE");
            assertThat(byQualifier).isEqualTo("HNX");
        }
    }

    @Test
    void injectList_vaMap_nhanTatCa() {
        try (var ctx = new AnnotationConfigApplicationContext(
                HnxGateway.class, HoseGateway.class, FanOutRouter.class)) {
            FanOutRouter router = ctx.getBean(FanOutRouter.class);
            System.out.println("[KẾT QUẢ] List theo @Order: "
                    + router.all.stream().map(ExchangeGateway::exchange).toList()
                    + ", Map keys: " + router.byName.keySet());

            assertThat(router.all).extracting(ExchangeGateway::exchange).containsExactly("HOSE", "HNX");
            assertThat(router.byName).containsOnlyKeys("hose", "hnx");
        }
    }
}
