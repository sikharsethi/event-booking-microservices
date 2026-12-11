package com.ticketbooking.booking_service.service;

import com.ticketbooking.booking_service.config.KafkaTopicConfig;
import com.ticketbooking.booking_service.event.BookingConfirmedEvent;
import com.ticketbooking.booking_service.model.Booking;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class BookingEventPublisher {


    private final KafkaTemplate<String, String> kafkaTemplate;
    private final JsonMapper jsonMapper;

    public void publishConfirmed (Booking booking) {
        try {
            BookingConfirmedEvent event = new BookingConfirmedEvent(
                    "booking-confirmed-" + booking.getId(),
                    booking.getId(),
                    booking.getUserId(),
                    booking.getEventId(),
                    booking.getEventName(),
                    booking.getVenue(),
                    booking.getSeatNumber(),
                    booking.getTotalAmount(),
                    LocalDateTime.now().toString());

            String payload = jsonMapper.writeValueAsString(event);

            kafkaTemplate.send(KafkaTopicConfig.BOOKING_EVENTS_TOPIC,
                            String.valueOf(booking.getId()), payload)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error("Failed to publish booking {} event", booking.getId(), ex);
                        } else {
                            log.info("Published booking {} event to partition {} offset {}",
                                    booking.getId(),
                                    result.getRecordMetadata().partition(),
                                    result.getRecordMetadata().offset());
                        }
                    });
        } catch (Exception e) {
            // Never fail the payment flow because of a notification problem
            log.error("Could not build/send event for booking {}", booking.getId(), e);
        }
    }
}