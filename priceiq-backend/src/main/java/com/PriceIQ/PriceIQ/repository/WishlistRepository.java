package com.PriceIQ.PriceIQ.repository;

import com.PriceIQ.PriceIQ.entity.Wishlist;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface WishlistRepository extends JpaRepository<Wishlist, Long> {

    List<Wishlist> findByUserId(Long userId);

    Optional<Wishlist> findByUserIdAndProductId(Long userId, Long productId);

    boolean existsByUserIdAndProductId(Long userId, Long productId);

    void deleteByUserIdAndProductId(Long userId, Long productId);

    @Query("SELECT DISTINCT w.user.id FROM Wishlist w WHERE w.product.id = :productId")
    List<Long> findDistinctUserIdsByProductId(@Param("productId") Long productId);
}