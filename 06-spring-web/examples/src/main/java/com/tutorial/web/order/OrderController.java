package com.tutorial.web.order;

import com.tutorial.web.pipeline.ExecutionTrace;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;

/**
 * REST controller đặt lệnh. Xem 01-spring-mvc-rest-api.md, Phần 3 (controller, binding) và Phần 4
 * (ResponseEntity, status code).
 *
 * <p>Bảng status code của API này:
 * <ul>
 *   <li>{@code POST /api/v1/orders} -> 201 Created + header Location; body sai -> 400 (ProblemDetail);
 *       cùng Idempotency-Key -> 201 với cùng lệnh + {@code Idempotent-Replayed: true}; key dùng lại với body khác -> 422.</li>
 *   <li>{@code GET /api/v1/orders/{id}} -> 200, không có -> 404.</li>
 *   <li>{@code POST /api/v1/orders/{id}/cancellation} -> 200, lệnh không còn NEW -> 409.</li>
 *   <li>{@code GET /api/v1/orders?symbol=&status=&page=&size=&sort=} -> 200 với PageResponse; sort sai -> 400.</li>
 * </ul>
 *
 * <p>Content negotiation (Phần 1.5): không khai báo {@code produces}; Spring chọn converter theo header
 * {@code Accept}. Có jackson-dataformat-xml nên {@code Accept: application/xml} trả XML,
 * {@code Accept: text/csv} trả 406 Not Acceptable.
 *
 * <p>Thử chọc ngoáy:
 * <ul>
 *   <li>Bỏ {@code @Valid} ở {@link #place}: gửi quantity = 150 vẫn được 201 - validation không tự chạy.</li>
 *   <li>Đổi {@code ResponseEntity.created(location)} thành {@code ResponseEntity.ok(...)}: test
 *       {@code OrderApiTest.place_tra201VaLocation} đỏ - client mất cách biết URL của resource mới.</li>
 *   <li>Đổi tham số {@code @PathVariable long id} thành {@code @PathVariable long orderId}: lỗi 500
 *       "Missing URI template variable" vì tên không khớp {@code {id}} (cần cờ -parameters, Boot bật sẵn).</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final OrderService service;

    public OrderController(OrderService service) { // constructor injection, không cần @Autowired
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<Order> place(@Valid @RequestBody PlaceOrderRequest req,
                                       @RequestHeader(name = "Idempotency-Key", required = false) String idemKey) {
        ExecutionTrace.add("CONTROLLER place");
        OrderService.PlaceResult result = service.place(req, idemKey);
        // Location = URL của request hiện tại + "/{id}" -> http://host/api/v1/orders/42
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(result.order().id()).toUri();
        return ResponseEntity.created(location)
                .header("Idempotent-Replayed", String.valueOf(result.replayed()))
                .body(result.order());
    }

    @GetMapping("/{id}")
    public Order get(@PathVariable long id) { // trả object trực tiếp = 200 OK; lỗi thì ném exception
        ExecutionTrace.add("CONTROLLER get");
        return service.find(id);
    }

    @PostMapping("/{id}/cancellation") // hành động không thuộc CRUD -> sub-resource (Phần 7.1)
    public Order cancel(@PathVariable long id) {
        return service.cancel(id);
    }

    @GetMapping
    public PageResponse<Order> search(@RequestParam(required = false) String symbol,
                                      @RequestParam(required = false) Order.Status status, // "NEW" -> enum tự convert
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size,
                                      @RequestParam(defaultValue = "createdAt,desc") String sort) {
        ExecutionTrace.add("CONTROLLER search");
        return service.search(symbol, status, page, size, sort);
    }

    /** Ví dụ ném lỗi không lường trước -> fallback handler trả 500 chung chung, không lộ stack trace. */
    @GetMapping("/boom")
    public ResponseEntity<Void> boom() {
        throw new IllegalStateException("secret internal detail: DB password=...");
    }

    /** 202 Accepted: đã nhận yêu cầu, sẽ xử lý bất đồng bộ (vd gửi lệnh lên sàn) - Phần 4.2. */
    @PostMapping("/{id}/fill-request")
    public ResponseEntity<Void> requestFill(@PathVariable long id) {
        service.find(id);
        return ResponseEntity.status(HttpStatus.ACCEPTED).build();
    }
}
