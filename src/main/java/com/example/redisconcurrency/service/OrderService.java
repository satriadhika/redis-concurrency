package com.example.redisconcurrency.service;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.example.redisconcurrency.dto.OrderRequest;
import com.example.redisconcurrency.dto.OrderResponse;
import com.example.redisconcurrency.lock.RedisDistributedLock;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private static final String ORDER_KEY = "order:%s";

    private final StockService stockService;
    private final RedisDistributedLock distributedLock;
    private final StringRedisTemplate redisTemplate;

    public OrderService(StockService stockService,
                        RedisDistributedLock distributedLock,
                        StringRedisTemplate redisTemplate) {
        this.stockService = stockService;
        this.distributedLock = distributedLock;
        this.redisTemplate = redisTemplate;
    }

    /**
     * Places an order under a per-product distributed lock.
     *
     * <p>The stock deduction itself is already atomic (Lua script in
     * {@link StockService}), so the lock here protects the wider critical
     * section: deduct stock + persist the order as one unit, and serialize
     * order placement across application instances.
     */
    public OrderResponse placeOrder(String username, OrderRequest request) {
        return distributedLock.executeWithLock("product:" + request.productId(), () -> {
            long remaining = stockService.deduct(request.productId(), request.quantity());

            String orderId = UUID.randomUUID().toString();
            Instant createdAt = Instant.now();
            redisTemplate.opsForHash().putAll(ORDER_KEY.formatted(orderId), Map.of(
                    "orderId", orderId,
                    "productId", request.productId(),
                    "quantity", String.valueOf(request.quantity()),
                    "orderedBy", username,
                    "createdAt", createdAt.toString()));

            log.info("Order {} placed by {}: {} x{} (remaining stock: {})",
                    orderId, username, request.productId(), request.quantity(), remaining);
            return new OrderResponse(orderId, request.productId(), request.quantity(),
                    remaining, username, createdAt);
        });
    }
}
