package com.tutorial.springcore.app;

import com.tutorial.springcore.app.aop.QuoteService;
import com.tutorial.springcore.app.tx.selfinvocation.BrokenOrderImportService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * Ứng dụng Spring Boot nhỏ chứa các demo AOP, {@code @Transactional}, {@code @Async} của module 04.
 *
 * <p>Các demo chính nằm ở test ({@code src/test/java/com/tutorial/springcore/app}); class này chỉ để bạn chạy
 * thử và thấy tận mắt: bean mà Spring đưa cho bạn KHÔNG phải object của class bạn viết, mà là PROXY.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 04-spring-core/examples/pom.xml spring-boot:run}
 * (ứng dụng không có web, in xong là tự tắt).
 *
 * <p><b>Kết quả mong đợi:</b>
 * <pre>
 * [PROXY] QuoteService             -> com.tutorial.springcore.app.aop.QuoteService$$SpringCGLIB$$0
 * [PROXY] BrokenOrderImportService -> ...BrokenOrderImportService$$SpringCGLIB$$0
 * </pre>
 * Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 3 và mục 8.5 của file 01.
 *
 * <p><b>Thử chọc ngoáy:</b> xóa {@code @Timed} khỏi mọi method của {@code QuoteService} rồi chạy lại: class
 * in ra không còn {@code $$SpringCGLIB$$} nữa, vì bean không có advice nào thì Spring không cần bọc proxy.
 */
@SpringBootApplication
@EnableAsync
public class SpringCoreDemoApplication {

    public static void main(String[] args) {
        SpringApplication.run(SpringCoreDemoApplication.class, args);
    }

    @Bean
    CommandLineRunner printProxies(QuoteService quoteService, BrokenOrderImportService importService) {
        return args -> {
            System.out.println("[PROXY] QuoteService             -> " + quoteService.getClass().getName());
            System.out.println("[PROXY] BrokenOrderImportService -> " + importService.getClass().getName());
        };
    }
}
