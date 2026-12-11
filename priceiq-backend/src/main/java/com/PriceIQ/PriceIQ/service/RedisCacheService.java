package com.PriceIQ.PriceIQ.service;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface RedisCacheService {

    void save(String key, Object value, Duration ttl);

    void saveWithJitter(String key, Object value, Duration baseTtl, double jitterRatio);

    <T> Optional<T> get(String cacheName, String key, Class<T> type);

    <T> Optional<List<T>> getList(String cacheName, String key, Class<T> elementType);

    void delete(String key);

    default void deleteAll(Collection<String> keys) {
        if (keys != null) {
            keys.forEach(this::delete);
        }
    }

    void deleteByPrefix(String prefix);

    boolean exists(String key);
}
