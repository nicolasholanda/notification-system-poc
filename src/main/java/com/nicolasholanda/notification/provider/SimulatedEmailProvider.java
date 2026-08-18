package com.nicolasholanda.notification.provider;

import com.nicolasholanda.notification.config.AppProperties;
import com.nicolasholanda.notification.domain.Channel;
import org.springframework.stereotype.Component;

@Component
public class SimulatedEmailProvider extends SimulatedProvider {

    public SimulatedEmailProvider(AppProperties properties) {
        super(properties);
    }

    @Override
    public Channel channel() {
        return Channel.EMAIL;
    }

    @Override
    protected void validate(String destination) {
        int at = destination.indexOf('@');
        if (at <= 0 || at == destination.length() - 1 || destination.indexOf('.', at) < 0) {
            throw new ProviderException("not a deliverable email address: " + destination, false);
        }
    }
}
