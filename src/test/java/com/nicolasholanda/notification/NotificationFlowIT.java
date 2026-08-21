package com.nicolasholanda.notification;

import com.nicolasholanda.notification.domain.Channel;
import com.nicolasholanda.notification.domain.DeliveryStatus;
import com.nicolasholanda.notification.domain.Notification;
import com.nicolasholanda.notification.domain.NotificationStatus;
import com.nicolasholanda.notification.repository.DeliveryAttemptRepository;
import com.nicolasholanda.notification.repository.OutboxEventRepository;
import com.nicolasholanda.notification.repository.UserPreferenceRepository;
import com.nicolasholanda.notification.service.NotificationService;
import com.nicolasholanda.notification.support.IntegrationTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = {
        "notification.provider.failure-rate=0.0",
        "notification.outbox.poll-interval=200",
        "notification.dispatch.max-attempts=2",
        "notification.dispatch.base-backoff=PT0.5S",
        "notification.stream.key=it.dispatch",
        "notification.stream.dead-letter-key=it.dead-letter",
        "notification.stream.consumer-group=it-dispatchers"
})
class NotificationFlowIT extends IntegrationTestBase {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Autowired
    private NotificationService service;

    @Autowired
    private DeliveryAttemptRepository attemptRepository;

    @Autowired
    private OutboxEventRepository outboxRepository;

    @Autowired
    private UserPreferenceRepository preferenceRepository;

    @Autowired
    private StringRedisTemplate redis;

    @BeforeEach
    void resetPreferences() {
        preferenceRepository.deleteAll();
    }

    @Test
    @DisplayName("carries a notification from ingest through the outbox to delivery on every channel")
    void deliversAcrossChannels() {
        String recipient = "recipient-" + UUID.randomUUID();
        givenPreference(recipient, Channel.EMAIL, "user@example.com");
        givenPreference(recipient, Channel.SMS, "+5511987654321");

        Notification submitted = service.submit(recipient, "ORDER_SHIPPED", "Shipped", "Tracking BR1", null);

        assertThat(submitted.getStatus()).isEqualTo(NotificationStatus.DISPATCHING);
        assertThat(submitted.getAttempts()).hasSize(2);

        awaitUntil(() -> service.find(submitted.getId()).getStatus() == NotificationStatus.COMPLETED);

        Notification delivered = service.find(submitted.getId());
        assertThat(delivered.getAttempts())
                .allMatch(attempt -> attempt.getStatus() == DeliveryStatus.DELIVERED)
                .allMatch(attempt -> attempt.getDeliveredAt() != null);
    }

    @Test
    @DisplayName("drains the outbox once the events reach the stream")
    void drainsTheOutbox() {
        String recipient = "recipient-" + UUID.randomUUID();
        givenPreference(recipient, Channel.EMAIL, "user@example.com");

        service.submit(recipient, "ORDER_SHIPPED", "Shipped", "Tracking BR2", null);

        awaitUntil(() -> outboxRepository.countByPublishedAtIsNull() == 0);
        assertThat(outboxRepository.findAll()).allMatch(event -> event.getPublishedAt() != null);
    }

    @Test
    @DisplayName("delivers each attempt exactly once even though the stream is at-least-once")
    void deliversEachAttemptOnce() {
        String recipient = "recipient-" + UUID.randomUUID();
        givenPreference(recipient, Channel.EMAIL, "user@example.com");

        Notification submitted = service.submit(recipient, "ORDER_SHIPPED", "Shipped", "Tracking BR3", null);
        awaitUntil(() -> service.find(submitted.getId()).getStatus() == NotificationStatus.COMPLETED);

        assertThat(attemptRepository.findByNotificationId(submitted.getId()))
                .singleElement()
                .satisfies(attempt -> {
                    assertThat(attempt.getAttemptCount()).isEqualTo(1);
                    assertThat(redis.hasKey("dispatched:" + attempt.getId())).isTrue();
                });
    }

    @Test
    @DisplayName("dead letters an attempt the provider will never accept")
    void deadLettersUndeliverableAttempt() {
        String recipient = "recipient-" + UUID.randomUUID();
        givenPreference(recipient, Channel.EMAIL, "not-an-address");

        Long before = redis.opsForStream().size("it.dead-letter");
        long baseline = before == null ? 0L : before;

        Notification submitted = service.submit(recipient, "ORDER_SHIPPED", "Shipped", "Tracking BR4", null);

        awaitUntil(() -> service.find(submitted.getId()).getStatus() == NotificationStatus.FAILED);

        Notification failed = service.find(submitted.getId());
        assertThat(failed.getAttempts()).singleElement().satisfies(attempt -> {
            assertThat(attempt.getStatus()).isEqualTo(DeliveryStatus.FAILED);
            assertThat(attempt.getAttemptCount()).isEqualTo(1);
            assertThat(attempt.getLastError()).contains("not a deliverable email address");
        });

        Long after = redis.opsForStream().size("it.dead-letter");
        assertThat(after).isNotNull().isGreaterThan(baseline);
    }

    @Test
    @DisplayName("reports partial failure when one channel succeeds and another cannot")
    void reportsPartialFailure() {
        String recipient = "recipient-" + UUID.randomUUID();
        givenPreference(recipient, Channel.EMAIL, "user@example.com");
        givenPreference(recipient, Channel.SMS, "not-a-phone");

        Notification submitted = service.submit(recipient, "ORDER_SHIPPED", "Shipped", "Tracking BR5", null);

        awaitUntil(() -> service.find(submitted.getId()).getStatus() == NotificationStatus.PARTIALLY_FAILED);

        Notification result = service.find(submitted.getId());
        assertThat(result.getAttempts())
                .extracting(attempt -> attempt.getStatus())
                .containsExactlyInAnyOrder(DeliveryStatus.DELIVERED, DeliveryStatus.FAILED);
    }

    @Test
    @DisplayName("only targets the channels the recipient left enabled")
    void respectsDisabledChannels() {
        String recipient = "recipient-" + UUID.randomUUID();
        givenPreference(recipient, Channel.EMAIL, "user@example.com");
        service.upsertPreference(recipient, Channel.SMS, "+5511987654321", false);

        Notification submitted = service.submit(recipient, "ORDER_SHIPPED", "Shipped", "Tracking BR6",
                Set.of(Channel.EMAIL, Channel.SMS));

        assertThat(submitted.getAttempts()).singleElement()
                .satisfies(attempt -> assertThat(attempt.getChannel()).isEqualTo(Channel.EMAIL));
    }

    private void givenPreference(String recipient, Channel channel, String destination) {
        service.upsertPreference(recipient, channel, destination, true);
    }

    private static void awaitUntil(BooleanSupplier condition) {
        Instant deadline = Instant.now().plus(TIMEOUT);
        while (Instant.now().isBefore(deadline)) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while waiting", e);
            }
        }
        throw new AssertionError("condition was not met within " + TIMEOUT);
    }
}
