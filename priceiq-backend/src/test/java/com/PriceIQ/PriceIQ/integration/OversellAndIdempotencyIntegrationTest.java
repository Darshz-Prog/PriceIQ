package com.PriceIQ.PriceIQ.integration;

import com.PriceIQ.PriceIQ.dto.request.OrderRequest;
import com.PriceIQ.PriceIQ.dto.request.PaymentRequest;
import com.PriceIQ.PriceIQ.dto.response.OrderResponse;
import com.PriceIQ.PriceIQ.dto.response.PaymentResponse;
import com.PriceIQ.PriceIQ.entity.*;
import com.PriceIQ.PriceIQ.repository.*;
import com.PriceIQ.PriceIQ.service.OrderService;
import com.PriceIQ.PriceIQ.service.PaymentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class OversellAndIdempotencyIntegrationTest extends AbstractPostgresKafkaIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private CartRepository cartRepository;
    @Autowired private CartItemRepository cartItemRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private OrderService orderService;
    @Autowired private PaymentService paymentService;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbcTemplate;

    @Test
    void hundredConcurrentThreadsCompetingForTenUnits_ExactlyTenSucceed() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Product product = productRepository.save(Product.builder()
                .name("Limited Sneaker " + suffix)
                .description("Limited drop")
                .sku("SKU-LIMIT-" + suffix)
                .brand("BrandX")
                .category("Footwear")
                .basePrice(new BigDecimal("100.00"))
                .currentPrice(new BigDecimal("100.00"))
                .stockQuantity(10)
                .active(true)
                .build());

        int threadCount = 100;
        List<Long> userIds = new ArrayList<>(threadCount);
        for (int i = 0; i < threadCount; i++) {
            User u = userRepository.save(User.builder()
                    .firstName("Buyer")
                    .lastName("U" + i)
                    .email("buyer_" + suffix + "_" + i + "@test.com")
                    .password(passwordEncoder.encode("Pass123!"))
                    .role(Role.USER)
                    .enabled(true)
                    .accountNonLocked(true)
                    .build());
            Cart cart = cartRepository.save(Cart.builder()
                    .user(u)
                    .active(true)
                    .totalAmount(new BigDecimal("100.00"))
                    .build());
            cartItemRepository.save(CartItem.builder()
                    .cart(cart)
                    .product(product)
                    .quantity(1)
                    .priceAtAddition(new BigDecimal("100.00"))
                    .build());
            userIds.add(u.getId());
        }

        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger failures = new AtomicInteger(0);

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            final Long uid = userIds.get(i);
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(10, TimeUnit.SECONDS);
                    OrderRequest req = new OrderRequest();
                    req.setItems(List.of());
                    req.setShippingAddress("123 Drop St");
                    req.setCity("BLR");
                    req.setState("KA");
                    req.setCountry("IN");
                    req.setPostalCode("560001");
                    orderService.createOrder(uid, req);
                    successes.incrementAndGet();
                } catch (Exception e) {
                    failures.incrementAndGet();
                }
            }));
        }

        assertTrue(ready.await(15, TimeUnit.SECONDS));
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        Product reloaded = productRepository.findById(product.getId()).orElseThrow();
        assertEquals(10, successes.get(), "Exactly 10 threads must succeed");
        assertEquals(90, failures.get(), "Exactly 90 threads must fail");
        assertEquals(0, reloaded.getStockQuantity(), "Stock must be exactly 0 and never negative");
    }

    @Test
    void orderAndPaymentIdempotency_PreventsDuplicateOrdersPaymentsStockDeductionsAndStats() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User user = userRepository.save(User.builder()
                .firstName("Idem")
                .lastName("User")
                .email("idem_" + suffix + "@test.com")
                .password(passwordEncoder.encode("Pass123!"))
                .role(Role.USER)
                .enabled(true)
                .accountNonLocked(true)
                .build());

        Product product = productRepository.save(Product.builder()
                .name("Idem Product " + suffix)
                .description("Desc")
                .sku("SKU-IDEM-" + suffix)
                .brand("BrandY")
                .category("Electronics")
                .basePrice(new BigDecimal("250.00"))
                .currentPrice(new BigDecimal("250.00"))
                .stockQuantity(20)
                .active(true)
                .build());

        Cart cart = cartRepository.save(Cart.builder()
                .user(user)
                .active(true)
                .totalAmount(new BigDecimal("500.00"))
                .build());
        cartItemRepository.save(CartItem.builder()
                .cart(cart)
                .product(product)
                .quantity(2)
                .priceAtAddition(new BigDecimal("250.00"))
                .build());

        String orderKey = "order-key-" + suffix;
        OrderRequest orderReq = new OrderRequest();
        orderReq.setItems(List.of());
        orderReq.setShippingAddress("456 Main");
        orderReq.setCity("BLR");
        orderReq.setState("KA");
        orderReq.setCountry("IN");
        orderReq.setPostalCode("560001");
        orderReq.setIdempotencyKey(orderKey);

        OrderResponse firstOrder = orderService.createOrder(user.getId(), orderReq);
        OrderResponse retryOrder = orderService.createOrder(user.getId(), orderReq);

        assertEquals(firstOrder.getOrderId(), retryOrder.getOrderId());
        assertEquals(firstOrder.getOrderNumber(), retryOrder.getOrderNumber());
        assertEquals(1, orderRepository.findByUserId(user.getId()).size());
        assertEquals(18, productRepository.findById(product.getId()).orElseThrow().getStockQuantity());

        String payKey = "pay-key-" + suffix;
        PaymentRequest payReq = new PaymentRequest();
        payReq.setOrderId(firstOrder.getOrderId());
        payReq.setPaymentMethod(PaymentMethod.CARD);
        payReq.setTransactionId("tx-client-" + suffix);
        payReq.setIdempotencyKey(payKey);

        PaymentResponse firstPayment = paymentService.processPayment(user.getId(), payReq);
        PaymentResponse retryPayment = paymentService.processPayment(user.getId(), payReq);

        assertEquals(firstPayment.getPaymentId(), retryPayment.getPaymentId());
        assertEquals(firstPayment.getTransactionId(), retryPayment.getTransactionId());
        assertTrue(paymentRepository.findByOrderId(firstOrder.getOrderId()).isPresent());

        // Wait for outbox + AnalyticsConsumer to process the single PURCHASE event
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        Long purchaseCount = 0L;
        while (System.nanoTime() < deadline) {
            List<Long> counts = jdbcTemplate.query(
                    "SELECT purchase_count FROM product_statistics WHERE product_id = ?",
                    (rs, rowNum) -> rs.getLong("purchase_count"),
                    product.getId());
            if (!counts.isEmpty() && counts.get(0) == 1L) {
                purchaseCount = counts.get(0);
                break;
            }
            Thread.sleep(200);
        }
        assertEquals(1L, purchaseCount, "Idempotent payment must result in exactly 1 purchase_count");
    }
}
