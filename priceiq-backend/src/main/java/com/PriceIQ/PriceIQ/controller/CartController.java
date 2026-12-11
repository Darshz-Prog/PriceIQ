package com.PriceIQ.PriceIQ.controller;

import com.PriceIQ.PriceIQ.dto.request.CartRequest;
import com.PriceIQ.PriceIQ.dto.response.CartResponse;
import com.PriceIQ.PriceIQ.service.CartService;
import com.PriceIQ.PriceIQ.util.UserContextHelper;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/cart")
@RequiredArgsConstructor
public class CartController {

    private final CartService cartService;
    private final UserContextHelper userContextHelper;

    @GetMapping
    public ResponseEntity<CartResponse> getCart() {
        Long userId = userContextHelper.getRequiredCurrentUserId();
        return ResponseEntity.ok(cartService.getCartByUserId(userId));
    }

    @PostMapping("/add")
    public ResponseEntity<CartResponse> addToCart(
            @Valid @RequestBody CartRequest request
    ) {
        Long userId = userContextHelper.getRequiredCurrentUserId();
        return ResponseEntity.ok(cartService.addToCart(userId, request));
    }

    @DeleteMapping("/remove/{cartItemId}")
    public ResponseEntity<CartResponse> removeFromCart(
            @PathVariable Long cartItemId
    ) {
        Long userId = userContextHelper.getRequiredCurrentUserId();
        return ResponseEntity.ok(cartService.removeFromCart(userId, cartItemId));
    }

    @PutMapping("/update-quantity/{cartItemId}")
    public ResponseEntity<CartResponse> updateQuantity(
            @PathVariable Long cartItemId,
            @RequestParam Integer quantity
    ) {
        Long userId = userContextHelper.getRequiredCurrentUserId();
        return ResponseEntity.ok(cartService.updateQuantity(userId, cartItemId, quantity));
    }

    @DeleteMapping("/clear")
    public ResponseEntity<Void> clearCart() {
        Long userId = userContextHelper.getRequiredCurrentUserId();
        cartService.clearCart(userId);
        return ResponseEntity.noContent().build();
    }
}