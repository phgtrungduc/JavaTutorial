package com.tutorial.testing.web;

import com.tutorial.testing.order.OrderNotFoundException;
import com.tutorial.testing.order.OrderService;
import com.tutorial.testing.order.TradeOrder;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<OrderResponse> place(@Valid @RequestBody PlaceOrderRequest request) {
        TradeOrder saved = orderService.placeOrder(request.toCommand());
        return ResponseEntity.created(URI.create("/api/orders/" + saved.getId())).body(OrderResponse.from(saved));
    }

    @GetMapping("/{id}")
    public OrderResponse get(@PathVariable long id) {
        return orderService.findById(id).map(OrderResponse::from).orElseThrow(() -> new OrderNotFoundException(id));
    }
}
