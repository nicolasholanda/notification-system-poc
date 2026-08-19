package com.nicolasholanda.notification.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nicolasholanda.notification.domain.Channel;
import com.nicolasholanda.notification.domain.DeliveryAttempt;
import com.nicolasholanda.notification.domain.Notification;
import com.nicolasholanda.notification.domain.NotificationStatus;
import com.nicolasholanda.notification.domain.OutboxEvent;
import com.nicolasholanda.notification.domain.UserPreference;
import com.nicolasholanda.notification.exception.NotificationNotFoundException;
import com.nicolasholanda.notification.exception.RecipientNotFoundException;
import com.nicolasholanda.notification.repository.NotificationRepository;
import com.nicolasholanda.notification.repository.OutboxEventRepository;
import com.nicolasholanda.notification.repository.UserPreferenceRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final OutboxEventRepository outboxRepository;
    private final UserPreferenceRepository preferenceRepository;
    private final ObjectMapper objectMapper;

    public NotificationService(NotificationRepository notificationRepository,
                               OutboxEventRepository outboxRepository,
                               UserPreferenceRepository preferenceRepository,
                               ObjectMapper objectMapper) {
        this.notificationRepository = notificationRepository;
        this.outboxRepository = outboxRepository;
        this.preferenceRepository = preferenceRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public Notification submit(String recipientId, String eventType, String title, String body,
                               Set<Channel> requestedChannels) {
        List<UserPreference> targets = resolveTargets(recipientId, requestedChannels);
        if (targets.isEmpty()) {
            throw new RecipientNotFoundException(recipientId);
        }

        Instant now = Instant.now();
        Notification notification = new Notification(UUID.randomUUID(), recipientId, eventType, title, body, now);

        List<OutboxEvent> events = new ArrayList<>(targets.size());
        for (UserPreference target : targets) {
            DeliveryAttempt attempt = new DeliveryAttempt(
                    UUID.randomUUID(), target.getChannel(), target.getDestination(), now);
            notification.addAttempt(attempt);

            DispatchPayload payload = new DispatchPayload(
                    notification.getId(), attempt.getId(), attempt.getChannel(),
                    attempt.getDestination(), notification.getTitle(), notification.getBody());

            events.add(new OutboxEvent(
                    UUID.randomUUID(), notification.getId(), attempt.getId(), serialize(payload), now));
        }

        notification.setStatus(NotificationStatus.DISPATCHING);
        notificationRepository.save(notification);
        outboxRepository.saveAll(events);
        return notification;
    }

    @Transactional(readOnly = true)
    public Notification find(UUID id) {
        return notificationRepository.findWithAttemptsById(id)
                .orElseThrow(() -> new NotificationNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public long pendingOutboxSize() {
        return outboxRepository.countByPublishedAtIsNull();
    }

    @Transactional
    public UserPreference upsertPreference(String recipientId, Channel channel, String destination, boolean enabled) {
        Instant now = Instant.now();
        return preferenceRepository.findByRecipientIdAndChannel(recipientId, channel)
                .map(existing -> {
                    existing.update(destination, enabled, now);
                    return existing;
                })
                .orElseGet(() -> preferenceRepository.save(
                        new UserPreference(UUID.randomUUID(), recipientId, channel, destination, enabled, now)));
    }

    @Transactional(readOnly = true)
    public List<UserPreference> preferencesOf(String recipientId) {
        return preferenceRepository.findByRecipientId(recipientId);
    }

    private List<UserPreference> resolveTargets(String recipientId, Set<Channel> requestedChannels) {
        List<UserPreference> enabled = preferenceRepository.findByRecipientIdAndEnabledTrue(recipientId);
        if (requestedChannels == null || requestedChannels.isEmpty()) {
            return enabled;
        }
        return enabled.stream()
                .filter(preference -> requestedChannels.contains(preference.getChannel()))
                .toList();
    }

    private String serialize(DispatchPayload payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("could not serialize dispatch payload", e);
        }
    }
}
