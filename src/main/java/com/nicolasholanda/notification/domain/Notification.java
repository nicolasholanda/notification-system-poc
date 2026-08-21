package com.nicolasholanda.notification.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "notification")
public class Notification {

    @Id
    private UUID id;

    @Column(name = "recipient_id", nullable = false, length = 64)
    private String recipientId;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "body", nullable = false, length = 4000)
    private String body;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private NotificationStatus status;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @OneToMany(mappedBy = "notification", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<DeliveryAttempt> attempts = new ArrayList<>();

    protected Notification() {
    }

    public Notification(UUID id, String recipientId, String eventType, String title, String body, Instant createdAt) {
        this.id = id;
        this.recipientId = recipientId;
        this.eventType = eventType;
        this.title = title;
        this.body = body;
        this.status = NotificationStatus.ACCEPTED;
        this.createdAt = createdAt;
        this.updatedAt = createdAt;
    }

    public void addAttempt(DeliveryAttempt attempt) {
        attempts.add(attempt);
        attempt.setNotification(this);
    }

    public void recomputeStatus(Instant now) {
        recomputeStatus(now, attempts);
    }

    public void recomputeStatus(Instant now, List<DeliveryAttempt> currentAttempts) {
        if (currentAttempts.isEmpty()) {
            status = NotificationStatus.FAILED;
            updatedAt = now;
            return;
        }
        boolean allTerminal = currentAttempts.stream().allMatch(a -> a.getStatus().isTerminal());
        if (!allTerminal) {
            status = NotificationStatus.DISPATCHING;
            updatedAt = now;
            return;
        }
        long delivered = currentAttempts.stream().filter(a -> a.getStatus() == DeliveryStatus.DELIVERED).count();
        long failed = currentAttempts.stream().filter(a -> a.getStatus() == DeliveryStatus.FAILED).count();
        if (failed == 0) {
            status = NotificationStatus.COMPLETED;
        } else if (delivered == 0) {
            status = NotificationStatus.FAILED;
        } else {
            status = NotificationStatus.PARTIALLY_FAILED;
        }
        updatedAt = now;
    }

    public UUID getId() {
        return id;
    }

    public String getRecipientId() {
        return recipientId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getTitle() {
        return title;
    }

    public String getBody() {
        return body;
    }

    public NotificationStatus getStatus() {
        return status;
    }

    public void setStatus(NotificationStatus status) {
        this.status = status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public List<DeliveryAttempt> getAttempts() {
        return attempts;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Notification notification)) {
            return false;
        }
        return id != null && id.equals(notification.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
