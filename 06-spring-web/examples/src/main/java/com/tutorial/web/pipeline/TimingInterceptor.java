package com.tutorial.web.pipeline;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

/**
 * HandlerInterceptor: chạy BÊN TRONG DispatcherServlet, quanh handler, và BIẾT handler là method nào.
 * Xem 01-spring-mvc-rest-api.md, Phần 2 và Phần 1.3 (luồng DispatcherServlet).
 *
 * <p>Thứ tự với một request thành công:
 * <pre>
 * FILTER before -> preHandle -> CONTROLLER -> (body JSON đã được ghi!) -> postHandle -> afterCompletion -> FILTER after
 * </pre>
 * Với {@code @RestController}, body được ghi ngay khi handler trả về (bởi HttpMessageConverter), TRƯỚC
 * {@code postHandle}. Vì vậy set header trong postHandle thường vô tác dụng - dùng ResponseBodyAdvice hoặc Filter.
 * Khi controller ném exception: postHandle KHÔNG chạy, afterCompletion vẫn chạy (giống finally).
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Cho {@code preHandle} trả {@code false} khi {@code hm.getMethod().getName().equals("get")}: GET /orders/1
 *       trả 200 rỗng, trace không có CONTROLLER - interceptor chặn được vì biết handler.</li>
 *   <li>Thêm {@code response.setHeader("X-Late", "1")} trong postHandle rồi curl -i: header không xuất hiện.</li>
 * </ul>
 */
@Component
public class TimingInterceptor implements HandlerInterceptor {

    private static final String START = TimingInterceptor.class.getName() + ".start";

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) {
        req.setAttribute(START, System.nanoTime());
        String name = handler instanceof HandlerMethod hm
                ? hm.getBeanType().getSimpleName() + "#" + hm.getMethod().getName() // Filter không có thông tin này
                : handler.getClass().getSimpleName();
        ExecutionTrace.add("INTERCEPTOR preHandle handler=" + name);
        return true; // false = dừng, controller không được gọi
    }

    @Override
    public void postHandle(HttpServletRequest req, HttpServletResponse res, Object handler, ModelAndView mav) {
        ExecutionTrace.add("INTERCEPTOR postHandle committed=" + res.isCommitted());
    }

    @Override
    public void afterCompletion(HttpServletRequest req, HttpServletResponse res, Object handler, Exception ex) {
        long tookMicros = (System.nanoTime() - (long) req.getAttribute(START)) / 1_000;
        ExecutionTrace.add("INTERCEPTOR afterCompletion took=" + tookMicros + "us");
    }
}
