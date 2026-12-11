package com.ticketbooking.payment_service.service;

import com.ticketbooking.payment_service.dto.PaymentRequestDto;
import com.ticketbooking.payment_service.dto.PaymentResponseDto;
import com.ticketbooking.payment_service.model.Payment;
import com.ticketbooking.payment_service.model.PaymentStatus;
import com.ticketbooking.payment_service.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;

    @Value("${payment.mock.force-failure:false}")
    private boolean forceFailure;

    public Optional<PaymentResponseDto> findByBookingId(Long bookingId) {
        return paymentRepository.findByBookingId(bookingId).map(this::toDto);
    }

    public PaymentResponseDto pay(PaymentRequestDto request) {
        Optional<Payment> existing = paymentRepository.findByBookingId(request.getBookingId());

        // Already paid: return the original result, do not charge again
        if (existing.isPresent() && existing.get().getStatus() == PaymentStatus.SUCCESS) {
            return toDto(existing.get());
        }

        // New payment, or a retry of a FAILED one (reuse the same row)
        Payment payment = existing.orElseGet(() -> Payment.builder()
                .bookingId(request.getBookingId())
                .userId(request.getUserId())
                .amount(request.getAmount())
                .build());
        payment.setStatus(forceFailure ? PaymentStatus.FAILED : PaymentStatus.SUCCESS);

        try {
            return toDto(paymentRepository.save(payment));
        } catch (DataIntegrityViolationException e) {
            // Lost the race: another request inserted this booking first
            return toDto(paymentRepository.findByBookingId(request.getBookingId())
                    .orElseThrow());
        }
    }

    private PaymentResponseDto toDto(Payment p) {
        return new PaymentResponseDto(p.getId(), p.getBookingId(), p.getStatus(), p.getAmount());
    }
}