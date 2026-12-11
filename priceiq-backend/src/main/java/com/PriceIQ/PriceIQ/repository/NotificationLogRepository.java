package com.PriceIQ.PriceIQ.repository;

import com.PriceIQ.PriceIQ.entity.NotificationLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NotificationLogRepository extends JpaRepository<NotificationLog, Long> {

    boolean existsByIdempotencyKey(String idempotencyKey);

    List<NotificationLog> findByUserIdAndProductId(Long userId, Long productId);

    List<NotificationLog> findByProductIdAndNotificationType(Long productId, String notificationType);
}
