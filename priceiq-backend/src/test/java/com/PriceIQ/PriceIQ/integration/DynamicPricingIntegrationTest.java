package com.PriceIQ.PriceIQ.integration;

import com.PriceIQ.PriceIQ.dto.request.ManualPriceUpdateRequest;
import com.PriceIQ.PriceIQ.dto.response.PriceHistoryResponse;
import com.PriceIQ.PriceIQ.entity.*;
import com.PriceIQ.PriceIQ.exception.InvalidRequestException;
import com.PriceIQ.PriceIQ.repository.*;
import com.PriceIQ.PriceIQ.service.PricingAlgorithmService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DynamicPricingIntegrationTest extends AbstractPostgresKafkaIntegrationTest {

    @Autowired private ProductRepository productRepository;
    @Autowired private ProductStatisticRepository productStatisticRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private WishlistRepository wishlistRepository;
    @Autowired private CartRepository cartRepository;
    @Autowired private CartItemRepository cartItemRepository;
    @Autowired private NotificationLogRepository notificationLogRepository;
    @Autowired private PricingAlgorithmService pricingAlgorithmService;
    @Autowired private PasswordEncoder passwordEncoder;

    @Test
    void dynamicPricingEnforcesBoundsRecordsHistoryAndSendsIdempotentPriceDropAlerts() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        Product product = productRepository.save(Product.builder()
                .name("Dynamic Watch " + suffix)
                .description("Smart watch")
                .sku("SKU-DYN-" + suffix)
                .brand("BrandZ")
                .category("Wearables")
                .basePrice(new BigDecimal("100.00"))
                .currentPrice(new BigDecimal("100.00"))
                .minPrice(new BigDecimal("80.00"))
                .maxPrice(new BigDecimal("130.00"))
                .stockQuantity(3)
                .active(true)
                .build());

        // High demand -> price increases within max daily change (15% => <= 115.00)
        productStatisticRepository.save(ProductStatistic.builder()
                .productId(product.getId())
                .viewCount(1000L)
                .cartCount(200L)
                .purchaseCount(80L)
                .build());

        PriceHistoryResponse upChange = pricingAlgorithmService.applyDynamicPricing(
                product.getId(), "High demand surge", 1.2);
        assertTrue(upChange.getNewPrice().compareTo(new BigDecimal("100.00")) > 0);
        assertTrue(upChange.getNewPrice().compareTo(new BigDecimal("115.00")) <= 0);

        // Manual price below floor rejected
        ManualPriceUpdateRequest badManual = new ManualPriceUpdateRequest();
        badManual.setNewPrice(new BigDecimal("70.00"));
        badManual.setReason("Too low");
        assertThrows(InvalidRequestException.class,
                () -> pricingAlgorithmService.updateManualPrice(product.getId(), badManual));

        // Add user1 to BOTH wishlist and active cart; user2 only to wishlist
        User user1 = userRepository.save(User.builder()
                .firstName("WishCart")
                .lastName("User1")
                .email("wc1_" + suffix + "@test.com")
                .password(passwordEncoder.encode("Pass123!"))
                .role(Role.USER)
                .enabled(true)
                .accountNonLocked(true)
                .build());
        User user2 = userRepository.save(User.builder()
                .firstName("Wish")
                .lastName("User2")
                .email("w2_" + suffix + "@test.com")
                .password(passwordEncoder.encode("Pass123!"))
                .role(Role.USER)
                .enabled(true)
                .accountNonLocked(true)
                .build());

        wishlistRepository.save(Wishlist.builder().user(user1).product(product).build());
        wishlistRepository.save(Wishlist.builder().user(user2).product(product).build());

        Cart cart1 = cartRepository.save(Cart.builder()
                .user(user1)
                .active(true)
                .totalAmount(upChange.getNewPrice())
                .build());
        cartItemRepository.save(CartItem.builder()
                .cart(cart1)
                .product(product)
                .quantity(1)
                .priceAtAddition(upChange.getNewPrice())
                .build());

        // Manual admin price drop -> preserved with audit reason & notifies deduplicated users
        ManualPriceUpdateRequest dropReq = new ManualPriceUpdateRequest();
        dropReq.setNewPrice(new BigDecimal("85.00"));
        dropReq.setReason("Seasonal clearance markdown");
        dropReq.setChangedBy("admin@priceiq.com");

        PriceHistoryResponse dropChange = pricingAlgorithmService.updateManualPrice(product.getId(), dropReq);
        assertEquals(new BigDecimal("85.00"), dropChange.getNewPrice());
        assertEquals("Seasonal clearance markdown", dropChange.getReason());
        assertEquals("admin@priceiq.com", dropChange.getChangedBy());

        List<PriceHistoryResponse> history = pricingAlgorithmService.getPriceHistory(product.getId());
        assertEquals(2, history.size());

        // Wait for outbox -> Kafka price-events -> PriceChangeConsumer -> notification_logs
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (System.nanoTime() < deadline) {
            if (notificationLogRepository.findByProductIdAndNotificationType(product.getId(), "PRICE_DROP").size() >= 2) {
                break;
            }
            Thread.sleep(200);
        }

        // user1 was in BOTH wishlist and cart, so must receive exactly 1 notification
        assertEquals(1, notificationLogRepository.findByUserIdAndProductId(user1.getId(), product.getId()).size());
        assertEquals(1, notificationLogRepository.findByUserIdAndProductId(user2.getId(), product.getId()).size());
    }
}
