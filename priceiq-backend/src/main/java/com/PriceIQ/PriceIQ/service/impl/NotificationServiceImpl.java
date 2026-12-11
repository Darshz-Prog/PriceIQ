package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
@Slf4j
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    private static final String INSERT_NOTIFICATION_SQL = """
            INSERT INTO notification_logs (idempotency_key, user_id, product_id, notification_type, message)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (idempotency_key) DO NOTHING
            """;

    private final JdbcTemplate jdbcTemplate;

    @Override
    @Transactional
    public void sendOrderConfirmation(Long userId, Long orderId) {
        String key = "ORDER_CONFIRMATION:" + userId + ":" + orderId;
        String msg = "Order " + orderId + " confirmed";
        int inserted = jdbcTemplate.update(INSERT_NOTIFICATION_SQL, key, userId, null, "ORDER_CONFIRMATION", msg);
        if (inserted > 0) {
            log.info("Sent order confirmation to user {} for order {}", userId, orderId);
        }
    }

    @Override
    @Transactional
    public void sendPaymentSuccess(Long userId, Long paymentId) {
        String key = "PAYMENT_SUCCESS:" + userId + ":" + paymentId;
        String msg = "Payment " + paymentId + " succeeded";
        int inserted = jdbcTemplate.update(INSERT_NOTIFICATION_SQL, key, userId, null, "PAYMENT_SUCCESS", msg);
        if (inserted > 0) {
            log.info("Sent payment success notification to user {} for payment {}", userId, paymentId);
        }
    }

    @Override
    @Transactional
    public void sendPriceDropAlert(Long userId, Long productId) {
        sendPriceDropAlertIdempotent(userId, productId, "MANUAL", null, null);
    }

    @Override
    @Transactional
    public boolean sendPriceDropAlertIdempotent(
            Long userId,
            Long productId,
            String eventId,
            BigDecimal oldPrice,
            BigDecimal newPrice) {
        String key = "PRICE_DROP:" + eventId + ":" + userId + ":" + productId;
        String msg = (oldPrice != null && newPrice != null)
                ? "Price dropped for product " + productId + " from " + oldPrice + " to " + newPrice
                : "Price drop alert for product " + productId;
        int inserted = jdbcTemplate.update(INSERT_NOTIFICATION_SQL, key, userId, productId, "PRICE_DROP", msg);
        if (inserted > 0) {
            log.info("Sent price drop alert to user {} for product {} (eventId={})", userId, productId, eventId);
            return true;
        }
        return false;
    }

    @Override
    @Transactional
    public void sendWishlistBackInStock(Long userId, Long productId) {
        log.info("Sending back in stock notification to user {} for product {}", userId, productId);
    }
}
