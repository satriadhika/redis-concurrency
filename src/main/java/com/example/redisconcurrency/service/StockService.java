package com.example.redisconcurrency.service;

import java.util.List;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import com.example.redisconcurrency.exception.InsufficientStockException;
import com.example.redisconcurrency.exception.ProductNotFoundException;

/**
 * Stock management with race-free deduction.
 *
 * <p>The check-then-decrement is a single Lua script, so it executes
 * atomically inside Redis: two concurrent buyers can never both pass the
 * stock check and oversell the product.
 */
@Service
public class StockService {

    private static final String STOCK_KEY = "product:%s:stock";

    private static final long PRODUCT_MISSING = -1;
    private static final long NOT_ENOUGH_STOCK = -2;

    private static final DefaultRedisScript<Long> DEDUCT_SCRIPT = new DefaultRedisScript<>("""
            local stock = redis.call('GET', KEYS[1])
            if stock == false then
                return -1
            end
            local quantity = tonumber(ARGV[1])
            if tonumber(stock) < quantity then
                return -2
            end
            return redis.call('DECRBY', KEYS[1], quantity)
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    public StockService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * Atomically deducts {@code quantity} from the product stock.
     *
     * @return the remaining stock after deduction
     */
    public long deduct(String productId, long quantity) {
        Long result = redisTemplate.execute(DEDUCT_SCRIPT, List.of(stockKey(productId)), String.valueOf(quantity));
        if (result == null || result == PRODUCT_MISSING) {
            throw new ProductNotFoundException("Product '%s' does not exist".formatted(productId));
        }
        if (result == NOT_ENOUGH_STOCK) {
            throw new InsufficientStockException(
                    "Not enough stock for product '%s' (requested %d)".formatted(productId, quantity));
        }
        return result;
    }

    public void setStock(String productId, long quantity) {
        redisTemplate.opsForValue().set(stockKey(productId), String.valueOf(quantity));
    }

    public long getStock(String productId) {
        String value = redisTemplate.opsForValue().get(stockKey(productId));
        if (value == null) {
            throw new ProductNotFoundException("Product '%s' does not exist".formatted(productId));
        }
        return Long.parseLong(value);
    }

    private String stockKey(String productId) {
        return STOCK_KEY.formatted(productId);
    }
}
