package com.PriceIQ.PriceIQ.controller;

import com.PriceIQ.PriceIQ.dto.request.WishlistRequest;
import com.PriceIQ.PriceIQ.dto.response.WishlistResponse;
import com.PriceIQ.PriceIQ.service.WishlistService;
import com.PriceIQ.PriceIQ.util.UserContextHelper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/wishlist")
@RequiredArgsConstructor
public class WishlistController {

    private final WishlistService wishlistService;
    private final UserContextHelper userContextHelper;

    @GetMapping
    public ResponseEntity<List<WishlistResponse>> getWishlist() {
        Long userId = userContextHelper.getRequiredCurrentUserId();
        return ResponseEntity.ok(wishlistService.getWishlistByUserId(userId));
    }

    @PostMapping("/add")
    public ResponseEntity<WishlistResponse> addToWishlist(
            @Valid @RequestBody WishlistRequest request
    ) {
        Long userId = userContextHelper.getRequiredCurrentUserId();
        return ResponseEntity.ok(wishlistService.addToWishlist(userId, request));
    }

    @DeleteMapping("/remove/{productId}")
    public ResponseEntity<WishlistResponse> removeFromWishlist(
            @PathVariable Long productId
    ) {
        Long userId = userContextHelper.getRequiredCurrentUserId();
        return ResponseEntity.ok(
                wishlistService.removeFromWishlist(userId, productId)
        );
    }
}