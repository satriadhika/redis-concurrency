package com.example.redisconcurrency.controller;

import java.security.Principal;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.redisconcurrency.dto.OrderRequest;
import com.example.redisconcurrency.dto.OrderResponse;
import com.example.redisconcurrency.idempotency.IdempotencyService;
import com.example.redisconcurrency.service.OrderService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    public static final String REPLAY_HEADER = "X-Idempotent-Replay";

    private final OrderService orderService;
    private final IdempotencyService idempotencyService;

    public OrderController(OrderService orderService, IdempotencyService idempotencyService) {
        this.orderService = orderService;
        this.idempotencyService = idempotencyService;
    }

    /**
     * Places an order. Clients must send an {@code Idempotency-Key} header;
     * retrying with the same key returns the original response instead of
     * creating a duplicate order.
     */
    @PostMapping
    public ResponseEntity<OrderResponse> placeOrder(
            @RequestHeader(IDEMPOTENCY_KEY_HEADER) String idempotencyKey,
            @Valid @RequestBody OrderRequest request,
            Principal principal) {

        var result = idempotencyService.execute(
                principal.getName(),
                idempotencyKey,
                OrderResponse.class,
                () -> orderService.placeOrder(principal.getName(), request));

        return ResponseEntity
                .status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .header(REPLAY_HEADER, String.valueOf(result.replayed()))
                .body(result.response());
    }
}
