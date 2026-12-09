package com.tutorial.springcore.container;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanCurrentlyInCreationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Circular dependency: A cần B, B cần A.
 *
 * <p>Xem {@code 04-spring-core/01-ioc-di-bean.md}, Phần 6 (mục 6.1–6.4).
 *
 * <p><b>Bối cảnh:</b> {@code OrderService} cần {@code RiskService} để kiểm tra rủi ro trước khi đặt lệnh;
 * {@code RiskService} lại cần {@code OrderService} để đếm lệnh đang mở. Thiết kế vòng tròn kinh điển.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=CircularDependencyTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ol>
 *   <li>Constructor injection hai chiều: LUÔN lỗi {@code BeanCurrentlyInCreationException}, kể cả Spring
 *       thuần. Không thể gọi constructor A khi chưa có B và ngược lại; three-level cache không cứu được.</li>
 *   <li>Field injection hai chiều trên Spring Core thuần: CHẠY ĐƯỢC, nhờ three-level cache (A được tạo bằng
 *       constructor rỗng, "lộ sớm" ra cache, B lấy A dở dang đó).</li>
 *   <li>Cùng code field injection nhưng chạy bằng {@code SpringApplication} (Boot 2.6+): LỖI, vì Boot đặt
 *       {@code allowCircularReferences = false} mặc định.</li>
 *   <li>Boot + {@code spring.main.allow-circular-references=true}: chạy lại được (cách "chữa cháy", không nên).</li>
 *   <li>Constructor injection + {@code @Lazy} ở một phía: chạy được, vì Spring inject một proxy lười.</li>
 * </ol>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Đọc message lỗi in ra console: Spring vẽ sẵn vòng lặp kiểu
 *       {@code ┌─────┐ orderService ↑ ↓ riskService └─────┘} khi chạy qua Boot.</li>
 *   <li>Trong test 5, in {@code getClass()} của field {@code orders} bên trong {@code LazyRisk}: thấy
 *       {@code $$SpringCGLIB$$}, chứng tỏ đó là proxy chứ chưa phải bean thật.</li>
 *   <li>Cách sửa đúng (mục 6.4): tách phần "đếm lệnh đang mở" ra bean thứ ba {@code OpenOrderCounter} mà cả
 *       hai cùng phụ thuộc. Hãy tự refactor và xóa test 3–5.</li>
 * </ol>
 */
class CircularDependencyTest {

    // ---- 1. Constructor injection hai chiều ----
    @Component static class CtorOrder { CtorOrder(CtorRisk risk) { } }
    @Component static class CtorRisk  { CtorRisk(CtorOrder order) { } }

    // ---- 2,3,4. Field injection hai chiều ----
    @Component static class FieldOrder { @Autowired FieldRisk risk; }
    @Component static class FieldRisk  { @Autowired FieldOrder orders; }

    // ---- 5. Constructor + @Lazy ----
    @Component static class LazyOrder { final LazyRisk risk; LazyOrder(LazyRisk risk) { this.risk = risk; } }
    @Component static class LazyRisk  { final LazyOrder orders; LazyRisk(@Lazy LazyOrder orders) { this.orders = orders; } }

    @Test
    void constructorInjection_vongLap_luonLoi() {
        assertThatThrownBy(() -> new AnnotationConfigApplicationContext(CtorOrder.class, CtorRisk.class))
                .hasRootCauseInstanceOf(BeanCurrentlyInCreationException.class);
    }

    @Test
    void fieldInjection_springThuan_chayDuocNhoThreeLevelCache() {
        try (var ctx = new AnnotationConfigApplicationContext(FieldOrder.class, FieldRisk.class)) {
            FieldOrder order = ctx.getBean(FieldOrder.class);
            assertThat(order.risk.orders).isSameAs(order);
            System.out.println("[KẾT QUẢ] Spring thuần: vòng field injection chạy được (allowCircularReferences=true)");
        }
    }

    @Test
    void fieldInjection_springBoot26Tro_di_biCam() {
        assertThatThrownBy(() -> boot(FieldOrder.class, FieldRisk.class).run())
                .hasRootCauseInstanceOf(BeanCurrentlyInCreationException.class)
                .satisfies(e -> System.out.println("[KẾT QUẢ] Boot cấm vòng lặp: " + e.getMessage()));
    }

    @Test
    void fieldInjection_boot_batLaiBangProperty() {
        try (ConfigurableApplicationContext ctx = boot(FieldOrder.class, FieldRisk.class)
                .properties("spring.main.allow-circular-references=true").run()) {
            assertThat(ctx.getBean(FieldOrder.class).risk).isNotNull();
        }
    }

    @Test
    void constructorInjection_coLazy_chayDuoc() {
        try (var ctx = new AnnotationConfigApplicationContext(LazyOrder.class, LazyRisk.class)) {
            LazyRisk risk = ctx.getBean(LazyRisk.class);
            System.out.println("[KẾT QUẢ] @Lazy inject: " + risk.orders.getClass().getSimpleName());
            assertThat(risk.orders.getClass().getName()).contains("$$SpringCGLIB$$");
        }
    }

    /** SpringApplication tối giản: không auto-config, không web, chỉ để có hành vi mặc định của Boot. */
    private static SpringApplicationBuilder boot(Class<?>... sources) {
        return new SpringApplicationBuilder(sources)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false);
    }
}
