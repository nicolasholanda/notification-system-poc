package com.nicolasholanda.notification.provider;

import com.nicolasholanda.notification.domain.Channel;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class ChannelProviderRegistry {

    private final Map<Channel, ChannelProvider> providers = new EnumMap<>(Channel.class);

    public ChannelProviderRegistry(List<ChannelProvider> discovered) {
        for (ChannelProvider provider : discovered) {
            ChannelProvider previous = providers.put(provider.channel(), provider);
            if (previous != null) {
                throw new IllegalStateException("more than one provider registered for " + provider.channel());
            }
        }
    }

    public ChannelProvider get(Channel channel) {
        ChannelProvider provider = providers.get(channel);
        if (provider == null) {
            throw new ProviderException("no provider registered for channel " + channel, false);
        }
        return provider;
    }

    public Set<Channel> supportedChannels() {
        return Set.copyOf(providers.keySet());
    }
}
