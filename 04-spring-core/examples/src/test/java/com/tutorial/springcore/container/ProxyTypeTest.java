package com.tutorial.springcore.container;

import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.aop.support.AopUtils;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * JDK dynamic proxy vs CGLIB: hai cách "chen" code vào object mà không sửa class.
 *
 * <p>Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 3 (mục 3.2–3.4).
 *
 * <p><b>Bối cảnh:</b> {@code OrderGateway} (interface) và {@code VpsOrderGateway} (cài đặt) gửi lệnh lên sàn.
 * Ta muốn ghi log mọi lời gọi mà không sửa {@code VpsOrderGateway}.
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=ProxyTypeTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <ul>
 *   <li>Proxy tự viết bằng {@link Proxy#newProxyInstance}: class tên kiểu {@code $Proxy12} (nằm trong package {@code jdk.proxyN} nếu interface public, hoặc cùng package
 *       với interface nếu interface không public như ở đây), chỉ
 *       implement interface, KHÔNG phải {@code VpsOrderGateway} ({@code instanceof} trả false).</li>
 *   <li>{@link ProxyFactory} với {@code proxyTargetClass=false}: Spring chọn JDK proxy (vì có interface).</li>
 *   <li>{@code proxyTargetClass=true} (mặc định của Spring Boot): CGLIB, class con tên
 *       {@code VpsOrderGateway$$SpringCGLIB$$0}, nên {@code instanceof VpsOrderGateway} là true.</li>
 *   <li>Method {@code final} không được CGLIB override → interceptor KHÔNG chạy (log không ghi).</li>
 * </ul>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Trong test JDK proxy, thử ép kiểu {@code (VpsOrderGateway) proxy}: {@code ClassCastException}. Đây là
 *       lỗi kinh điển khi inject theo class cụ thể mà bean lại bị bọc bằng JDK proxy.</li>
 *   <li>Bỏ {@code final} ở {@code VpsOrderGateway.version()}: test cuối fail vì giờ interceptor đã chặn được.</li>
 *   <li>Trong Boot, đặt {@code spring.aop.proxy-target-class=false} trong application.properties rồi chạy
 *       {@code AopTimingTest}: bean có interface sẽ thành JDK proxy.</li>
 * </ol>
 */
class ProxyTypeTest {

    interface OrderGateway { String send(String symbol, int qty); }

    static class VpsOrderGateway implements OrderGateway {
        public String send(String symbol, int qty) { return "ACK " + symbol + " x" + qty; }
        public final String version() { return "v1"; }  // final: CGLIB không override được
    }

    private final List<String> calls = new ArrayList<>();

    /** Interceptor dùng chung: ghi tên method rồi gọi tiếp object thật. */
    private final MethodInterceptor logging = invocation -> {
        calls.add(invocation.getMethod().getName());
        return invocation.proceed();
    };

    @Test
    void jdkProxyTuViet_chiImplementInterface() {
        OrderGateway target = new VpsOrderGateway();
        InvocationHandler handler = (proxy, method, args) -> {
            calls.add(method.getName());           // "advice" chạy trước
            return method.invoke(target, args);    // rồi chuyển cho object thật
        };
        OrderGateway proxy = (OrderGateway) Proxy.newProxyInstance(
                OrderGateway.class.getClassLoader(), new Class<?>[]{OrderGateway.class}, handler);

        String result = proxy.send("VNM", 100);
        System.out.println("[KẾT QUẢ] JDK proxy tự viết: class = " + proxy.getClass().getName() + ", kết quả = " + result);

        assertThat(calls).containsExactly("send");
        assertThat(proxy).isNotInstanceOf(VpsOrderGateway.class);
    }

    @Test
    void springProxyFactory_jdkVsCglib() {
        ProxyFactory jdkFactory = new ProxyFactory(new VpsOrderGateway());
        jdkFactory.setProxyTargetClass(false);     // có interface → JDK proxy
        jdkFactory.addAdvice(logging);
        Object jdkProxy = jdkFactory.getProxy();

        ProxyFactory cglibFactory = new ProxyFactory(new VpsOrderGateway());
        cglibFactory.setProxyTargetClass(true);    // Spring Boot mặc định như vậy
        cglibFactory.addAdvice(logging);
        Object cglibProxy = cglibFactory.getProxy();

        System.out.println("[KẾT QUẢ] proxyTargetClass=false -> " + jdkProxy.getClass().getName());
        System.out.println("[KẾT QUẢ] proxyTargetClass=true  -> " + cglibProxy.getClass().getName());

        assertThat(AopUtils.isJdkDynamicProxy(jdkProxy)).isTrue();
        assertThat(jdkProxy).isNotInstanceOf(VpsOrderGateway.class);
        assertThat(AopUtils.isCglibProxy(cglibProxy)).isTrue();
        assertThat(cglibProxy.getClass().getName()).contains("$$SpringCGLIB$$");
        assertThat(cglibProxy).isInstanceOf(VpsOrderGateway.class);
    }

    @Test
    void cglib_khongChanDuocMethodFinal() {
        ProxyFactory factory = new ProxyFactory(new VpsOrderGateway());
        factory.setProxyTargetClass(true);
        factory.addAdvice(logging);
        VpsOrderGateway proxy = (VpsOrderGateway) factory.getProxy();

        proxy.send("FPT", 10);
        proxy.version();   // final → chạy thẳng code gốc, interceptor không biết

        System.out.println("[KẾT QUẢ] các lời gọi interceptor thấy: " + calls + " (thiếu 'version' vì method final)");
        assertThat(calls).containsExactly("send");
    }
}
