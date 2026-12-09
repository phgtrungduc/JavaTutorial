package com.tutorial.web.pipeline;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Interceptor KHÔNG tự chạy chỉ vì có {@code @Component} (khác Filter): phải đăng ký tường minh ở đây.
 * Thử chọc ngoáy: comment dòng addInterceptor -> trace không còn dòng INTERCEPTOR nào,
 * test FilterInterceptorOrderTest đỏ.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final TimingInterceptor timingInterceptor;

    public WebConfig(TimingInterceptor timingInterceptor) {
        this.timingInterceptor = timingInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(timingInterceptor).addPathPatterns("/api/**");
    }
}
