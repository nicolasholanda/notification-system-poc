package com.nicolasholanda.notification.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nicolasholanda.notification.domain.Channel;
import com.nicolasholanda.notification.domain.DeliveryStatus;
import com.nicolasholanda.notification.domain.Notification;
import com.nicolasholanda.notification.domain.NotificationStatus;
import com.nicolasholanda.notification.domain.OutboxEvent;
import com.nicolasholanda.notification.domain.UserPreference;
import com.nicolasholanda.notification.exception.NotificationNotFoundException;
import com.nicolasholanda.notification.exception.RecipientNotFoundException;
import com.nicolasholanda.notification.repository.NotificationRepository;
import com.nicolasholanda.notification.repository.OutboxEventRepository;
import com.nicolasholanda.notification.repository.UserPreferenceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NotificationServiceTest {

    private static final String RECIPIENT = "alice";

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private OutboxEventRepository outboxRepository;

    @Mock
    private UserPreferenceRepository preferenceRepository;

    @Captor
    private ArgumentCaptor<List<OutboxEvent>> outboxCaptor;

    private NotificationService service;

    @BeforeEach
    void setUp() {
        when(notificationRepository.save(any(Notification.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        service = new NotificationService(notificationRepository, outboxRepository,
                preferenceRepository, new ObjectMapper());
    }

    @Test
    @DisplayName("fans out to every enabled channel")
    void fansOutToEnabledChannels() {
        when(preferenceRepository.findByRecipientIdAndEnabledTrue(RECIPIENT))
                .thenReturn(List.of(preference(Channel.EMAIL, "alice@example.com"),
                        preference(Channel.SMS, "+5511987654321")));

        Notification notification = service.submit(RECIPIENT, "ORDER_SHIPPED", "title", "body", null);

        assertThat(notification.getAttempts()).hasSize(2);
        assertThat(notification.getAttempts())
                .extracting(attempt -> attempt.getChannel())
                .containsExactlyInAnyOrder(Channel.EMAIL, Channel.SMS);
        assertThat(notification.getAttempts())
                .allMatch(attempt -> attempt.getStatus() == DeliveryStatus.PENDING);
        assertThat(notification.getStatus()).isEqualTo(NotificationStatus.DISPATCHING);
    }

    @Test
    @DisplayName("writes one outbox event per delivery attempt in the same call")
    void writesOutboxEventPerAttempt() {
        when(preferenceRepository.findByRecipientIdAndEnabledTrue(RECIPIENT))
                .thenReturn(List.of(preference(Channel.EMAIL, "alice@example.com"),
                        preference(Channel.PUSH, "device-token-abcdefgh")));

        Notification notification = service.submit(RECIPIENT, "ORDER_SHIPPED", "title", "body", null);

        verify(outboxRepository).saveAll(outboxCaptor.capture());
        List<OutboxEvent> events = outboxCaptor.getValue();

        assertThat(events).hasSize(2);
        assertThat(events).allMatch(event -> event.getAggregateId().equals(notification.getId()));
        assertThat(events).noneMatch(OutboxEvent::isPublished);
        assertThat(events).extracting(OutboxEvent::getAttemptId)
                .containsExactlyInAnyOrderElementsOf(
                        notification.getAttempts().stream().map(attempt -> attempt.getId()).toList());
    }

    @Test
    @DisplayName("serializes a payload the dispatcher can read back")
    void writesReadablePayload() throws Exception {
        when(preferenceRepository.findByRecipientIdAndEnabledTrue(RECIPIENT))
                .thenReturn(List.of(preference(Channel.EMAIL, "alice@example.com")));

        Notification notification = service.submit(RECIPIENT, "ORDER_SHIPPED", "Shipped", "Tracking BR1", null);

        verify(outboxRepository).saveAll(outboxCaptor.capture());
        DispatchPayload payload = new ObjectMapper()
                .readValue(outboxCaptor.getValue().getFirst().getPayload(), DispatchPayload.class);

        assertThat(payload.notificationId()).isEqualTo(notification.getId());
        assertThat(payload.channel()).isEqualTo(Channel.EMAIL);
        assertThat(payload.destination()).isEqualTo("alice@example.com");
        assertThat(payload.title()).isEqualTo("Shipped");
        assertThat(payload.body()).isEqualTo("Tracking BR1");
    }

    @Test
    @DisplayName("honours an explicit channel selection")
    void filtersToRequestedChannels() {
        when(preferenceRepository.findByRecipientIdAndEnabledTrue(RECIPIENT))
                .thenReturn(List.of(preference(Channel.EMAIL, "alice@example.com"),
                        preference(Channel.SMS, "+5511987654321")));

        Notification notification = service.submit(RECIPIENT, "ORDER_SHIPPED", "title", "body",
                Set.of(Channel.SMS));

        assertThat(notification.getAttempts()).hasSize(1);
        assertThat(notification.getAttempts().getFirst().getChannel()).isEqualTo(Channel.SMS);
    }

    @Test
    @DisplayName("never targets a channel the recipient disabled")
    void skipsDisabledChannels() {
        when(preferenceRepository.findByRecipientIdAndEnabledTrue(RECIPIENT))
                .thenReturn(List.of(preference(Channel.EMAIL, "alice@example.com")));

        Notification notification = service.submit(RECIPIENT, "ORDER_SHIPPED", "title", "body",
                Set.of(Channel.EMAIL, Channel.PUSH));

        assertThat(notification.getAttempts()).hasSize(1);
        assertThat(notification.getAttempts().getFirst().getChannel()).isEqualTo(Channel.EMAIL);
    }

    @Test
    @DisplayName("rejects a recipient with no reachable channel")
    void rejectsUnreachableRecipient() {
        when(preferenceRepository.findByRecipientIdAndEnabledTrue(RECIPIENT)).thenReturn(List.of());

        assertThatThrownBy(() -> service.submit(RECIPIENT, "ORDER_SHIPPED", "title", "body", null))
                .isInstanceOf(RecipientNotFoundException.class);

        verify(notificationRepository, never()).save(any(Notification.class));
        verify(outboxRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("rejects a channel selection that matches no preference")
    void rejectsWhenSelectionMatchesNothing() {
        when(preferenceRepository.findByRecipientIdAndEnabledTrue(RECIPIENT))
                .thenReturn(List.of(preference(Channel.EMAIL, "alice@example.com")));

        assertThatThrownBy(() -> service.submit(RECIPIENT, "ORDER_SHIPPED", "title", "body",
                Set.of(Channel.SMS)))
                .isInstanceOf(RecipientNotFoundException.class);
    }

    @Test
    @DisplayName("fails loudly when the notification does not exist")
    void failsOnMissingNotification() {
        UUID id = UUID.randomUUID();
        when(notificationRepository.findWithAttemptsById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.find(id))
                .isInstanceOf(NotificationNotFoundException.class);
    }

    @Test
    @DisplayName("updates an existing preference instead of creating a second one")
    void updatesExistingPreference() {
        UserPreference existing = preference(Channel.EMAIL, "old@example.com");
        when(preferenceRepository.findByRecipientIdAndChannel(RECIPIENT, Channel.EMAIL))
                .thenReturn(Optional.of(existing));

        UserPreference result = service.upsertPreference(RECIPIENT, Channel.EMAIL, "new@example.com", false);

        assertThat(result).isSameAs(existing);
        assertThat(result.getDestination()).isEqualTo("new@example.com");
        assertThat(result.isEnabled()).isFalse();
        verify(preferenceRepository, never()).save(any(UserPreference.class));
    }

    private static UserPreference preference(Channel channel, String destination) {
        return new UserPreference(UUID.randomUUID(), RECIPIENT, channel, destination, true, Instant.now());
    }
}
