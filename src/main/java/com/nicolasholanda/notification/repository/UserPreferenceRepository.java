package com.nicolasholanda.notification.repository;

import com.nicolasholanda.notification.domain.Channel;
import com.nicolasholanda.notification.domain.UserPreference;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserPreferenceRepository extends JpaRepository<UserPreference, UUID> {

    List<UserPreference> findByRecipientId(String recipientId);

    List<UserPreference> findByRecipientIdAndEnabledTrue(String recipientId);

    Optional<UserPreference> findByRecipientIdAndChannel(String recipientId, Channel channel);
}
