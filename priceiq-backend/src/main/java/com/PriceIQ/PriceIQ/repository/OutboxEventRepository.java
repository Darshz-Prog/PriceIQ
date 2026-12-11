package com.PriceIQ.PriceIQ.repository;

import com.PriceIQ.PriceIQ.entity.OutboxEvent;
import com.PriceIQ.PriceIQ.entity.OutboxStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    @Query(value = """
            SELECT * FROM outbox_events
            WHERE status = 'PENDING' AND next_retry_at <= :now
            ORDER BY id ASC
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<OutboxEvent> findPendingBatchForUpdate(@Param("now") LocalDateTime now, @Param("limit") int limit);

    long countByStatus(OutboxStatus status);

    boolean existsByEventId(String eventId);
}
