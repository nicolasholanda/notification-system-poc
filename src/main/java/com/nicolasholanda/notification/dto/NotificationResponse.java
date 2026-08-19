package com.nicolasholanda.notification.dto;

import com.nicolasholanda.notification.domain.Notification;
import com.nicolasholanda.notification.domain.NotificationStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record NotificationResponse(
        UUID id,
        String recipientId,
        String eventType,
        String title,
        String body,
        NotificationStatus status,
        Instant createdAt,
        Instant updatedAt,
        List<DeliveryAttemptResponse> attempts) {

    public static NotificationResponse from(Notification notification) {
        return new NotificationResponse(
                notification.getId(),
                notification.getRecipientId(),
                notification.getEventType(),
                notification.getTitle(),
                notification.getBody(),
                notification.getStatus(),
                notification.getCreatedAt(),
                notification.getUpdatedAt(),
                notification.getAttempts().stream().map(DeliveryAttemptResponse::from).toList());
    }
}
