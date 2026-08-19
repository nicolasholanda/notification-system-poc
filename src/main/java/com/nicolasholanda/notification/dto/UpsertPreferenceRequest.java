package com.nicolasholanda.notification.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpsertPreferenceRequest(
        @NotBlank @Size(max = 320) String destination,
        @NotNull Boolean enabled) {
}
