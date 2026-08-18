package com.nicolasholanda.notification.provider;

import com.nicolasholanda.notification.domain.Channel;

public interface ChannelProvider {

    Channel channel();

    void send(String destination, String title, String body);
}
