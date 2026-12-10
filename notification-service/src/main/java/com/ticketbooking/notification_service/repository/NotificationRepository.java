package com.ticketbooking.notification_service.repository;

import com.ticketbooking.notification_service.model.Notification;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRepository extends JpaRepository<Notification, Long> {
    boolean existsByMessageId(String messageId);
}