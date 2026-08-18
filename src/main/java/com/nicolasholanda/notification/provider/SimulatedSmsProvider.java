package com.nicolasholanda.notification.provider;

import com.nicolasholanda.notification.config.AppProperties;
import com.nicolasholanda.notification.domain.Channel;
import org.springframework.stereotype.Component;

@Component
public class SimulatedSmsProvider extends SimulatedProvider {

    public SimulatedSmsProvider(AppProperties properties) {
        super(properties);
    }

    @Override
    public Channel channel() {
        return Channel.SMS;
    }

    @Override
    protected void validate(String destination) {
        String digits = destination.startsWith("+") ? destination.substring(1) : destination;
        if (digits.length() < 8 || !digits.chars().allMatch(Character::isDigit)) {
            throw new ProviderException("not a deliverable phone number: " + destination, false);
        }
    }
}
