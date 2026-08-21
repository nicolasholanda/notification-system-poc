package com.nicolasholanda.notification.config;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.Duration;

@Validated
@ConfigurationProperties(prefix = "notification")
public record AppProperties(
        @NotNull Stream stream,
        @NotNull Outbox outbox,
        @NotNull Dispatch dispatch,
        @NotNull Provider provider) {

    public record Stream(
            @NotBlank String key,
            @NotBlank String deadLetterKey,
            @NotBlank String consumerGroup,
            @Min(1) int batchSize,
            @NotNull Duration blockTimeout) {
    }

    public record Outbox(
            @Min(1) int batchSize,
            @Min(50) long pollInterval) {
    }

    public record Dispatch(
            @Min(1) int workers,
            @Min(1) int maxAttempts,
            @NotNull Duration baseBackoff,
            @NotNull Duration maxBackoff,
            @NotNull Duration visibilityTimeout,
            @NotNull Duration idempotencyTtl) {
    }

    public record Provider(
            @DecimalMin("0.0") @DecimalMax("1.0") BigDecimal failureRate,
            @NotNull Duration minLatency,
            @NotNull Duration maxLatency) {
    }
}
