package com.ticketbooking.booking_service.dto;

import lombok.Data;
import java.math.BigDecimal;

@Data
public class PaymentResponseDto {
    private Long paymentId;
    private Long bookingId;
    private String status;
    private BigDecimal amount;
}