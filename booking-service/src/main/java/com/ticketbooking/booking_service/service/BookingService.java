package com.ticketbooking.booking_service.service;

import com.ticketbooking.booking_service.client.CatalogClient;
import com.ticketbooking.booking_service.dto.PaymentRequestDto;
import com.ticketbooking.booking_service.dto.PaymentResponseDto;
import com.ticketbooking.booking_service.dto.SeatDetailsDto;
import com.ticketbooking.booking_service.dto.SeatLockRequestDto;
import com.ticketbooking.booking_service.exception.SeatAlreadyLockedException;
import com.ticketbooking.booking_service.model.Booking;
import com.ticketbooking.booking_service.model.BookingStatus;
import com.ticketbooking.booking_service.repository.BookingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import com.ticketbooking.booking_service.client.PaymentClient;

import java.time.LocalDateTime;
@Slf4j
@Service
@RequiredArgsConstructor
public class BookingService {

    private final CatalogClient catalogClient;
    private final SeatLockService seatLockService;
    private final BookingRepository bookingRepository;
    private final BookingEventPublisher bookingEventPublisher;

    private Booking confirmAfterConflict(Long bookingId) {
        Booking fresh = bookingRepository.findById(bookingId).orElseThrow();
        if (fresh.getStatus() == BookingStatus.CONFIRMED) {
            return fresh;
        }
        fresh.setStatus(BookingStatus.CONFIRMED);
        return bookingRepository.save(fresh);
    }


    public Booking reserveSeat(SeatLockRequestDto request) {
        SeatDetailsDto seat = catalogClient.getSeat(request.getEventId(), request.getSeatId());

        if (bookingRepository.existsByEventIdAndSeatIdAndStatus(
                request.getEventId(), request.getSeatId(), BookingStatus.CONFIRMED)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Seat is already booked");
        }

        boolean locked = seatLockService.tryLock(
                request.getEventId(), request.getSeatId(), request.getUserId());
        if (!locked) {
            throw new SeatAlreadyLockedException(
                    "Seat " + request.getSeatId() + " is already locked by another user");
        }

        try {
            Booking booking = Booking.builder()
                    .eventId(request.getEventId())
                    .seatId(request.getSeatId())
                    .userId(request.getUserId())
                    .status(BookingStatus.PENDING)
                    .totalAmount(seat.getTicketPrice())
                    .eventName(seat.getEventName())
                    .venue(seat.getVenue())
                    .seatNumber(seat.getSeatNumber())
                    .lockExpirationTime(LocalDateTime.now().plus(SeatLockService.LOCK_TTL))
                    .build();
            return bookingRepository.save(booking);
        } catch (RuntimeException e) {
            seatLockService.releaseLock(
                    request.getEventId(), request.getSeatId(), request.getUserId());
            throw e;
        }
    }

    private final PaymentClient paymentClient;
    public Booking pay(Long bookingId, Long userId) {
        Booking booking = bookingRepository.findById(bookingId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Booking " + bookingId + " not found"));

        if (!booking.getUserId().equals(userId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "This booking does not belong to you");
        }
        if (booking.getStatus() != BookingStatus.PENDING
                || booking.getLockExpirationTime().isBefore(LocalDateTime.now())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Booking is not payable (already processed or expired)");
        }

        PaymentResponseDto payment = paymentClient.pay(
                new PaymentRequestDto(booking.getId(), userId, booking.getTotalAmount()));

        if (!"SUCCESS".equals(payment.getStatus())) {
            throw new ResponseStatusException(HttpStatus.PAYMENT_REQUIRED,
                    "Payment failed. You can retry until the seat lock expires.");
        }

        Booking confirmed;

        try {
            booking.setStatus(BookingStatus.CONFIRMED);
            confirmed = bookingRepository.save(booking);
        } catch (ObjectOptimisticLockingFailureException e) {
            log.warn("Booking {} was changed while payment was in progress, re-confirming", bookingId);
            try {
                confirmed = confirmAfterConflict(bookingId);
            } catch (RuntimeException inner) {
                log.error("Payment {} succeeded but booking {} could not be re-confirmed (refund may be needed)",
                        payment.getPaymentId(), bookingId, inner);
                throw new ResponseStatusException(HttpStatus.ACCEPTED,
                        "Payment received, booking confirmation is in progress");
            }
        } catch (RuntimeException e) {
            // Money is taken: do NOT release the seat lock.
            log.error("Payment {} succeeded but booking {} could not be confirmed",
                    payment.getPaymentId(), bookingId, e);
            throw new ResponseStatusException(HttpStatus.ACCEPTED,
                    "Payment received, booking confirmation is in progress");
        }

        bookingEventPublisher.publishConfirmed(confirmed);
        return confirmed;
    }
}