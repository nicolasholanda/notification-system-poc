package com.nicolasholanda.notification.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "delivery_attempt")
public class DeliveryAttempt {

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "notification_id", nullable = false)
    private Notification notification;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 16)
    private Channel channel;

    @Column(name = "destination", nullable = false, length = 320)
    private String destination;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private DeliveryStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    protected DeliveryAttempt() {
    }

    public DeliveryAttempt(UUID id, Channel channel, String destination, Instant createdAt) {
        this.id = id;
        this.channel = channel;
        this.destination = destination;
        this.status = DeliveryStatus.PENDING;
        this.attemptCount = 0;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    public void markInFlight(Instant now) {
        status = DeliveryStatus.IN_FLIGHT;
        attemptCount++;
        updatedAt = now;
    }

    public void markDelivered(Instant now) {
        status = DeliveryStatus.DELIVERED;
        deliveredAt = now;
        nextAttemptAt = null;
        lastError = null;
        updatedAt = now;
    }

    public void markRetrying(Instant now, Instant nextAttemptAt, String error) {
        status = DeliveryStatus.RETRYING;
        this.nextAttemptAt = nextAttemptAt;
        this.lastError = truncate(error);
        updatedAt = now;
    }

    public void markFailed(Instant now, String error) {
        status = DeliveryStatus.FAILED;
        nextAttemptAt = null;
        lastError = truncate(error);
        updatedAt = now;
    }

    public void markSkipped(Instant now, String reason) {
        status = DeliveryStatus.SKIPPED;
        nextAttemptAt = null;
        lastError = truncate(reason);
        updatedAt = now;
    }

    private static String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 500 ? value : value.substring(0, 500);
    }

    public UUID getId() {
        return id;
    }

    public Notification getNotification() {
        return notification;
    }

    void setNotification(Notification notification) {
        this.notification = notification;
    }

    public Channel getChannel() {
        return channel;
    }

    public String getDestination() {
        return destination;
    }

    public DeliveryStatus getStatus() {
        return status;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public Instant getDeliveredAt() {
        return deliveredAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof DeliveryAttempt attempt)) {
            return false;
        }
        return id != null && id.equals(attempt.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
