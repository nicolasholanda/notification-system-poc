package com.nicolasholanda.notification.dispatch;

import com.nicolasholanda.notification.config.AppProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

@Component
public class RetryPolicy {

    private final AppProperties.Dispatch settings;

    public RetryPolicy(AppProperties properties) {
        this.settings = properties.dispatch();
    }

    public boolean hasAttemptsLeft(int attemptCount) {
        return attemptCount < settings.maxAttempts();
    }

    public int maxAttempts() {
        return settings.maxAttempts();
    }

    public Duration backoffFor(int attemptCount) {
        long base = settings.baseBackoff().toMillis();
        long cap = settings.maxBackoff().toMillis();
        int exponent = Math.max(0, attemptCount - 1);

        long delay = exponent >= 32 ? cap : Math.min(cap, base << exponent);
        long jittered = ThreadLocalRandom.current().nextLong(delay / 2 + 1, delay + 1);
        return Duration.ofMillis(jittered);
    }
}
