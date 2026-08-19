package com.nicolasholanda.notification.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.nicolasholanda.notification.domain.Channel;
import com.nicolasholanda.notification.domain.DeliveryAttempt;
import com.nicolasholanda.notification.domain.DeliveryStatus;

import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record DeliveryAttemptResponse(
        UUID id,
        Channel channel,
        String destination,
        DeliveryStatus status,
        int attemptCount,
        String lastError,
        Instant nextAttemptAt,
        Instant deliveredAt) {

    public static DeliveryAttemptResponse from(DeliveryAttempt attempt) {
        return new DeliveryAttemptResponse(
                attempt.getId(),
                attempt.getChannel(),
                attempt.getDestination(),
                attempt.getStatus(),
                attempt.getAttemptCount(),
                attempt.getLastError(),
                attempt.getNextAttemptAt(),
                attempt.getDeliveredAt());
    }
}
