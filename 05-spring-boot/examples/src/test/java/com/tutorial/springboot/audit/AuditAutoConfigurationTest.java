package com.tutorial.springboot.audit;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Test auto-configuration bằng {@link ApplicationContextRunner}: dựng context tí hon chỉ với những gì ta chỉ định,
 * mỗi test một kịch bản, chạy trong vài chục mili giây (không cần {@code @SpringBootTest}).
 *
 * <p>Xem {@code 05-spring-boot/01-spring-boot-auto-config.md}, Phần 4 (mục 4.3, Bước 5) và Phần 3 (3.3, 3.4).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=AuditAutoConfigurationTest}
 *
 * <p><b>Kết quả mong đợi:</b> 6 kịch bản đều xanh:
 * có endpoint → có bean; người dùng tự khai báo bean → auto-config lùi lại; {@code enabled=false} → không có bean;
 * không có class {@code AuditClient} trên classpath → không có bean; thiếu endpoint → context FAIL vì validation;
 * {@code timeout} mặc định 5s nếu không cấu hình.
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Xóa {@code @ConditionalOnMissingBean} trong {@code AuditAutoConfiguration}: test {@code luiLai...} fail vì
 *       giờ có HAI bean {@code AuditClient} (lỗi "expected single matching bean but found 2" khi inject).</li>
 *   <li>Đổi {@code matchIfMissing = true} thành {@code false}: test {@code coEndpoint_thiTaoBean} fail, vì giờ
 *       phải đặt {@code tutorial.audit.enabled=true} tường minh mới bật.</li>
 *   <li>Xóa {@code @Validated} trên {@code AuditProperties}: test thiếu endpoint chuyển thành context chạy được với
 *       {@code endpoint = null}, lỗi bị đẩy tới lúc gửi audit đầu tiên.</li>
 * </ol>
 */
class AuditAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AuditAutoConfiguration.class));

    @Test
    void coEndpoint_thiTaoBean() {
        runner.withPropertyValues("tutorial.audit.endpoint=http://audit", "tutorial.audit.timeout=250ms")
              .run(ctx -> {
                  assertThat(ctx).hasSingleBean(AuditClient.class);
                  assertThat(ctx.getBean(AuditClient.class).timeout()).isEqualTo(Duration.ofMillis(250));
              });
    }

    @Test
    void khongCauHinhTimeout_thiDungDefaultValue() {
        runner.withPropertyValues("tutorial.audit.endpoint=http://audit")
              .run(ctx -> assertThat(ctx.getBean(AuditClient.class).timeout()).isEqualTo(Duration.ofSeconds(5)));
    }

    @Test
    void luiLai_khiNguoiDungTuKhaiBaoBean() {
        AuditClient custom = new AuditClient("http://custom", Duration.ofSeconds(1));
        runner.withPropertyValues("tutorial.audit.endpoint=http://audit")
              .withBean(AuditClient.class, () -> custom)          // "service" tự khai báo bean của nó
              .run(ctx -> {
                  assertThat(ctx).hasSingleBean(AuditClient.class);  // vẫn chỉ MỘT bean
                  assertThat(ctx.getBean(AuditClient.class)).isSameAs(custom);
              });
    }

    @Test
    void tatBangProperty() {
        runner.withPropertyValues("tutorial.audit.enabled=false")
              .run(ctx -> assertThat(ctx).doesNotHaveBean(AuditClient.class));
    }

    @Test
    void khongCoThuVienTrenClasspath_thiKhongTao() {
        runner.withPropertyValues("tutorial.audit.endpoint=http://audit")
              .withClassLoader(new FilteredClassLoader(AuditClient.class))   // giả lập thiếu jar
              .run(ctx -> assertThat(ctx).doesNotHaveBean(AuditClient.class));
    }

    @Test
    void thieuEndpoint_contextFailNgayLucKhoiDong() {
        runner.run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(ctx.getStartupFailure()).rootCause().isInstanceOf(BindValidationException.class);
            System.out.println("[KẾT QUẢ] thiếu endpoint -> " + ctx.getStartupFailure().getCause().getMessage());
        });
    }
}
