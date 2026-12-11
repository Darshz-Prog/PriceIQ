package com.PriceIQ.PriceIQ.repository;

import com.PriceIQ.PriceIQ.entity.PriceHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

public interface PriceHistoryRepository extends JpaRepository<PriceHistory, Long> {

    List<PriceHistory> findByProductIdOrderByCreatedAtDesc(Long productId);

    List<PriceHistory> findByProductIdAndCreatedAtAfterOrderByCreatedAtAsc(Long productId, LocalDateTime since);

    List<PriceHistory> findByProductIdInAndCreatedAtAfterOrderByCreatedAtAsc(Collection<Long> productIds, LocalDateTime since);
}
