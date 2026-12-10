package com.ticketbooking.notification_service.listener;

import com.ticketbooking.notification_service.event.BookingConfirmedEvent;
import com.ticketbooking.notification_service.model.Notification;
import com.ticketbooking.notification_service.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Slf4j
@Component
@RequiredArgsConstructor
public class BookingEventListener {

    private final JsonMapper jsonMapper;
    private final NotificationRepository notificationRepository;

    @KafkaListener(topics = "booking-events")
    public void onBookingEvent(String payload) {
        BookingConfirmedEvent event = jsonMapper.readValue(payload, BookingConfirmedEvent.class);

        if (notificationRepository.existsByMessageId(event.getMessageId())) {
            log.info("Duplicate message {} ignored", event.getMessageId());
            return;
        }

        String content = "Hi user " + event.getUserId() + ", your seat " + event.getSeatNumber()
                + " for " + event.getEventName() + " at " + event.getVenue()
                + " is confirmed. Amount paid: " + event.getAmount();

        try {
            notificationRepository.save(Notification.builder()
                    .messageId(event.getMessageId())
                    .bookingId(event.getBookingId())
                    .userId(event.getUserId())
                    .content(content)
                    .build());
            log.info("NOTIFICATION SENT -> {}", content);
        } catch (DataIntegrityViolationException e) {
            log.info("Duplicate message {} ignored (race)", event.getMessageId());
        }
    }
}