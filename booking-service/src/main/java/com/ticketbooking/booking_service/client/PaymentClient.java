package com.ticketbooking.booking_service.client;

import com.ticketbooking.booking_service.dto.PaymentRequestDto;
import com.ticketbooking.booking_service.dto.PaymentResponseDto;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

@Component
@RequiredArgsConstructor
public class PaymentClient {

    private final RestClient paymentRestClient;

    public PaymentResponseDto pay(PaymentRequestDto request) {
        try {
            return paymentRestClient.post()
                    .uri("/payments")
                    .body(request)
                    .retrieve()
                    .body(PaymentResponseDto.class);
        } catch (ResourceAccessException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Payment service is unavailable. Please retry; a retry will not charge you twice.");
        }
    }
}