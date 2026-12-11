package com.PriceIQ.PriceIQ.service;

import java.math.BigDecimal;

public interface NotificationService {

    void sendOrderConfirmation(Long userId, Long orderId);

    void sendPaymentSuccess(Long userId, Long paymentId);

    void sendPriceDropAlert(Long userId, Long productId);

    boolean sendPriceDropAlertIdempotent(Long userId, Long productId, String eventId, BigDecimal oldPrice, BigDecimal newPrice);

    void sendWishlistBackInStock(Long userId, Long productId);
}
