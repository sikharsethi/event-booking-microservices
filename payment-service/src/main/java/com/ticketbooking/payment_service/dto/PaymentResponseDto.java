package com.ticketbooking.payment_service.dto;

import com.ticketbooking.payment_service.model.PaymentStatus;
import lombok.AllArgsConstructor;
import lombok.Data;
import java.math.BigDecimal;

@Data
@AllArgsConstructor
public class PaymentResponseDto {
    private Long paymentId;
    private Long bookingId;
    private PaymentStatus status;
    private BigDecimal amount;
}