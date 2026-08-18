package com.nicolasholanda.notification.repository;

import com.nicolasholanda.notification.domain.DeliveryAttempt;
import com.nicolasholanda.notification.domain.DeliveryStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeliveryAttemptRepository extends JpaRepository<DeliveryAttempt, UUID> {

    @EntityGraph(attributePaths = "notification")
    Optional<DeliveryAttempt> findWithNotificationById(UUID id);

    List<DeliveryAttempt> findByNotificationId(UUID notificationId);

    long countByStatus(DeliveryStatus status);
}
