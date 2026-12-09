package com.tutorial.security.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;
import java.util.NoSuchElementException;

/**
 * Controller mỏng: phân quyền nằm ở SecurityConfig (URL) và OrderService (method). Controller không có
 * dòng kiểm quyền nào - đúng tinh thần tách mối quan tâm. Xem 01-spring-security-jwt-oauth2.md, Phần 5.
 *
 * <p>Lưu ý: AccessDeniedException từ @PreAuthorize/@PostAuthorize lan ra khỏi controller tới
 * ExceptionTranslationFilter -> 403. Nếu bạn có {@code @ExceptionHandler(Exception.class)} toàn cục, nó sẽ
 * "nuốt" exception này và biến 403 thành 500 (bẫy ở Phần 4.3).
 */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    public record PlaceOrder(@NotBlank String symbol, @Positive int quantity) {}

    private final OrderService service;

    public OrderController(OrderService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<Order> place(@Valid @RequestBody PlaceOrder req) {
        Order o = service.place(req.symbol(), req.quantity());
        return ResponseEntity.created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(o.id()).toUri()).body(o);
    }

    @GetMapping("/{id}")
    public Order get(@PathVariable long id) {
        return service.findById(id);
    }

    @GetMapping
    public List<Order> mine() {
        return service.listMine();
    }

    /** Handler cục bộ chỉ bắt đúng NoSuchElementException -> 404; KHÔNG bắt Exception chung để 403 còn đi qua. */
    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail notFound(NoSuchElementException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }
}
