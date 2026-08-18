package com.nicolasholanda.notification.provider;

import com.nicolasholanda.notification.config.AppProperties;
import com.nicolasholanda.notification.domain.Channel;
import org.springframework.stereotype.Component;

@Component
public class SimulatedPushProvider extends SimulatedProvider {

    private static final int MIN_TOKEN_LENGTH = 16;

    public SimulatedPushProvider(AppProperties properties) {
        super(properties);
    }

    @Override
    public Channel channel() {
        return Channel.PUSH;
    }

    @Override
    protected void validate(String destination) {
        if (destination.length() < MIN_TOKEN_LENGTH) {
            throw new ProviderException("device token is not registered: " + destination, false);
        }
    }
}
