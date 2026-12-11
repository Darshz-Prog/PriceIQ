package com.PriceIQ.PriceIQ.service;

import com.PriceIQ.PriceIQ.dto.request.PaymentRequest;
import com.PriceIQ.PriceIQ.dto.response.PaymentResponse;

public interface PaymentService { //! NOT COMPLETED

    PaymentResponse processPayment(Long userId, PaymentRequest request);

    PaymentResponse getPaymentById(Long userId, Long paymentId);
}