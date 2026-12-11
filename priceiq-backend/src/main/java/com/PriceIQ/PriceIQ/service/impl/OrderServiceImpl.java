package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.dto.request.OrderRequest;
import com.PriceIQ.PriceIQ.dto.response.OrderItemResponse;
import com.PriceIQ.PriceIQ.dto.response.OrderResponse;
import com.PriceIQ.PriceIQ.entity.Cart;
import com.PriceIQ.PriceIQ.entity.CartItem;
import com.PriceIQ.PriceIQ.entity.Order;
import com.PriceIQ.PriceIQ.entity.OrderItem;
import com.PriceIQ.PriceIQ.entity.OrderStatus;
import com.PriceIQ.PriceIQ.entity.Product;
import com.PriceIQ.PriceIQ.entity.User;
import com.PriceIQ.PriceIQ.exception.InvalidRequestException;
import com.PriceIQ.PriceIQ.exception.ResourceNotFoundException;
import com.PriceIQ.PriceIQ.repository.CartItemRepository;
import com.PriceIQ.PriceIQ.repository.CartRepository;
import com.PriceIQ.PriceIQ.repository.OrderRepository;
import com.PriceIQ.PriceIQ.repository.ProductRepository;
import com.PriceIQ.PriceIQ.repository.UserRepository;
import com.PriceIQ.PriceIQ.service.NotificationService;
import com.PriceIQ.PriceIQ.service.OrderService;
import com.PriceIQ.PriceIQ.service.RedisCacheService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class OrderServiceImpl implements OrderService {

    private static final String ORDER_EVENTS_TOPIC = "order-events";

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final NotificationService notificationService;
    private final CartRepository cartRepository;
    private final CartItemRepository cartItemRepository;
    private final OutboxService outboxService;
    private final TransactionTemplate transactionTemplate;

    @Autowired(required = false)
    private RedisCacheService redisCacheService;

    @Override
    public OrderResponse createOrder(Long userId, OrderRequest request) {
        String idempotencyKey = (request.getIdempotencyKey() != null && !request.getIdempotencyKey().isBlank())
                ? request.getIdempotencyKey().trim()
                : null;

        if (idempotencyKey != null) {
            Optional<OrderResponse> existing = transactionTemplate.execute(status ->
                    orderRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey)
                            .map(this::mapToResponse)
            );
            if (existing != null && existing.isPresent()) {
                return existing.get();
            }
        }

        try {
            return transactionTemplate.execute(status -> createOrderInternal(userId, request, idempotencyKey));
        } catch (DataIntegrityViolationException ex) {
            if (idempotencyKey != null) {
                Optional<OrderResponse> existing = transactionTemplate.execute(status ->
                        orderRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey)
                                .map(this::mapToResponse)
                );
                if (existing != null && existing.isPresent()) {
                    return existing.get();
                }
            }
            throw ex;
        }
    }

    private OrderResponse createOrderInternal(Long userId, OrderRequest request, String idempotencyKey) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Cart cart = cartRepository.findFirstByUserIdAndActiveTrue(userId)
                .or(() -> cartRepository.findFirstByUserIdOrderByIdDesc(userId))
                .orElseThrow(() -> new ResourceNotFoundException("Cart not found"));

        List<CartItem> cartItems = cartItemRepository.findByCartId(cart.getId());
        if (cartItems.isEmpty()) {
            throw new InvalidRequestException("Cannot place an order with an empty cart");
        }

        // Sort by productId to avoid lock-order deadlocks under concurrent orders
        List<CartItem> sortedItems = cartItems.stream()
                .sorted(Comparator.comparing(ci -> ci.getProduct() != null ? ci.getProduct().getId() : 0L))
                .toList();

        // Atomic stock deduction for every item
        for (CartItem cartItem : sortedItems) {
            Product product = cartItem.getProduct();
            if (product == null) {
                throw new InvalidRequestException("Cart contains an invalid product");
            }
            if (cartItem.getQuantity() == null || cartItem.getQuantity() <= 0) {
                throw new InvalidRequestException("Invalid quantity for product: " + product.getName());
            }
            int updated = productRepository.deductStockAtomically(product.getId(), cartItem.getQuantity());
            if (updated == 0) {
                throw new InvalidRequestException("Insufficient stock for product: " + product.getName());
            }
            if (redisCacheService != null) {
                redisCacheService.delete("product:detail:" + product.getId());
            }
        }

        Order order = Order.builder()
                .user(user)
                .orderStatus(OrderStatus.PENDING)
                .orderNumber("ORD-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase())
                .idempotencyKey(idempotencyKey)
                .shippingAddress(request.getShippingAddress() != null ? request.getShippingAddress() : "N/A")
                .city(request.getCity() != null ? request.getCity() : "N/A")
                .state(request.getState() != null ? request.getState() : "N/A")
                .country(request.getCountry() != null ? request.getCountry() : "N/A")
                .postalCode(request.getPostalCode() != null ? request.getPostalCode() : "N/A")
                .subtotal(BigDecimal.ZERO)
                .shippingCharge(BigDecimal.ZERO)
                .taxAmount(BigDecimal.ZERO)
                .discountAmount(BigDecimal.ZERO)
                .createdAt(LocalDateTime.now())
                .build();

        List<OrderItem> items = sortedItems.stream()
                .map(cartItem -> {
                    Product product = cartItem.getProduct();
                    BigDecimal price = cartItem.getPriceAtAddition() != null
                            ? cartItem.getPriceAtAddition()
                            : (product.getCurrentPrice() != null
                                    ? product.getCurrentPrice()
                                    : (product.getBasePrice() != null ? product.getBasePrice() : BigDecimal.ZERO));

                    BigDecimal itemTotal = price.multiply(BigDecimal.valueOf(cartItem.getQuantity()));

                    return OrderItem.builder()
                            .order(order)
                            .product(product)
                            .productName(product.getName())
                            .quantity(cartItem.getQuantity())
                            .pricePerUnit(price)
                            .totalPrice(itemTotal)
                            .build();
                })
                .collect(Collectors.toCollection(ArrayList::new));

        BigDecimal totalAmount = items.stream()
                .map(OrderItem::getTotalPrice)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        order.setOrderItems(items);
        order.setTotalAmount(totalAmount);
        order.setSubtotal(totalAmount);

        Order savedOrder = orderRepository.saveAndFlush(order);

        // Clear the cart after successfully placing order
        cartItemRepository.deleteByCartId(cart.getId());
        cart.setTotalAmount(BigDecimal.ZERO);
        cartRepository.save(cart);

        outboxService.enqueue(
                "ORDER",
                String.valueOf(savedOrder.getId()),
                "ORDER_CREATED",
                ORDER_EVENTS_TOPIC,
                String.valueOf(userId),
                "ORDER_CREATED:" + savedOrder.getId(),
                Map.of(
                        "orderId", savedOrder.getId(),
                        "orderNumber", savedOrder.getOrderNumber(),
                        "userId", userId,
                        "totalAmount", savedOrder.getTotalAmount()
                )
        );

        try {
            notificationService.sendOrderConfirmation(user.getId(), savedOrder.getId());
        } catch (Exception ignored) {
        }

        return mapToResponse(savedOrder);
    }

    @Override
    @Transactional(readOnly = true)
    public OrderResponse getOrderById(Long userId, Long orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));

        if (order.getUser() == null || !order.getUser().getId().equals(userId)) {
            throw new AccessDeniedException("You do not have permission to view this order");
        }

        return mapToResponse(order);
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderResponse> getOrderHistory(Long userId) {
        return orderRepository.findByUserId(userId)
                .stream()
                .map(this::mapToResponse)
                .toList();
    }

    private OrderResponse mapToResponse(Order order) {
        List<OrderItemResponse> itemResponses = order.getOrderItems() == null
                ? Collections.emptyList()
                : order.getOrderItems().stream()
                        .map(item -> OrderItemResponse.builder()
                                .orderItemId(item.getId())
                                .productId(item.getProduct() != null ? item.getProduct().getId() : null)
                                .productName(item.getProductName())
                                .quantity(item.getQuantity())
                                .pricePerUnit(item.getPricePerUnit())
                                .totalPrice(item.getTotalPrice())
                                .build())
                        .toList();

        return OrderResponse.builder()
                .orderId(order.getId())
                .userId(order.getUser().getId())
                .orderNumber(order.getOrderNumber())
                .orderStatus(order.getOrderStatus())
                .totalAmount(order.getTotalAmount())
                .subtotal(order.getSubtotal())
                .shippingCharge(order.getShippingCharge())
                .taxAmount(order.getTaxAmount())
                .discountAmount(order.getDiscountAmount())
                .shippingAddress(order.getShippingAddress())
                .city(order.getCity())
                .state(order.getState())
                .country(order.getCountry())
                .postalCode(order.getPostalCode())
                .trackingNumber(order.getTrackingNumber())
                .createdAt(order.getCreatedAt())
                .items(itemResponses)
                .build();
    }
}
