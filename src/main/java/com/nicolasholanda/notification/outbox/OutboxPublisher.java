package com.nicolasholanda.notification.outbox;

import com.nicolasholanda.notification.config.AppProperties;
import com.nicolasholanda.notification.domain.OutboxEvent;
import com.nicolasholanda.notification.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Limit;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);

    private final OutboxEventRepository repository;
    private final StringRedisTemplate redis;
    private final AppProperties properties;
    private final ObjectProvider<OutboxPublisher> self;

    public OutboxPublisher(OutboxEventRepository repository, StringRedisTemplate redis,
                           AppProperties properties, ObjectProvider<OutboxPublisher> self) {
        this.repository = repository;
        this.redis = redis;
        this.properties = properties;
        this.self = self;
    }

    @Scheduled(fixedDelayString = "${notification.outbox.poll-interval}")
    public void publishPending() {
        try {
            int published = self.getObject().publishBatch();
            if (published > 0) {
                log.debug("published {} outbox events", published);
            }
        } catch (DataAccessException e) {
            log.warn("outbox publishing paused, broker or database unavailable: {}", e.getMessage());
        }
    }

    @Transactional
    public int publishBatch() {
        List<OutboxEvent> batch = repository.lockUnpublished(Limit.of(properties.outbox().batchSize()));
        if (batch.isEmpty()) {
            return 0;
        }

        String streamKey = properties.stream().key();
        Instant now = Instant.now();

        for (OutboxEvent event : batch) {
            Map<String, String> fields = new HashMap<>();
            fields.put("eventId", event.getId().toString());
            fields.put("notificationId", event.getAggregateId().toString());
            fields.put("attemptId", event.getAttemptId().toString());
            fields.put("payload", event.getPayload());

            redis.opsForStream().add(StreamRecords.newRecord().in(streamKey).ofMap(fields));
            event.markPublished(now);
        }

        return batch.size();
    }
}
