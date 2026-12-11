package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.config.RedisConfig;
import com.PriceIQ.PriceIQ.service.RedisCacheService;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@Slf4j
@Service
public class RedisCacheServiceImpl implements RedisCacheService {

    private final RedisTemplate<String, String> redisTemplate;
    private final ObjectMapper objectMapper = RedisConfig.cacheObjectMapper();
    private final MeterRegistry meterRegistry;

    @Value("${app.cache.enabled:true}")
    private boolean cacheEnabled = true;

    @Autowired
    public RedisCacheServiceImpl(
            RedisTemplate<String, String> redisTemplate,
            @Autowired(required = false) MeterRegistry meterRegistry) {
        this.redisTemplate = redisTemplate;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public void save(String key, Object value, Duration ttl) {
        if (!cacheEnabled || value == null || ttl == null || ttl.isZero() || ttl.isNegative()) {
            return;
        }
        try {
            String json = objectMapper.writeValueAsString(value);
            redisTemplate.opsForValue().set(key, json, ttl);
        } catch (Exception ex) {
            log.debug("Redis save failed for key={}: {}", key, ex.getMessage());
        }
    }

    @Override
    public void saveWithJitter(String key, Object value, Duration baseTtl, double jitterRatio) {
        Duration jittered = computeJitteredTtl(baseTtl, jitterRatio);
        save(key, value, jittered);
    }

    @Override
    public <T> Optional<T> get(String cacheName, String key, Class<T> type) {
        if (!cacheEnabled) {
            return Optional.empty();
        }
        try {
            String json = redisTemplate.opsForValue().get(key);
            if (json == null) {
                recordMetric(cacheName, "miss");
                return Optional.empty();
            }
            T parsed = objectMapper.readValue(json, type);
            recordMetric(cacheName, "hit");
            return Optional.ofNullable(parsed);
        } catch (Exception ex) {
            recordMetric(cacheName, "error");
            log.debug("Redis get failed for key={}, falling back to DB: {}", key, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public <T> Optional<List<T>> getList(String cacheName, String key, Class<T> elementType) {
        if (!cacheEnabled) {
            return Optional.empty();
        }
        try {
            String json = redisTemplate.opsForValue().get(key);
            if (json == null) {
                recordMetric(cacheName, "miss");
                return Optional.empty();
            }
            JavaType listType = objectMapper.getTypeFactory().constructCollectionType(List.class, elementType);
            List<T> parsed = objectMapper.readValue(json, listType);
            recordMetric(cacheName, "hit");
            return Optional.ofNullable(parsed);
        } catch (Exception ex) {
            recordMetric(cacheName, "error");
            log.debug("Redis getList failed for key={}, falling back to DB: {}", key, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void delete(String key) {
        if (!cacheEnabled) {
            return;
        }
        try {
            redisTemplate.delete(key);
            if (meterRegistry != null) {
                meterRegistry.counter("priceiq.cache.invalidations", "type", "key").increment();
            }
        } catch (Exception ex) {
            log.debug("Redis delete failed for key={}: {}", key, ex.getMessage());
        }
    }

    @Override
    public void deleteAll(java.util.Collection<String> keys) {
        if (!cacheEnabled || keys == null || keys.isEmpty()) {
            return;
        }
        try {
            redisTemplate.delete(keys);
            if (meterRegistry != null) {
                meterRegistry.counter("priceiq.cache.invalidations", "type", "batch").increment(keys.size());
            }
        } catch (Exception ex) {
            log.debug("Redis deleteAll failed: {}", ex.getMessage());
        }
    }

    @Override
    public void deleteByPrefix(String prefix) {
        if (!cacheEnabled) {
            return;
        }
        try {
            Set<String> keys = redisTemplate.keys(prefix + "*");
            if (keys != null && !keys.isEmpty()) {
                redisTemplate.delete(keys);
                if (meterRegistry != null) {
                    meterRegistry.counter("priceiq.cache.invalidations", "type", "prefix").increment(keys.size());
                }
            }
        } catch (Exception ex) {
            log.debug("Redis deleteByPrefix failed for prefix={}: {}", prefix, ex.getMessage());
        }
    }

    @Override
    public boolean exists(String key) {
        try {
            Boolean exists = redisTemplate.hasKey(key);
            return Boolean.TRUE.equals(exists);
        } catch (Exception ex) {
            return false;
        }
    }

    public static Duration computeJitteredTtl(Duration baseTtl, double jitterRatio) {
        if (baseTtl == null || baseTtl.isZero() || baseTtl.isNegative()) {
            return Duration.ofSeconds(60);
        }
        double clampedRatio = Math.max(0.0, Math.min(0.5, jitterRatio));
        if (clampedRatio == 0.0) {
            return baseTtl;
        }
        long baseMs = baseTtl.toMillis();
        double factor = 1.0 + ThreadLocalRandom.current().nextDouble(-clampedRatio, clampedRatio);
        long jitteredMs = Math.max(1000L, Math.round(baseMs * factor));
        return Duration.ofMillis(jitteredMs);
    }

    private void recordMetric(String cacheName, String outcome) {
        if (meterRegistry != null) {
            meterRegistry.counter("priceiq.cache.requests", "cache", cacheName, "outcome", outcome).increment();
        }
    }
}
