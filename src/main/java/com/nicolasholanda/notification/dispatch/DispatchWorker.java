package com.nicolasholanda.notification.dispatch;

import com.nicolasholanda.notification.config.AppProperties;
import com.nicolasholanda.notification.domain.DeliveryAttempt;
import com.nicolasholanda.notification.domain.DeliveryStatus;
import com.nicolasholanda.notification.domain.Notification;
import com.nicolasholanda.notification.provider.ChannelProviderRegistry;
import com.nicolasholanda.notification.provider.ProviderException;
import com.nicolasholanda.notification.repository.DeliveryAttemptRepository;
import com.nicolasholanda.notification.repository.NotificationRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.RedisStreamCommands;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
public class DispatchWorker {

    private static final Logger log = LoggerFactory.getLogger(DispatchWorker.class);
    private static final String IDEMPOTENCY_PREFIX = "dispatched:";
    private static final Duration ERROR_PAUSE = Duration.ofSeconds(2);

    private final StringRedisTemplate redis;
    private final AppProperties properties;
    private final DeliveryAttemptRepository attemptRepository;
    private final NotificationRepository notificationRepository;
    private final ChannelProviderRegistry providers;
    private final RetryPolicy retryPolicy;
    private final DeadLetterPublisher deadLetters;
    private final StreamInitializer streamInitializer;
    private final ObjectProvider<DispatchWorker> self;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private ExecutorService executor;

    public DispatchWorker(StringRedisTemplate redis,
                          AppProperties properties,
                          DeliveryAttemptRepository attemptRepository,
                          NotificationRepository notificationRepository,
                          ChannelProviderRegistry providers,
                          RetryPolicy retryPolicy,
                          DeadLetterPublisher deadLetters,
                          StreamInitializer streamInitializer,
                          ObjectProvider<DispatchWorker> self) {
        this.redis = redis;
        this.properties = properties;
        this.attemptRepository = attemptRepository;
        this.notificationRepository = notificationRepository;
        this.providers = providers;
        this.retryPolicy = retryPolicy;
        this.deadLetters = deadLetters;
        this.streamInitializer = streamInitializer;
        this.self = self;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        int workers = properties.dispatch().workers();
        executor = Executors.newFixedThreadPool(workers, Thread.ofPlatform().name("dispatch-", 0).factory());
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        for (int i = 0; i < workers; i++) {
            String consumerName = "worker-" + suffix + "-" + i;
            executor.submit(() -> runLoop(consumerName));
        }
        log.info("started {} dispatch workers on stream {}", workers, properties.stream().key());
    }

    @PreDestroy
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        executor.shutdownNow();
        try {
            executor.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void runLoop(String consumerName) {
        while (running.get() && !Thread.currentThread().isInterrupted()) {
            try {
                List<MapRecord<String, String, String>> batch = reclaimStale(consumerName);
                if (batch.isEmpty()) {
                    batch = readNew(consumerName);
                }
                for (MapRecord<String, String, String> record : batch) {
                    handle(record);
                }
            } catch (DataAccessException e) {
                if (isMissingGroup(e)) {
                    streamInitializer.ensureGroup();
                } else {
                    log.warn("dispatch loop paused: {}", e.getMessage());
                }
                pause();
            } catch (RuntimeException e) {
                log.error("unexpected dispatch failure", e);
                pause();
            }
        }
    }

    private List<MapRecord<String, String, String>> readNew(String consumerName) {
        StreamOperations<String, String, String> ops = redis.opsForStream();
        List<MapRecord<String, String, String>> records = ops.read(
                Consumer.from(properties.stream().consumerGroup(), consumerName),
                StreamReadOptions.empty()
                        .count(properties.stream().batchSize())
                        .block(properties.stream().blockTimeout()),
                StreamOffset.create(properties.stream().key(), ReadOffset.lastConsumed()));
        return records == null ? List.of() : records;
    }

    private List<MapRecord<String, String, String>> reclaimStale(String consumerName) {
        StreamOperations<String, String, String> ops = redis.opsForStream();
        String key = properties.stream().key();
        String group = properties.stream().consumerGroup();
        Duration minIdle = properties.dispatch().baseBackoff();

        PendingMessages pending = ops.pending(key, group, Range.unbounded(), properties.stream().batchSize());
        if (pending == null || pending.isEmpty()) {
            return List.of();
        }

        List<RecordId> stale = new ArrayList<>();
        for (PendingMessage message : pending) {
            if (message.getElapsedTimeSinceLastDelivery().compareTo(minIdle) >= 0) {
                stale.add(message.getId());
            }
        }
        if (stale.isEmpty()) {
            return List.of();
        }

        List<MapRecord<String, String, String>> claimed = ops.claim(key, group, consumerName,
                RedisStreamCommands.XClaimOptions.minIdle(minIdle).ids(stale));
        return claimed == null ? List.of() : claimed;
    }

    private void handle(MapRecord<String, String, String> record) {
        String rawAttemptId = record.getValue().get("attemptId");
        if (rawAttemptId == null) {
            acknowledge(record);
            return;
        }

        UUID attemptId = UUID.fromString(rawAttemptId);
        String idempotencyKey = IDEMPOTENCY_PREFIX + attemptId;
        if (Boolean.TRUE.equals(redis.hasKey(idempotencyKey))) {
            acknowledge(record);
            return;
        }

        Claim claim;
        try {
            claim = self.getObject().beginAttempt(attemptId);
        } catch (OptimisticLockingFailureException e) {
            return;
        }

        switch (claim.outcome()) {
            case ACK -> acknowledge(record);
            case LEAVE_PENDING -> {
            }
            case PROCEED -> deliver(record, claim, idempotencyKey);
        }
    }

    private void deliver(MapRecord<String, String, String> record, Claim claim, String idempotencyKey) {
        DeliveryAttempt attempt = claim.attempt();
        try {
            providers.get(attempt.getChannel())
                    .send(attempt.getDestination(), claim.title(), claim.body());
            self.getObject().completeSuccess(attempt.getId());
            markProcessed(idempotencyKey);
            acknowledge(record);
        } catch (ProviderException e) {
            Failure failure = self.getObject().completeFailure(attempt.getId(), e.getMessage(), e.isRetryable());
            if (failure.terminal()) {
                deadLetters.publish(claim.notificationId(), attempt.getId(),
                        record.getValue().get("payload"), failure.attemptCount(), e.getMessage());
                markProcessed(idempotencyKey);
                acknowledge(record);
            }
        }
    }

    @Transactional
    public Claim beginAttempt(UUID attemptId) {
        DeliveryAttempt attempt = attemptRepository.findWithNotificationById(attemptId).orElse(null);
        if (attempt == null) {
            return Claim.ack();
        }
        if (attempt.getStatus().isTerminal()) {
            return Claim.ack();
        }

        Instant now = Instant.now();
        if (attempt.getNextAttemptAt() != null && now.isBefore(attempt.getNextAttemptAt())) {
            return Claim.leavePending();
        }

        boolean stillOwnedByAnotherWorker = attempt.getStatus() == DeliveryStatus.IN_FLIGHT
                && attempt.getUpdatedAt().plus(properties.dispatch().visibilityTimeout()).isAfter(now);
        if (stillOwnedByAnotherWorker) {
            return Claim.leavePending();
        }

        attempt.markInFlight(now);
        attemptRepository.saveAndFlush(attempt);

        Notification notification = attempt.getNotification();
        return Claim.proceed(attempt, notification.getId(), notification.getTitle(), notification.getBody());
    }

    @Transactional
    public void completeSuccess(UUID attemptId) {
        DeliveryAttempt attempt = attemptRepository.findWithNotificationById(attemptId).orElse(null);
        if (attempt == null) {
            return;
        }
        Instant now = Instant.now();
        attempt.markDelivered(now);
        refreshNotificationStatus(attempt, now);
    }

    @Transactional
    public Failure completeFailure(UUID attemptId, String error, boolean retryable) {
        DeliveryAttempt attempt = attemptRepository.findWithNotificationById(attemptId).orElse(null);
        if (attempt == null) {
            return new Failure(true, 0);
        }

        Instant now = Instant.now();
        boolean canRetry = retryable && retryPolicy.hasAttemptsLeft(attempt.getAttemptCount());
        if (canRetry) {
            attempt.markRetrying(now, now.plus(retryPolicy.backoffFor(attempt.getAttemptCount())), error);
            refreshNotificationStatus(attempt, now);
            return new Failure(false, attempt.getAttemptCount());
        }

        attempt.markFailed(now, error);
        refreshNotificationStatus(attempt, now);
        return new Failure(true, attempt.getAttemptCount());
    }

    private void refreshNotificationStatus(DeliveryAttempt attempt, Instant now) {
        UUID notificationId = attempt.getNotification().getId();
        Notification locked = notificationRepository.lockById(notificationId).orElse(null);
        if (locked == null) {
            return;
        }
        attemptRepository.saveAndFlush(attempt);
        locked.recomputeStatus(now, attemptRepository.findByNotificationId(notificationId));
    }

    private void markProcessed(String idempotencyKey) {
        try {
            redis.opsForValue().set(idempotencyKey, "1", properties.dispatch().idempotencyTtl());
        } catch (DataAccessException e) {
            log.warn("could not record idempotency key {}: {}", idempotencyKey, e.getMessage());
        }
    }

    private void acknowledge(MapRecord<String, String, String> record) {
        try {
            redis.opsForStream().acknowledge(properties.stream().key(),
                    properties.stream().consumerGroup(), record.getId());
        } catch (DataAccessException e) {
            log.warn("could not acknowledge {}: {}", record.getId(), e.getMessage());
        }
    }

    private void pause() {
        try {
            Thread.sleep(ERROR_PAUSE.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static boolean isMissingGroup(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            String message = current.getMessage();
            if (message != null && message.contains("NOGROUP")) {
                return true;
            }
        }
        return false;
    }

    public record Claim(Outcome outcome, DeliveryAttempt attempt, UUID notificationId, String title, String body) {

        static Claim ack() {
            return new Claim(Outcome.ACK, null, null, null, null);
        }

        static Claim leavePending() {
            return new Claim(Outcome.LEAVE_PENDING, null, null, null, null);
        }

        static Claim proceed(DeliveryAttempt attempt, UUID notificationId, String title, String body) {
            return new Claim(Outcome.PROCEED, attempt, notificationId, title, body);
        }
    }

    public enum Outcome {
        ACK,
        LEAVE_PENDING,
        PROCEED
    }

    public record Failure(boolean terminal, int attemptCount) {
    }
}
