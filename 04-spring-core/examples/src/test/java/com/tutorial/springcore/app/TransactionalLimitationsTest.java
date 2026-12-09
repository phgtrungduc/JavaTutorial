package com.tutorial.springcore.app;

import com.tutorial.springcore.app.tx.visibility.MethodVisibilityService;
import com.tutorial.springcore.app.tx.visibility.VisibilityCaller;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code @Transactional} trên method private không có tác dụng; package-private thì có (Spring 6+, CGLIB).
 *
 * <p>Xem {@code 04-spring-core/02-aop-proxy-transaction.md}, Phần 10 (mục 10.1 và bảng tóm tắt).
 *
 * <p><b>Cách chạy:</b> {@code mvn -q -f 04-spring-core/examples/pom.xml test -Dtest=TransactionalLimitationsTest}
 *
 * <p><b>Kết quả mong đợi:</b>
 * <pre>
 * private  @Transactional (gọi nội bộ)        -> KHÔNG có transaction
 * package-private @Transactional (bean khác)  -> CÓ transaction (Spring 6.0+, trước đó bị bỏ qua im lặng)
 * public   @Transactional (gọi qua proxy)     -> CÓ transaction
 * </pre>
 *
 * <p><b>Thử chọc ngoáy:</b>
 * <ol>
 *   <li>Thêm {@code final} vào {@code publicTx()}: test {@code publicMethod} fail (false) vì CGLIB không override được.
 *       Nếu method final đó dùng một field được inject, bạn còn nhận NPE vì nó chạy trên instance proxy có
 *       field null (mục 10.1 giải thích từng bước).</li>
 *   <li>Đặt {@code spring.aop.proxy-target-class=false}: Spring vẫn phải dùng CGLIB cho
 *       {@code MethodVisibilityService} vì nó không implement interface nào. Muốn thấy JDK proxy, xem {@code ProxyTypeTest}.</li>
 * </ol>
 */
@SpringBootTest
class TransactionalLimitationsTest {

    @Autowired MethodVisibilityService service;
    @Autowired VisibilityCaller caller;

    @Test
    void privateMethod_khongCoTransaction() {
        boolean active = service.callPrivateTransactional();
        System.out.println("[KẾT QUẢ] private @Transactional -> transaction active = " + active);
        assertThat(active).isFalse();
    }

    @Test
    void packagePrivateMethod_quaProxy_coTransaction() {
        boolean active = caller.callPackagePrivate();
        System.out.println("[KẾT QUẢ] package-private @Transactional (Spring 6) -> transaction active = " + active);
        assertThat(active).isTrue();
    }

    @Test
    void publicMethod_quaProxy_coTransaction() {
        assertThat(service.publicTx()).isTrue();
    }
}
