package com.connecta.backend.org.service.availability;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class StaleIntervalCloser {
    private final AvailabilityIntervalService intervals;

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        intervals.closeAllStale();
    }
}
