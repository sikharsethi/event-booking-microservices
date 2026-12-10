package com.ticketbooking.notification_service.event;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class BookingConfirmedEvent {
    private String messageId;
    private Long bookingId;
    private Long userId;
    private Long eventId;
    private String eventName;
    private String venue;
    private String seatNumber;
    private BigDecimal amount;
    private String confirmedAt;
}