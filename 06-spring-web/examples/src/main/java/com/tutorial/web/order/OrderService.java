package com.tutorial.web.order;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Nghiệp vụ lệnh, lưu in-memory cho gọn (module 07-data-access mới bàn về DB).
 *
 * <p>Điểm chính: idempotency (01-spring-mvc-rest-api.md, Phần 7.3) và pagination có whitelist sort
 * (Phần 7.5, 7.6).
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Trong {@link #place}, thay {@code computeIfAbsent} bằng "get rồi put" hai bước: dưới tải song song,
 *       hai request cùng key có thể cùng thấy "chưa có" và tạo 2 lệnh. computeIfAbsent của
 *       ConcurrentHashMap là nguyên tử theo key - giống vai trò unique constraint ở DB.</li>
 *   <li>Bỏ whitelist {@link #SORTABLE} rồi gọi {@code ?sort=foo,asc}: không còn 400 rõ ràng mà rơi vào
 *       nhánh sort mặc định một cách âm thầm - với SQL động thì còn nguy cơ injection.</li>
 * </ul>
 */
@Service
public class OrderService {

    /** Bản ghi idempotency: nhớ request gốc để phát hiện "cùng key, khác body". */
    private record IdempotencyRecord(PlaceOrderRequest request, long orderId) {}

    /** Kết quả đặt lệnh: replayed = true nghĩa là trả lại kết quả cũ, không tạo lệnh mới. */
    public record PlaceResult(Order order, boolean replayed) {}

    private static final Set<String> SORTABLE = Set.of("createdAt", "price", "quantity");
    private static final int MAX_PAGE_SIZE = 100;

    private final Map<Long, Order> orders = new ConcurrentHashMap<>();
    private final Map<String, IdempotencyRecord> idempotency = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();

    public PlaceResult place(PlaceOrderRequest req, String idempotencyKey) {
        if (idempotencyKey == null) {
            return new PlaceResult(create(req), false); // không có key: POST không idempotent, retry = lệnh trùng
        }
        AtomicBoolean createdNow = new AtomicBoolean(false);
        // Nguyên tử theo key: request song song cùng key chỉ một cái chạy lambda (tạo lệnh).
        IdempotencyRecord rec = idempotency.computeIfAbsent(idempotencyKey, k -> {
            createdNow.set(true);
            return new IdempotencyRecord(req, create(req).id());
        });
        // Lưu ý: so sánh record -> BigDecimal.equals so cả scale (25000 khác 25000.00). Retry thật gửi lại
        // đúng byte cũ nên không sao; production thường so hash của body đã chuẩn hóa.
        if (!createdNow.get() && !rec.request().equals(req)) {
            throw new IdempotencyKeyReusedException(idempotencyKey);
        }
        return new PlaceResult(orders.get(rec.orderId()), !createdNow.get());
    }

    public Order find(long id) {
        Order o = orders.get(id);
        if (o == null) throw new OrderNotFoundException(id);
        return o;
    }

    public Order cancel(long id) {
        // compute: kiểm tra trạng thái + đổi trạng thái trong một bước nguyên tử
        return orders.compute(id, (k, current) -> {
            if (current == null) throw new OrderNotFoundException(id);
            if (current.status() != Order.Status.NEW) {
                throw new OrderStateException("Order " + id + " is " + current.status() + ", cannot cancel");
            }
            return current.withStatus(Order.Status.CANCELLED);
        });
    }

    public PageResponse<Order> search(String symbol, Order.Status status, int page, int size, String sort) {
        if (page < 0 || size < 1) {
            // ResponseStatusException implement ErrorResponse -> ResponseEntityExceptionHandler tự trả ProblemDetail
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be >= 0 and size >= 1");
        }
        int safeSize = Math.min(size, MAX_PAGE_SIZE); // chặn client đòi 1 triệu dòng
        List<Order> filtered = orders.values().stream()
                .filter(o -> symbol == null || o.symbol().equals(symbol))
                .filter(o -> status == null || o.status() == status)
                .sorted(comparator(sort))
                .toList();
        return PageResponse.of(filtered, page, safeSize);
    }

    /** sort dạng "field,asc|desc"; field phải nằm trong whitelist. */
    private Comparator<Order> comparator(String sort) {
        String[] parts = sort.split(",");
        String field = parts[0];
        if (!SORTABLE.contains(field)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "sort field '" + field + "' not allowed, use one of " + SORTABLE);
        }
        Comparator<Order> c = switch (field) {
            case "price" -> Comparator.comparing(Order::price);
            case "quantity" -> Comparator.comparingInt(Order::quantity);
            default -> Comparator.comparing(Order::createdAt);
        };
        c = c.thenComparingLong(Order::id); // tie-breaker để thứ tự ổn định giữa các trang
        boolean desc = parts.length > 1 && parts[1].equalsIgnoreCase("desc");
        return desc ? c.reversed() : c;
    }

    private Order create(PlaceOrderRequest req) {
        long id = ids.incrementAndGet();
        Order o = new Order(id, req.symbol(), req.side(), req.quantity(), req.price(), Order.Status.NEW, Instant.now());
        orders.put(id, o);
        return o;
    }
}
