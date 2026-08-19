package com.nicolasholanda.notification.dto;

import com.nicolasholanda.notification.domain.Channel;
import com.nicolasholanda.notification.domain.UserPreference;

import java.util.UUID;

public record PreferenceResponse(
        UUID id,
        String recipientId,
        Channel channel,
        String destination,
        boolean enabled) {

    public static PreferenceResponse from(UserPreference preference) {
        return new PreferenceResponse(
                preference.getId(),
                preference.getRecipientId(),
                preference.getChannel(),
                preference.getDestination(),
                preference.isEnabled());
    }
}
