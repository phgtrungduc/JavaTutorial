package com.tutorial.security;

import com.tutorial.security.order.Order;
import com.tutorial.security.order.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.test.context.support.WithMockUser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Method security gọi thẳng service, không qua HTTP: chứng minh kiểm quyền gắn với LOGIC NGHIỆP VỤ, nên vẫn
 * có hiệu lực khi service được gọi từ Kafka listener hay scheduled job. Xem 01-spring-security-jwt-oauth2.md,
 * Phần 3 (SecurityContextHolder) và Phần 5.4; self-invocation: 04-spring-core/02-aop-proxy-transaction.md, Phần 4.
 *
 * <p>Cách chạy: {@code mvn -q -f 08-spring-security/examples/pom.xml test -Dtest=MethodSecurityTest}
 *
 * <p>Kết quả mong đợi: không có user -> AuthenticationCredentialsNotFoundException; thiếu quyền ->
 * AccessDeniedException; và test cuối cho thấy LỖ HỔNG self-invocation: trader hủy được toàn bộ lệnh.
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Đổi {@code @WithMockUser(username = "alice", authorities = ...)} của test self-invocation thành
 *       {@code roles = "ADMIN"} - test vẫn xanh, nhưng giờ thì hợp lệ. Lỗ hổng chỉ lộ ra với user KHÔNG phải admin.</li>
 *   <li>In {@code orderService.getClass()} - tên class có {@code $$SpringCGLIB$$}: đó là proxy làm việc kiểm quyền.</li>
 * </ul>
 */
@SpringBootTest
class MethodSecurityTest {

    @Autowired
    OrderService orderService;

    @Test
    void khongCoUserTrongContext_biChanNgay() {
        // Ví dụ: một @Scheduled job quên thiết lập SecurityContext
        assertThatThrownBy(() -> orderService.listMine())
                .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
    }

    @Test
    @WithMockUser(username = "vic", authorities = "SCOPE_orders.read")
    void scopeDoc_listMineDuoc_nhungKhongDatLenhDuoc() {
        assertThat(orderService.listMine()).isNotNull();
        assertThatThrownBy(() -> orderService.place("FPT", 100)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @WithMockUser(username = "alice", authorities = {"ROLE_TRADER", "SCOPE_orders.write"})
    void trader_goiCancelAllTrucTiep_biChan() {
        assertThatThrownBy(() -> orderService.cancelAll()).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @WithMockUser(username = "alice", authorities = {"ROLE_TRADER", "SCOPE_orders.write"})
    void selfInvocation_boQuaPreAuthorize_traderHuyDuocTatCa() {
        Order mine = orderService.place("VNM", 100);
        System.out.println("[KẾT QUẢ] bean thật là proxy: " + orderService.getClass().getName()
                + " (isAopProxy=" + AopUtils.isAopProxy(orderService) + ")");

        // emergencyCancelAll() không có annotation -> proxy cho qua; bên trong gọi this.cancelAll() -> KHÔNG qua proxy
        int cancelled = orderService.emergencyCancelAll();

        System.out.println("[KẾT QUẢ] TRADER (không phải ADMIN) vừa hủy " + cancelled
                + " lệnh qua self-invocation -> @PreAuthorize(\"hasRole('ADMIN')\") bị bỏ qua!");
        assertThat(cancelled).isGreaterThanOrEqualTo(1);
        assertThat(orderService.findById(mine.id()).status()).isEqualTo("CANCELLED");
    }
}
