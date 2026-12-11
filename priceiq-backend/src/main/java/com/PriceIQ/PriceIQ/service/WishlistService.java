package com.PriceIQ.PriceIQ.service;

import com.PriceIQ.PriceIQ.dto.request.WishlistRequest;
import com.PriceIQ.PriceIQ.dto.response.WishlistResponse;

import java.util.List;

public interface WishlistService {

    List<WishlistResponse> getWishlistByUserId(Long userId);

    WishlistResponse addToWishlist(Long userId, WishlistRequest request);

    WishlistResponse removeFromWishlist(Long userId, Long productId);
}