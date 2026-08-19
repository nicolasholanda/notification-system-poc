package com.nicolasholanda.notification.controller;

import com.nicolasholanda.notification.domain.Channel;
import com.nicolasholanda.notification.dto.PreferenceResponse;
import com.nicolasholanda.notification.dto.UpsertPreferenceRequest;
import com.nicolasholanda.notification.service.NotificationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/recipients/{recipientId}/preferences")
public class PreferenceController {

    private final NotificationService service;

    public PreferenceController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    public List<PreferenceResponse> list(@PathVariable String recipientId) {
        return service.preferencesOf(recipientId).stream()
                .map(PreferenceResponse::from)
                .toList();
    }

    @PutMapping("/{channel}")
    public PreferenceResponse upsert(@PathVariable String recipientId,
                                     @PathVariable Channel channel,
                                     @Valid @RequestBody UpsertPreferenceRequest request) {
        return PreferenceResponse.from(
                service.upsertPreference(recipientId, channel, request.destination(), request.enabled()));
    }
}
