package com.tutorial.web.pipeline;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Servlet Filter: chạy TRƯỚC DispatcherServlet, không biết controller nào sẽ xử lý.
 * Xem 01-spring-mvc-rest-api.md, Phần 2 "Filter vs HandlerInterceptor vs AOP".
 *
 * <p>Việc điển hình của filter: gắn correlation id (X-Request-Id) cho mọi request, đưa vào MDC để mọi dòng
 * log cùng request có chung id. Header phải set TRƯỚC {@code chain.doFilter}: sau đó body có thể đã ghi
 * và response đã commit, set header lúc ấy là vô tác dụng.
 *
 * <p>{@code @Component} -> Spring Boot tự đăng ký filter cho MỌI URL. Muốn giới hạn URL/thứ tự thì dùng
 * {@code FilterRegistrationBean} hoặc {@code @Order}.
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Bỏ khối {@code finally { MDC.remove }}: thread Tomcat được tái sử dụng nên request sau có thể
 *       "thừa hưởng" requestId của request trước trong log.</li>
 *   <li>Thêm {@code if (req.getHeader("X-Block") != null) { res.sendError(403); return; }} trước chain.doFilter:
 *       gọi curl với header đó -> trace chỉ còn FILTER, interceptor và controller không chạy.</li>
 * </ul>
 */
@Component
public class RequestIdFilter extends OncePerRequestFilter { // đảm bảo 1 lần/request kể cả khi forward /error

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String requestId = req.getHeader("X-Request-Id");
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }
        res.setHeader("X-Request-Id", requestId);
        MDC.put("requestId", requestId);
        ExecutionTrace.add("FILTER before " + req.getMethod() + " " + req.getRequestURI());
        try {
            chain.doFilter(req, res); // cho request đi tiếp vào DispatcherServlet
        } finally {
            ExecutionTrace.add("FILTER after status=" + res.getStatus());
            MDC.remove("requestId"); // BẮT BUỘC dọn: thread pool tái sử dụng thread
        }
    }
}
