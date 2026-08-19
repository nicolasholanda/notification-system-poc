package com.nicolasholanda.notification.dto;

import com.nicolasholanda.notification.domain.Channel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Set;

public record CreateNotificationRequest(
        @NotBlank @Size(max = 64) String recipientId,
        @NotBlank @Size(max = 64) String eventType,
        @NotBlank @Size(max = 200) String title,
        @NotBlank @Size(max = 4000) String body,
        Set<Channel> channels) {
}
