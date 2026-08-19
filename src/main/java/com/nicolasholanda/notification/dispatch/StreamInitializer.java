package com.nicolasholanda.notification.dispatch;

import com.nicolasholanda.notification.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
public class StreamInitializer {

    private static final Logger log = LoggerFactory.getLogger(StreamInitializer.class);

    private final StringRedisTemplate redis;
    private final AppProperties properties;

    public StreamInitializer(StringRedisTemplate redis, AppProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        ensureGroup();
    }

    public boolean ensureGroup() {
        String key = properties.stream().key();
        String group = properties.stream().consumerGroup();
        try {
            redis.opsForStream().createGroup(key, ReadOffset.from("0"), group);
            log.info("created consumer group {} on stream {}", group, key);
            return true;
        } catch (DataAccessException e) {
            if (isAlreadyExists(e)) {
                return true;
            }
            log.warn("could not create consumer group {} on {}: {}", group, key, e.getMessage());
            return false;
        }
    }

    private static boolean isAlreadyExists(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            String message = current.getMessage();
            if (message != null && message.contains("BUSYGROUP")) {
                return true;
            }
        }
        return false;
    }
}
