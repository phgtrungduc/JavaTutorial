package com.tutorial.springboot.app;

import com.tutorial.springboot.app.config.OmsProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.context.ConfigurableApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Thứ tự ưu tiên property và profile, quan sát trên CÙNG một key {@code oms.max-order-qty}.
 *
 * <p>Xem {@code 05-spring-boot/01-spring-boot-auto-config.md}, Phần 5 (5.2 bảng thứ tự ưu tiên), Phần 6 (profiles)
 * và Phần 7 (validation của {@code @ConfigurationProperties}).
 *
 * <p>Mỗi test khởi động ứng dụng thật bằng {@link SpringApplicationBuilder} (không web server), giống hệt
 * {@code java -jar app.jar ...}, rồi đọc {@link OmsProperties} đã bind.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=PropertyPrecedenceTest}
 *
 * <p><b>Kết quả mong đợi</b> (từ thấp lên cao, nguồn sau thắng nguồn trước):
 * <pre>
 * default properties (setDefaultProperties)   -> chỉ dùng khi không nguồn nào khác có key (oms.order-timeout... )
 * application.yml (trong jar)                 -> 500000
 * application-prod.yml (profile prod)         -> 100000
 * System property -Doms.max-order-qty         -> 200000
 * tham số dòng lệnh --oms.max-order-qty       -> 300000
 * </pre>
 * (Biến môi trường {@code OMS_MAX_ORDER_QTY} nằm giữa System property và file cấu hình, nhưng Java không đặt được
 * env cho chính process đang chạy, nên hãy thử bằng tay, xem "Thử chọc ngoáy" trong {@code BootDemoApplication}.)
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong test cuối, đổi {@code 0} thành {@code 2000000}: vẫn fail, lần này do {@code @Max(1_000_000)}.</li>
 *   <li>Viết {@code --oms.maxOrderQty=9} hoặc {@code --OMS_MAX_ORDER_QTY=9}: vẫn bind được nhờ relaxed binding (5.4).</li>
 *   <li>Thêm {@code oms.max-order-qty=1} vào {@code .properties(...)} của test đầu: không đổi gì, vì default
 *       properties có ưu tiên thấp nhất, thua application.yml.</li>
 * </ol>
 */
class PropertyPrecedenceTest {

    private static final String KEY = "oms.max-order-qty";

    @AfterEach
    void clearSystemProperty() { System.clearProperty(KEY); }

    private static SpringApplicationBuilder app() {
        return new SpringApplicationBuilder(BootDemoApplication.class).web(WebApplicationType.NONE);
    }

    private static int maxQty(ConfigurableApplicationContext ctx) {
        return ctx.getBean(OmsProperties.class).maxOrderQty();
    }

    @Test
    void defaultProperties_thuaApplicationYml() {
        try (var ctx = app().properties(KEY + "=1", "oms.exchange=FROM_DEFAULTS").run()) {
            System.out.println("[KẾT QUẢ] yml thắng default properties: " + maxQty(ctx));
            assertThat(maxQty(ctx)).isEqualTo(500_000);
            assertThat(ctx.getBean(OmsProperties.class).exchange()).isEqualTo("HOSE");
        }
    }

    @Test
    void profileProd_thangFileChung() {
        try (var ctx = app().profiles("prod").run()) {
            OmsProperties oms = ctx.getBean(OmsProperties.class);
            System.out.println("[KẾT QUẢ] profile prod: " + oms);
            assertThat(oms.maxOrderQty()).isEqualTo(100_000);       // ghi đè bởi application-prod.yml
            assertThat(oms.exchange()).isEqualTo("HOSE");           // key không có trong file prod → giữ giá trị chung
        }
    }

    @Test
    void systemProperty_thangFileCauHinh() {
        System.setProperty(KEY, "200000");
        try (var ctx = app().profiles("prod").run()) {
            assertThat(maxQty(ctx)).isEqualTo(200_000);
        }
    }

    @Test
    void thamSoDongLenh_thangSystemProperty() {
        System.setProperty(KEY, "200000");
        try (var ctx = app().profiles("prod").run("--" + KEY + "=300000")) {
            System.out.println("[KẾT QUẢ] --tham-số thắng -D và file: " + maxQty(ctx));
            assertThat(maxQty(ctx)).isEqualTo(300_000);
        }
    }

    @Test
    void giaTriViPhamValidation_ungDungKhongKhoiDong() {
        assertThatThrownBy(() -> app().run("--" + KEY + "=0"))
                .hasRootCauseInstanceOf(BindValidationException.class)
                .rootCause().hasMessageContaining("maxOrderQty");
    }
}
