package com.nicolasholanda.notification.dispatch;

import com.nicolasholanda.notification.config.AppProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class RetryPolicyTest {

    private static final Duration BASE = Duration.ofSeconds(1);
    private static final Duration CAP = Duration.ofMinutes(2);

    private final RetryPolicy policy = new RetryPolicy(properties(5, BASE, CAP));

    @Test
    @DisplayName("allows retries until the attempt ceiling is reached")
    void allowsRetriesUpToTheCeiling() {
        assertThat(policy.hasAttemptsLeft(0)).isTrue();
        assertThat(policy.hasAttemptsLeft(4)).isTrue();
        assertThat(policy.hasAttemptsLeft(5)).isFalse();
        assertThat(policy.hasAttemptsLeft(6)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"1,1000", "2,2000", "3,4000", "4,8000", "5,16000"})
    @DisplayName("doubles the backoff window on each attempt")
    void doublesBackoffPerAttempt(int attemptCount, long expectedCeilingMillis) {
        Duration backoff = policy.backoffFor(attemptCount);

        assertThat(backoff.toMillis()).isBetween(expectedCeilingMillis / 2, expectedCeilingMillis);
    }

    @Test
    @DisplayName("never waits longer than the configured cap")
    void respectsTheCap() {
        for (int attempt = 1; attempt <= 40; attempt++) {
            assertThat(policy.backoffFor(attempt)).isLessThanOrEqualTo(CAP);
        }
    }

    @Test
    @DisplayName("keeps jitter inside the lower half of the window")
    void appliesJitter() {
        boolean sawDifferentValues = false;
        Duration first = policy.backoffFor(4);

        for (int i = 0; i < 50; i++) {
            Duration backoff = policy.backoffFor(4);
            assertThat(backoff.toMillis()).isBetween(4000L, 8000L);
            if (!backoff.equals(first)) {
                sawDifferentValues = true;
            }
        }

        assertThat(sawDifferentValues).isTrue();
    }

    @Test
    @DisplayName("exposes the configured attempt ceiling")
    void exposesMaxAttempts() {
        assertThat(policy.maxAttempts()).isEqualTo(5);
    }

    private static AppProperties properties(int maxAttempts, Duration base, Duration cap) {
        return new AppProperties(
                new AppProperties.Stream("s", "dlq", "g", 10, Duration.ofSeconds(2)),
                new AppProperties.Outbox(100, 500L),
                new AppProperties.Dispatch(2, maxAttempts, base, cap, Duration.ofSeconds(30), Duration.ofHours(24)),
                new AppProperties.Provider(BigDecimal.ZERO, Duration.ofMillis(1), Duration.ofMillis(2)));
    }
}
