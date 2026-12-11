package com.PriceIQ.PriceIQ.service;

import com.PriceIQ.PriceIQ.config.CacheProperties;
import com.PriceIQ.PriceIQ.dto.response.ProductResponse;
import com.PriceIQ.PriceIQ.entity.Product;
import com.PriceIQ.PriceIQ.repository.ProductRepository;
import com.PriceIQ.PriceIQ.service.impl.ProductServiceImpl;
import com.PriceIQ.PriceIQ.service.impl.RedisCacheServiceImpl;
import com.PriceIQ.PriceIQ.util.UserContextHelper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RedisCacheServiceTest {

    @Test
    void jitteredTtlStaysWithinConfiguredBounds() {
        Duration base = Duration.ofSeconds(300);
        for (int i = 0; i < 100; i++) {
            Duration jittered = RedisCacheServiceImpl.computeJitteredTtl(base, 0.20);
            assertTrue(jittered.toMillis() >= 240_000L && jittered.toMillis() <= 360_000L,
                    "Jittered TTL out of bounds: " + jittered.toMillis());
        }
    }

    @Test
    void productServiceFallsBackToDatabaseWhenRedisIsUnavailable() {
        @SuppressWarnings("unchecked")
        RedisTemplate<String, String> redisTemplate = mock(RedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenThrow(new RedisConnectionFailureException("Redis down"));

        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        RedisCacheServiceImpl cacheService = new RedisCacheServiceImpl(redisTemplate, registry);

        ProductRepository productRepository = mock(ProductRepository.class);
        EventService eventService = mock(EventService.class);
        UserContextHelper userContextHelper = mock(UserContextHelper.class);
        when(userContextHelper.getCurrentUserId()).thenReturn(Optional.empty());

        Product product = Product.builder()
                .id(10L)
                .name("Fallback Product")
                .sku("SKU-FB-10")
                .brand("Brand")
                .category("Cat")
                .basePrice(new BigDecimal("100.00"))
                .currentPrice(new BigDecimal("95.00"))
                .stockQuantity(5)
                .active(true)
                .build();
        when(productRepository.findById(10L)).thenReturn(Optional.of(product));

        ProductServiceImpl productService = new ProductServiceImpl(productRepository, eventService, userContextHelper);
        ReflectionTestUtils.setField(productService, "redisCacheService", cacheService);
        ReflectionTestUtils.setField(productService, "cacheProperties", new CacheProperties());

        ProductResponse response = productService.getProductById(10L);
        assertEquals("Fallback Product", response.getName());
        assertEquals(1.0, registry.counter("priceiq.cache.requests", "cache", "product_detail", "outcome", "error").count());
    }
}
