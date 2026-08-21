package com.nicolasholanda.notification.provider;

import com.nicolasholanda.notification.config.AppProperties;
import com.nicolasholanda.notification.domain.Channel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChannelProviderRegistryTest {

    private final AppProperties alwaysSucceeds = properties(BigDecimal.ZERO);
    private final AppProperties alwaysFails = properties(BigDecimal.ONE);

    @Test
    @DisplayName("resolves a provider for every supported channel")
    void resolvesEveryChannel() {
        ChannelProviderRegistry registry = registryOf(alwaysSucceeds);

        assertThat(registry.supportedChannels())
                .containsExactlyInAnyOrder(Channel.EMAIL, Channel.SMS, Channel.PUSH);
        for (Channel channel : Channel.values()) {
            assertThat(registry.get(channel).channel()).isEqualTo(channel);
        }
    }

    @Test
    @DisplayName("rejects two providers claiming the same channel")
    void rejectsDuplicateChannels() {
        assertThatThrownBy(() -> new ChannelProviderRegistry(List.of(
                new SimulatedEmailProvider(alwaysSucceeds),
                new SimulatedEmailProvider(alwaysSucceeds))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("EMAIL");
    }

    @Test
    @DisplayName("fails with a non-retryable error when a channel has no provider")
    void failsForUnknownChannel() {
        ChannelProviderRegistry registry = new ChannelProviderRegistry(
                List.of(new SimulatedEmailProvider(alwaysSucceeds)));

        assertThatThrownBy(() -> registry.get(Channel.SMS))
                .isInstanceOf(ProviderException.class)
                .matches(error -> !((ProviderException) error).isRetryable());
    }

    @ParameterizedTest
    @ValueSource(strings = {"no-at-sign", "missing@domain", "@example.com", "trailing@"})
    @DisplayName("treats an undeliverable address as non-retryable")
    void undeliverableAddressIsNotRetryable(String destination) {
        ChannelProvider provider = registryOf(alwaysSucceeds).get(Channel.EMAIL);

        assertThatThrownBy(() -> provider.send(destination, "title", "body"))
                .isInstanceOf(ProviderException.class)
                .matches(error -> !((ProviderException) error).isRetryable());
    }

    @Test
    @DisplayName("treats an outage as retryable")
    void outageIsRetryable() {
        ChannelProvider provider = registryOf(alwaysFails).get(Channel.EMAIL);

        assertThatThrownBy(() -> provider.send("alice@example.com", "title", "body"))
                .isInstanceOf(ProviderException.class)
                .matches(error -> ((ProviderException) error).isRetryable());
    }

    @Test
    @DisplayName("delivers to a well formed destination on every channel")
    void deliversToValidDestinations() {
        ChannelProviderRegistry registry = registryOf(alwaysSucceeds);

        registry.get(Channel.EMAIL).send("alice@example.com", "title", "body");
        registry.get(Channel.SMS).send("+5511987654321", "title", "body");
        registry.get(Channel.PUSH).send("device-token-abcdefgh", "title", "body");
    }

    @ParameterizedTest
    @ValueSource(strings = {"12345", "+55abc99999999", "not-a-number"})
    @DisplayName("treats an unusable phone number as non-retryable")
    void unusablePhoneNumberIsNotRetryable(String destination) {
        ChannelProvider provider = registryOf(alwaysSucceeds).get(Channel.SMS);

        assertThatThrownBy(() -> provider.send(destination, "title", "body"))
                .isInstanceOf(ProviderException.class)
                .matches(error -> !((ProviderException) error).isRetryable());
    }

    private static ChannelProviderRegistry registryOf(AppProperties properties) {
        return new ChannelProviderRegistry(List.of(
                new SimulatedEmailProvider(properties),
                new SimulatedSmsProvider(properties),
                new SimulatedPushProvider(properties)));
    }

    private static AppProperties properties(BigDecimal failureRate) {
        return new AppProperties(
                new AppProperties.Stream("s", "dlq", "g", 10, Duration.ofSeconds(2)),
                new AppProperties.Outbox(100, 500L),
                new AppProperties.Dispatch(2, 5, Duration.ofSeconds(1), Duration.ofMinutes(2),
                        Duration.ofSeconds(30), Duration.ofHours(24)),
                new AppProperties.Provider(failureRate, Duration.ofMillis(1), Duration.ofMillis(2)));
    }
}
