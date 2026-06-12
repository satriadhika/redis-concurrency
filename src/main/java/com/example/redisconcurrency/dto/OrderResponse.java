package com.example.redisconcurrency.dto;

import java.time.Instant;

public record OrderResponse(
        String orderId,
        String productId,
        long quantity,
        long remainingStock,
        String orderedBy,
        Instant createdAt) {
}
