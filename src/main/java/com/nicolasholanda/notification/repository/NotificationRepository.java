package com.nicolasholanda.notification.repository;

import com.nicolasholanda.notification.domain.Notification;
import com.nicolasholanda.notification.domain.NotificationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    @EntityGraph(attributePaths = "attempts")
    Optional<Notification> findWithAttemptsById(UUID id);

    Page<Notification> findByRecipientIdOrderByCreatedAtDesc(String recipientId, Pageable pageable);

    long countByStatus(NotificationStatus status);
}
