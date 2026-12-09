package com.tutorial.springboot.app;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code CommandLineRunner} vs {@code ApplicationRunner}: chạy sau khi context sẵn sàng, theo thứ tự {@code @Order}.
 *
 * <p>Xem {@code 05-spring-boot/01-spring-boot-auto-config.md}, Phần 10 (luồng {@code SpringApplication.run}).
 * {@link OutputCaptureExtension} bắt lại những gì in ra System.out để assert.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 05-spring-boot/examples/pom.xml test -Dtest=StartupRunnersTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <pre>
 * [RUNNER 1] CommandLineRunner args thô = [--symbol=VNM, batch-import]
 * [CONFIG] OmsProperties[exchange=HOSE, maxOrderQty=500000, orderTimeout=PT3S, symbols=[VNM, FPT, HPG]]
 * [RUNNER 2] ApplicationRunner option names = [symbol], symbol = [VNM], non-option = [batch-import]
 * </pre>
 */
@ExtendWith(OutputCaptureExtension.class)
class StartupRunnersTest {

    @Test
    void runnerChayTheoThuTuOrder_applicationRunnerTachSanOption(CapturedOutput output) {
        try (var ctx = new SpringApplicationBuilder(BootDemoApplication.class)
                .web(WebApplicationType.NONE)
                .run("--symbol=VNM", "batch-import")) {

            String out = output.getOut();
            assertThat(out).contains("[RUNNER 1] CommandLineRunner args thô = [--symbol=VNM, batch-import]")
                           .contains("option names = [symbol], symbol = [VNM], non-option = [batch-import]");
            assertThat(out.indexOf("[RUNNER 1]")).isLessThan(out.indexOf("[RUNNER 2]"));
        }
    }
}
