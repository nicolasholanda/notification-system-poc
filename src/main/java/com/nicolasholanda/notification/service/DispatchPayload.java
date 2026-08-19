package com.nicolasholanda.notification.service;

import com.nicolasholanda.notification.domain.Channel;

import java.util.UUID;

public record DispatchPayload(
        UUID notificationId,
        UUID attemptId,
        Channel channel,
        String destination,
        String title,
        String body) {
}
