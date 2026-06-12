package com.example.redisconcurrency.controller;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.redisconcurrency.dto.StockRequest;
import com.example.redisconcurrency.service.StockService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/products")
public class ProductController {

    private final StockService stockService;

    public ProductController(StockService stockService) {
        this.stockService = stockService;
    }

    @GetMapping("/{productId}/stock")
    public Map<String, Object> getStock(@PathVariable String productId) {
        return Map.of("productId", productId, "stock", stockService.getStock(productId));
    }

    /** Admin only (enforced in SecurityConfig): seed or reset product stock. */
    @PutMapping("/{productId}/stock")
    public Map<String, Object> setStock(@PathVariable String productId,
                                        @Valid @RequestBody StockRequest request) {
        stockService.setStock(productId, request.quantity());
        return Map.of("productId", productId, "stock", request.quantity());
    }
}
