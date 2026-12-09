package com.tutorial.security.api;

import com.tutorial.security.order.OrderService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Các endpoint phụ để quan sát phân quyền:
 * <ul>
 *   <li>{@code GET /api/market/prices}: công khai (permitAll), không cần token.</li>
 *   <li>{@code GET /api/me}: in ra Authentication hiện tại - xem token được map thành những authority nào
 *       (SCOPE_xxx từ claim scope, ROLE_xxx từ claim roles). Rất hữu ích khi gỡ lỗi 403 "khó hiểu".</li>
 *   <li>{@code GET /api/admin/stats}, {@code POST /api/admin/cancel-all}: chỉ ADMIN (quy tắc URL).</li>
 * </ul>
 */
@RestController
public class DemoEndpoints {

    private final OrderService orderService;

    public DemoEndpoints(OrderService orderService) {
        this.orderService = orderService;
    }

    @GetMapping("/api/market/prices")
    public Map<String, Integer> prices() {
        return Map.of("FPT", 120_000, "VNM", 65_000, "HPG", 28_000);
    }

    @GetMapping("/api/me")
    public Map<String, Object> me(Authentication auth) { // Spring inject Authentication của request hiện tại
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", auth.getName());
        body.put("type", auth.getClass().getSimpleName()); // JwtAuthenticationToken khi đi bằng Bearer token
        body.put("authorities", auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).sorted().toList());
        if (auth instanceof JwtAuthenticationToken jwt) {
            body.put("claims", jwt.getToken().getClaims());
        }
        return body;
    }

    @GetMapping("/api/admin/stats")
    public Map<String, Object> stats() {
        return Map.of("activeUsers", 3, "ordersToday", 1234);
    }

    @PostMapping("/api/admin/cancel-all")
    public Map<String, Integer> cancelAll() {
        return Map.of("cancelled", orderService.cancelAll());
    }
}
