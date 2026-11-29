package com.ticketbooking.payment_service.dto;

import lombok.Data;
import java.math.BigDecimal;

@Data
public class PaymentRequestDto {
    private long bookingId;
    private long userId;
    private BigDecimal amount;
}
