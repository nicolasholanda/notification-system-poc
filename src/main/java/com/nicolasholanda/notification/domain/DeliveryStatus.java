package com.nicolasholanda.notification.domain;

public enum DeliveryStatus {
    PENDING,
    IN_FLIGHT,
    DELIVERED,
    RETRYING,
    FAILED,
    SKIPPED;

    public boolean isTerminal() {
        return this == DELIVERED || this == FAILED || this == SKIPPED;
    }
}
