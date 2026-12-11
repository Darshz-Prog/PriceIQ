package com.PriceIQ.PriceIQ.security;

import com.PriceIQ.PriceIQ.config.JwtService;
import com.PriceIQ.PriceIQ.dto.request.EventRequest;
import com.PriceIQ.PriceIQ.entity.*;
import com.PriceIQ.PriceIQ.repository.*;
import com.PriceIQ.PriceIQ.service.AuthService;
import com.PriceIQ.PriceIQ.service.KafkaProducerService;
import com.PriceIQ.PriceIQ.service.OrderService;
import com.PriceIQ.PriceIQ.service.PaymentService;
import com.PriceIQ.PriceIQ.dto.request.OrderRequest;
import com.PriceIQ.PriceIQ.dto.request.PaymentRequest;
import com.PriceIQ.PriceIQ.dto.response.AuthResponse;
import com.PriceIQ.PriceIQ.dto.response.OrderResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class SecurityAndEventsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private CartRepository cartRepository;
    @Autowired private CartItemRepository cartItemRepository;
    @Autowired private UserEventRepository userEventRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtService jwtService;
    @Autowired private CustomUserDetailsService userDetailsService;
    @Autowired private AuthService authService;
    @Autowired private OrderService orderService;
    @Autowired private PaymentService paymentService;

    @MockitoBean
    private KafkaProducerService kafkaProducerService;

    private User userA;
    private User userB;
    private User adminUser;
    private String tokenA;
    private String tokenB;
    private String tokenAdmin;
    private Product product;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        userA = userRepository.save(User.builder()
                .firstName("User")
                .lastName("A")
                .email("usera_" + suffix + "@test.com")
                .password(passwordEncoder.encode("Password123!"))
                .role(Role.USER)
                .enabled(true)
                .accountNonLocked(true)
                .build());

        userB = userRepository.save(User.builder()
                .firstName("User")
                .lastName("B")
                .email("userb_" + suffix + "@test.com")
                .password(passwordEncoder.encode("Password123!"))
                .role(Role.USER)
                .enabled(true)
                .accountNonLocked(true)
                .build());

        adminUser = userRepository.save(User.builder()
                .firstName("Admin")
                .lastName("User")
                .email("admin_" + suffix + "@test.com")
                .password(passwordEncoder.encode("Password123!"))
                .role(Role.ADMIN)
                .enabled(true)
                .accountNonLocked(true)
                .build());

        product = productRepository.save(Product.builder()
                .name("Test Laptop " + suffix)
                .description("Test description")
                .sku("SKU-" + suffix)
                .brand("TestBrand")
                .category("Electronics")
                .basePrice(BigDecimal.valueOf(1000.00))
                .currentPrice(BigDecimal.valueOf(900.00))
                .stockQuantity(50)
                .active(true)
                .build());

        tokenA = generateToken(userA.getEmail());
        tokenB = generateToken(userB.getEmail());
        tokenAdmin = generateToken(adminUser.getEmail());
    }

    private String generateToken(String email) {
        UserDetails details = userDetailsService.loadUserByUsername(email);
        return jwtService.generateToken(details);
    }

    @Test
    void jwtAccessTokenExpiry_ShouldBeExactly15Minutes_AndRefreshRotated() {
        UserDetails details = userDetailsService.loadUserByUsername(userA.getEmail());
        String accessToken = jwtService.generateToken(details);

        Date issuedAt = jwtService.extractClaim(accessToken, claims -> claims.getIssuedAt());
        Date expiration = jwtService.extractExpiration(accessToken);
        assertEquals(900_000L, expiration.getTime() - issuedAt.getTime(),
                "Access token expiry must be exactly 15 minutes (900000 ms)");

        com.PriceIQ.PriceIQ.dto.request.LoginRequest loginReq = new com.PriceIQ.PriceIQ.dto.request.LoginRequest();
        loginReq.setEmail(userA.getEmail());
        loginReq.setPassword("Password123!");
        AuthResponse loginRes = authService.login(loginReq);

        AuthResponse refreshed = authService.refreshToken("Bearer " + loginRes.getRefreshToken());
        assertNotNull(refreshed.getAccessToken());
        assertNotNull(refreshed.getRefreshToken());
        assertNotEquals(loginRes.getRefreshToken(), refreshed.getRefreshToken(),
                "Refresh token must be rotated on refresh");
    }

    @Test
    void userBCannotAccessOrModifyUserACartItem_Returns403() throws Exception {
        Cart cartA = cartRepository.save(Cart.builder()
                .user(userA)
                .active(true)
                .totalAmount(BigDecimal.valueOf(900.00))
                .build());
        CartItem itemA = cartItemRepository.save(CartItem.builder()
                .cart(cartA)
                .product(product)
                .quantity(1)
                .priceAtAddition(BigDecimal.valueOf(900.00))
                .build());

        mockMvc.perform(delete("/api/v1/cart/remove/" + itemA.getId())
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/cart/update-quantity/" + itemA.getId())
                        .param("quantity", "5")
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isForbidden());
    }

    @Test
    void userBCannotAccessUserAOrderOrPayment_Returns403() throws Exception {
        Cart cartA = cartRepository.save(Cart.builder()
                .user(userA)
                .active(true)
                .totalAmount(BigDecimal.valueOf(900.00))
                .build());
        cartItemRepository.save(CartItem.builder()
                .cart(cartA)
                .product(product)
                .quantity(1)
                .priceAtAddition(BigDecimal.valueOf(900.00))
                .build());

        OrderRequest orderReq = new OrderRequest();
        orderReq.setItems(List.of());
        orderReq.setShippingAddress("123 Main St");
        orderReq.setCity("Bengaluru");
        orderReq.setState("KA");
        orderReq.setCountry("India");
        orderReq.setPostalCode("560001");

        OrderResponse orderA = orderService.createOrder(userA.getId(), orderReq);

        // User B cannot view User A's order (403)
        mockMvc.perform(get("/api/v1/orders/" + orderA.getOrderId())
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        // User B cannot pay for User A's order (403)
        mockMvc.perform(post("/api/v1/payments")
                        .header("Authorization", "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + orderA.getOrderId()
                                + ",\"paymentMethod\":\"CARD\",\"transactionId\":\"tx-1\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void jwtOnlyEndpoints_WorkWithoutUserIdInPathOrBody() throws Exception {
        mockMvc.perform(post("/api/v1/cart/add")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + product.getId() + ",\"quantity\":2}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/cart")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/wishlist/add")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productId\":" + product.getId() + "}"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/wishlist")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/v1/wishlist/remove/" + product.getId())
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/orders")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk());
    }

    @Test
    void clientEvents_OnlyAllowProductView_AndPurchaseIsIdempotentAfterPayment() throws Exception {
        // Client PRODUCT_VIEW allowed
        mockMvc.perform(post("/api/v1/events")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventType\":\"PRODUCT_VIEW\",\"productId\":" + product.getId() + "}"))
                .andExpect(status().isOk());

        // Client ADD_TO_CART and PURCHASE rejected (400)
        mockMvc.perform(post("/api/v1/events")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventType\":\"ADD_TO_CART\",\"productId\":" + product.getId() + "}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/v1/events")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventType\":\"PURCHASE\",\"productId\":" + product.getId() + "}"))
                .andExpect(status().isBadRequest());

        // Create order -> no PURCHASE event yet
        Cart cartA = cartRepository.save(Cart.builder()
                .user(userA)
                .active(true)
                .totalAmount(BigDecimal.valueOf(900.00))
                .build());
        cartItemRepository.save(CartItem.builder()
                .cart(cartA)
                .product(product)
                .quantity(1)
                .priceAtAddition(BigDecimal.valueOf(900.00))
                .build());

        OrderRequest orderReq = new OrderRequest();
        orderReq.setItems(List.of());
        orderReq.setShippingAddress("123 Main St");
        orderReq.setCity("Bengaluru");
        orderReq.setState("KA");
        orderReq.setCountry("India");
        orderReq.setPostalCode("560001");

        OrderResponse order = orderService.createOrder(userA.getId(), orderReq);
        assertEquals(0, userEventRepository.findByUserIdAndEventType(userA.getId(), EventType.PURCHASE).size(),
                "PURCHASE must not be emitted before payment confirmation");

        // Confirm payment twice -> exactly 1 PURCHASE event
        PaymentRequest payReq = new PaymentRequest();
        payReq.setOrderId(order.getOrderId());
        payReq.setPaymentMethod(PaymentMethod.CARD);
        payReq.setTransactionId("tx-" + UUID.randomUUID());

        paymentService.processPayment(userA.getId(), payReq);
        paymentService.processPayment(userA.getId(), payReq);

        List<UserEvent> purchases = userEventRepository.findByUserIdAndEventType(userA.getId(), EventType.PURCHASE);
        assertEquals(1, purchases.size(), "Idempotent payment must emit exactly one PURCHASE event");
    }

    @Test
    void productMutations_RestrictedToAdmin_WhileBrowsingPreserved() throws Exception {
        String productJson = "{\"name\":\"New Prod\",\"description\":\"Desc\",\"sku\":\"SKU-NEW-"
                + UUID.randomUUID().toString().substring(0, 6)
                + "\",\"brand\":\"B\",\"category\":\"Cat\",\"basePrice\":100,\"currentPrice\":90,\"stockQuantity\":5,\"active\":true}";

        // Regular USER can browse
        mockMvc.perform(get("/api/v1/products")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/products/" + product.getId())
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk());

        // Regular USER cannot create, update, delete (403)
        mockMvc.perform(post("/api/v1/products")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/v1/products/" + product.getId())
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/products/" + product.getId())
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isForbidden());

        // ADMIN can create, update, delete
        mockMvc.perform(post("/api/v1/products")
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(productJson))
                .andExpect(status().isCreated());

        mockMvc.perform(put("/api/v1/products/" + product.getId())
                        .header("Authorization", "Bearer " + tokenAdmin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Updated\",\"description\":\"Desc\",\"sku\":\"" + product.getSku()
                                + "\",\"brand\":\"B\",\"category\":\"Cat\",\"basePrice\":100,\"currentPrice\":90,\"stockQuantity\":5,\"active\":true}"))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/v1/products/" + product.getId())
                        .header("Authorization", "Bearer " + tokenAdmin))
                .andExpect(status().isNoContent());
    }
}
