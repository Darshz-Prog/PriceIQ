package com.PriceIQ.PriceIQ.service;

import com.PriceIQ.PriceIQ.dto.request.CartRequest;
import com.PriceIQ.PriceIQ.dto.response.CartResponse;

public interface CartService {

    CartResponse getCartByUserId(Long userId);

    CartResponse addToCart(Long userId, CartRequest request);

    CartResponse removeFromCart(Long userId, Long cartItemId);

    CartResponse updateQuantity(Long userId, Long cartItemId, Integer quantity);

    void clearCart(Long userId);
}