package com.nicolasholanda.notification.exception;

public class RecipientNotFoundException extends RuntimeException {

    private final String recipientId;

    public RecipientNotFoundException(String recipientId) {
        super("recipient has no enabled channel: " + recipientId);
        this.recipientId = recipientId;
    }

    public String getRecipientId() {
        return recipientId;
    }
}
