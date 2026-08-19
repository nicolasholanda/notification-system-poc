package com.nicolasholanda.notification.controller;

import com.nicolasholanda.notification.domain.Notification;
import com.nicolasholanda.notification.dto.CreateNotificationRequest;
import com.nicolasholanda.notification.dto.NotificationResponse;
import com.nicolasholanda.notification.service.NotificationService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<NotificationResponse> submit(@Valid @RequestBody CreateNotificationRequest request) {
        Notification notification = service.submit(
                request.recipientId(),
                request.eventType(),
                request.title(),
                request.body(),
                request.channels());

        return ResponseEntity
                .accepted()
                .location(URI.create("/api/v1/notifications/" + notification.getId()))
                .body(NotificationResponse.from(notification));
    }

    @GetMapping("/{id}")
    public NotificationResponse get(@PathVariable UUID id) {
        return NotificationResponse.from(service.find(id));
    }

    @GetMapping("/stats")
    public Map<String, Long> stats() {
        return Map.of("pendingOutbox", service.pendingOutboxSize());
    }
}
