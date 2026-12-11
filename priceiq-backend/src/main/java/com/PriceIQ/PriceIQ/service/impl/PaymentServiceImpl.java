package com.PriceIQ.PriceIQ.service.impl;

import com.PriceIQ.PriceIQ.dto.request.EventRequest;
import com.PriceIQ.PriceIQ.dto.request.PaymentRequest;
import com.PriceIQ.PriceIQ.dto.response.PaymentResponse;
import com.PriceIQ.PriceIQ.entity.EventType;
import com.PriceIQ.PriceIQ.entity.Order;
import com.PriceIQ.PriceIQ.entity.OrderStatus;
import com.PriceIQ.PriceIQ.entity.Payment;
import com.PriceIQ.PriceIQ.entity.PaymentStatus;
import com.PriceIQ.PriceIQ.exception.ResourceNotFoundException;
import com.PriceIQ.PriceIQ.repository.OrderRepository;
import com.PriceIQ.PriceIQ.repository.PaymentRepository;
import com.PriceIQ.PriceIQ.service.EventService;
import com.PriceIQ.PriceIQ.service.NotificationService;
import com.PriceIQ.PriceIQ.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentService {

    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;
    private final NotificationService notificationService;
    private final EventService eventService;
    private final TransactionTemplate transactionTemplate;

    @Override
    public PaymentResponse processPayment(Long userId, PaymentRequest request) {
        String idempotencyKey = (request.getIdempotencyKey() != null && !request.getIdempotencyKey().isBlank())
                ? request.getIdempotencyKey().trim()
                : null;

        if (idempotencyKey != null) {
            Optional<PaymentResponse> existingByKey = transactionTemplate.execute(status ->
                    findExistingByIdempotencyKey(userId, idempotencyKey));
            if (existingByKey != null && existingByKey.isPresent()) {
                return existingByKey.get();
            }
        }

        try {
            return transactionTemplate.execute(status -> processPaymentInternal(userId, request, idempotencyKey));
        } catch (DataIntegrityViolationException ex) {
            if (idempotencyKey != null) {
                Optional<PaymentResponse> existingByKey = transactionTemplate.execute(status ->
                        findExistingByIdempotencyKey(userId, idempotencyKey));
                if (existingByKey != null && existingByKey.isPresent()) {
                    return existingByKey.get();
                }
            }
            Optional<PaymentResponse> existingByOrder = transactionTemplate.execute(status ->
                    paymentRepository.findByOrderId(request.getOrderId())
                            .filter(p -> p.getPaymentStatus() == PaymentStatus.SUCCESS)
                            .map(this::mapToResponse));
            if (existingByOrder != null && existingByOrder.isPresent()) {
                return existingByOrder.get();
            }
            throw ex;
        }
    }

    private Optional<PaymentResponse> findExistingByIdempotencyKey(Long userId, String idempotencyKey) {
        return paymentRepository.findByIdempotencyKey(idempotencyKey)
                .map(payment -> {
                    if (payment.getOrder() == null || payment.getOrder().getUser() == null
                            || !payment.getOrder().getUser().getId().equals(userId)) {
                        throw new AccessDeniedException("You do not have permission to access this payment");
                    }
                    return mapToResponse(payment);
                });
    }

    private PaymentResponse processPaymentInternal(Long userId, PaymentRequest request, String idempotencyKey) {
        Order order = orderRepository.findById(request.getOrderId())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));

        if (order.getUser() == null || !order.getUser().getId().equals(userId)) {
            throw new AccessDeniedException("You do not have permission to pay for this order");
        }

        // Idempotency: if payment already succeeded for this order, return it without duplicate events
        Optional<Payment> existingPayment = paymentRepository.findByOrderId(order.getId());
        if (existingPayment.isPresent() && existingPayment.get().getPaymentStatus() == PaymentStatus.SUCCESS) {
            return mapToResponse(existingPayment.get());
        }

        Payment payment = Payment.builder()
                .order(order)
                .amount(order.getTotalAmount())
                .paymentMethod(request.getPaymentMethod())
                .transactionId(UUID.randomUUID().toString())
                .idempotencyKey(idempotencyKey)
                .paymentStatus(PaymentStatus.SUCCESS)
                .createdAt(LocalDateTime.now())
                .build();

        Payment savedPayment = paymentRepository.saveAndFlush(payment);

        order.setOrderStatus(OrderStatus.CONFIRMED);
        orderRepository.save(order);

        // Emit PURCHASE events server-side only after confirmed payment, with deterministic idempotencyKey
        if (order.getOrderItems() != null) {
            order.getOrderItems().forEach(item -> {
                if (item.getProduct() != null) {
                    eventService.trackEvent(EventRequest.builder()
                            .userId(userId)
                            .productId(item.getProduct().getId())
                            .eventType(EventType.PURCHASE)
                            .idempotencyKey("PURCHASE:" + order.getId() + ":" + item.getProduct().getId())
                            .build());
                }
            });
        }

        try {
            notificationService.sendPaymentSuccess(
                    order.getUser().getId(),
                    savedPayment.getId()
            );
        } catch (Exception ignored) {
        }

        return mapToResponse(savedPayment);
    }

    @Override
    @Transactional(readOnly = true)
    public PaymentResponse getPaymentById(Long userId, Long paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));

        if (payment.getOrder() == null || payment.getOrder().getUser() == null
                || !payment.getOrder().getUser().getId().equals(userId)) {
            throw new AccessDeniedException("You do not have permission to view this payment");
        }

        return mapToResponse(payment);
    }

    private PaymentResponse mapToResponse(Payment payment) {
        return PaymentResponse.builder()
                .paymentId(payment.getId())
                .orderId(payment.getOrder().getId())
                .transactionId(payment.getTransactionId())
                .amount(payment.getAmount())
                .paymentStatus(payment.getPaymentStatus())
                .paymentMethod(payment.getPaymentMethod())
                .createdAt(payment.getCreatedAt())
                .build();
    }
}
