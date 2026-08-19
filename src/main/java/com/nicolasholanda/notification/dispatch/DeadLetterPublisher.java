package com.nicolasholanda.notification.dispatch;

import com.nicolasholanda.notification.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Component
public class DeadLetterPublisher {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterPublisher.class);

    private final StringRedisTemplate redis;
    private final AppProperties properties;

    public DeadLetterPublisher(StringRedisTemplate redis, AppProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    public void publish(UUID notificationId, UUID attemptId, String payload, int attemptCount, String reason) {
        Map<String, String> fields = new HashMap<>();
        fields.put("notificationId", String.valueOf(notificationId));
        fields.put("attemptId", String.valueOf(attemptId));
        fields.put("payload", payload == null ? "" : payload);
        fields.put("attemptCount", String.valueOf(attemptCount));
        fields.put("reason", reason == null ? "" : reason);
        fields.put("deadLetteredAt", Instant.now().toString());

        try {
            redis.opsForStream().add(StreamRecords.newRecord()
                    .in(properties.stream().deadLetterKey())
                    .ofMap(fields));
            log.warn("dead lettered attempt {} after {} attempts: {}", attemptId, attemptCount, reason);
        } catch (DataAccessException e) {
            log.error("could not dead letter attempt {}: {}", attemptId, e.getMessage());
        }
    }
}
