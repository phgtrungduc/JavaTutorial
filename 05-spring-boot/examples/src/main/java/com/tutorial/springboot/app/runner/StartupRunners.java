package com.tutorial.springboot.app.runner;

import com.tutorial.springboot.app.config.OmsProperties;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;

import java.util.Arrays;

/**
 * {@link CommandLineRunner} vs {@link ApplicationRunner}: cả hai chạy SAU KHI context refresh xong, ngay trước khi
 * {@code SpringApplication.run} trả về (Phần 10, luồng khởi động). Đây là chỗ đúng để chạy logic khởi động cần bean
 * đã hoàn chỉnh (có proxy, có transaction), thay vì {@code @PostConstruct}.
 *
 * <p>Khác nhau: {@code CommandLineRunner} nhận {@code String[]} thô; {@code ApplicationRunner} nhận
 * {@link ApplicationArguments} đã tách sẵn option ({@code --symbol=VNM}) và non-option.
 *
 * <p>Test: {@code StartupRunnersTest}. Thử chọc ngoáy: đổi {@code @Order(1)} và {@code @Order(2)} cho nhau rồi chạy
 * lại, thứ tự các dòng {@code [RUNNER]} đảo ngược; ném exception trong một runner: ứng dụng dừng khởi động.
 */
@Configuration(proxyBeanMethods = false)
public class StartupRunners {

    @Bean
    @Order(1)
    CommandLineRunner printConfig(OmsProperties oms) {
        return args -> {
            System.out.println("[RUNNER 1] CommandLineRunner args thô = " + Arrays.toString(args));
            System.out.println("[CONFIG] " + oms);
        };
    }

    @Bean
    @Order(2)
    ApplicationRunner parseArgs() {
        return args -> System.out.println("[RUNNER 2] ApplicationRunner option names = " + args.getOptionNames()
                + ", symbol = " + args.getOptionValues("symbol")
                + ", non-option = " + args.getNonOptionArgs());
    }
}
