package com.nicolasholanda.notification.provider;

import com.nicolasholanda.notification.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.concurrent.ThreadLocalRandom;

abstract class SimulatedProvider implements ChannelProvider {

    private static final Logger log = LoggerFactory.getLogger(SimulatedProvider.class);

    private final AppProperties.Provider settings;

    protected SimulatedProvider(AppProperties properties) {
        this.settings = properties.provider();
    }

    @Override
    public void send(String destination, String title, String body) {
        validate(destination);
        simulateLatency();

        BigDecimal roll = BigDecimal.valueOf(ThreadLocalRandom.current().nextDouble());
        if (roll.compareTo(settings.failureRate()) < 0) {
            throw new ProviderException(channel() + " provider is temporarily unavailable", true);
        }

        log.debug("{} delivered to {}", channel(), destination);
    }

    protected abstract void validate(String destination);

    private void simulateLatency() {
        long min = settings.minLatency().toMillis();
        long max = Math.max(min + 1, settings.maxLatency().toMillis());
        try {
            Thread.sleep(ThreadLocalRandom.current().nextLong(min, max));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProviderException("interrupted while sending", true);
        }
    }
}
