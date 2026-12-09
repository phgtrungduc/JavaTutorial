package com.tutorial.security.order;

import org.springframework.security.access.prepost.PostAuthorize;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Method security: kiểm quyền ngay trên method nghiệp vụ, dù được gọi từ REST, Kafka listener hay job.
 * Xem 01-spring-security-jwt-oauth2.md, Phần 3 (SecurityContextHolder) và Phần 5.4 (method security).
 *
 * <p>Ba mức phân quyền trong file này:
 * <ul>
 *   <li>Theo authority/scope: {@link #place}, {@link #listMine}.</li>
 *   <li>Theo role: {@link #cancelAll} chỉ ADMIN.</li>
 *   <li>Theo DỮ LIỆU (ownership, chống IDOR): {@link #findById} - trader A không xem được lệnh của trader B dù cùng role.</li>
 * </ul>
 *
 * <p>Method security chạy bằng AOP proxy => cùng điểm yếu với @Transactional: gọi nội bộ (self-invocation)
 * KHÔNG bị kiểm tra. {@link #emergencyCancelAll} cố tình minh họa lỗ hổng này.
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Xóa {@code @PostAuthorize} trên findById: test {@code idor_traderKhacXemLenh_bi403} đỏ - bob đọc được lệnh của alice.</li>
 *   <li>Bỏ {@code @EnableMethodSecurity} trong SecurityConfig: mọi annotation ở đây thành "trang trí", không còn tác dụng.</li>
 *   <li>Sửa {@link #emergencyCancelAll} cho đúng: đặt {@code @PreAuthorize("hasRole('ADMIN')")} lên chính nó
 *       (hoặc tách cancelAll sang bean khác) - test self-invocation sẽ đỏ vì giờ trader bị chặn.</li>
 * </ul>
 */
@Service
public class OrderService {

    private final Map<Long, Order> orders = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();

    @PreAuthorize("hasAuthority('SCOPE_orders.write')") // URL đã chặn, đây là lớp thứ hai (defense in depth)
    public Order place(String symbol, int quantity) {
        String owner = currentUser(); // lấy "ai đang gọi" từ SecurityContextHolder (ThreadLocal)
        Order o = new Order(ids.incrementAndGet(), owner, symbol, quantity, "NEW");
        orders.put(o.id(), o);
        return o;
    }

    /** Kiểm tra SAU khi load: chỉ chủ lệnh hoặc ADMIN được xem. Sai -> AccessDeniedException -> 403. */
    @PostAuthorize("returnObject.owner == authentication.name or hasRole('ADMIN')")
    public Order findById(long id) {
        Order o = orders.get(id);
        if (o == null) throw new NoSuchElementException("order " + id);
        return o;
    }

    @PreAuthorize("hasAuthority('SCOPE_orders.read')")
    public List<Order> listMine() {
        String me = currentUser();
        return orders.values().stream().filter(o -> o.owner().equals(me)).toList();
    }

    @PreAuthorize("hasRole('ADMIN')")
    public int cancelAll() {
        orders.replaceAll((id, o) -> new Order(o.id(), o.owner(), o.symbol(), o.quantity(), "CANCELLED"));
        return orders.size();
    }

    /**
     * LỖ HỔNG CỐ Ý: không có annotation, gọi this.cancelAll() -> đi thẳng vào object thật, không qua proxy,
     * nên @PreAuthorize của cancelAll KHÔNG được đánh giá. Ai có quyền gọi method này là hủy được mọi lệnh.
     */
    public int emergencyCancelAll() {
        return cancelAll(); // self-invocation
    }

    private static String currentUser() {
        return SecurityContextHolder.getContext().getAuthentication().getName();
    }
}
