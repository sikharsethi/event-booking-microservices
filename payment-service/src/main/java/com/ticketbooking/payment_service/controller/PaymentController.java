package com.ticketbooking.payment_service.controller;

import com.ticketbooking.payment_service.dto.PaymentRequestDto;
import com.ticketbooking.payment_service.dto.PaymentResponseDto;
import com.ticketbooking.payment_service.service.PaymentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/payments")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @PostMapping
    public ResponseEntity<PaymentResponseDto> pay(@RequestBody PaymentRequestDto request) {
        return ResponseEntity.ok(paymentService.pay(request));
    }

    @GetMapping("/booking/{bookingId}")
    public ResponseEntity<PaymentResponseDto> getByBooking(@PathVariable Long bookingId) {
        return paymentService.findByBookingId(bookingId)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }
}