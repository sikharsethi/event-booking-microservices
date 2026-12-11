package com.ticketbooking.booking_service.scheduler;

import com.ticketbooking.booking_service.client.PaymentClient;
import com.ticketbooking.booking_service.dto.PaymentResponseDto;
import com.ticketbooking.booking_service.model.Booking;
import com.ticketbooking.booking_service.model.BookingStatus;
import com.ticketbooking.booking_service.repository.BookingRepository;
import com.ticketbooking.booking_service.service.BookingEventPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class BookingExpiryJob {

    private final BookingRepository bookingRepository;
    private final PaymentClient paymentClient;
    private final BookingEventPublisher bookingEventPublisher;

    @Scheduled(fixedRate = 60000)
    public void expirePendingBookings() {
        List<Booking> overdue = bookingRepository
                .findByStatusAndLockExpirationTimeBefore(BookingStatus.PENDING, LocalDateTime.now());

        for (Booking booking : overdue) {
            try {
                resolve(booking);
            } catch (Exception e) {
                log.warn("Booking {} left PENDING, will retry next run: {}",
                        booking.getId(), e.getMessage());
            }
        }
    }

    private void resolve(Booking booking) {
        PaymentResponseDto payment = paymentClient.findByBookingId(booking.getId());

        if (payment != null && "SUCCESS".equals(payment.getStatus())) {
            confirmPaidBooking(booking, payment);
        } else {
            booking.setStatus(BookingStatus.EXPIRED);
            bookingRepository.save(booking);
            log.info("Booking {} expired", booking.getId());
        }
    }

    private void confirmPaidBooking(Booking booking, PaymentResponseDto payment) {
        try {
            booking.setStatus(BookingStatus.CONFIRMED);
            Booking saved = bookingRepository.save(booking);
            log.info("Booking {} had successful payment {}: reconciled to CONFIRMED",
                    booking.getId(), payment.getPaymentId());
            bookingEventPublisher.publishConfirmed(saved);
        } catch (DataIntegrityViolationException e) {
            // Someone else already holds a CONFIRMED booking for this seat
            log.error("REFUND NEEDED: payment {} succeeded for booking {} but the seat is already taken",
                    payment.getPaymentId(), booking.getId());
            booking.setStatus(BookingStatus.CANCELLED);
            bookingRepository.save(booking);
        } catch (ObjectOptimisticLockingFailureException e) {
            log.info("Booking {} was changed concurrently, skipping", booking.getId());
        } catch (Exception e) {

        }
    }
}