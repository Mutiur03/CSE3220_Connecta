package com.connecta.backend.meta.service;

import io.micrometer.core.instrument.MeterRegistry;

final class MeterCounts {
    private MeterCounts() {
    }

    static double of(MeterRegistry meters, String name, String... tags) {
        var counter = meters.find(name).tags(tags).counter();
        return counter == null ? 0 : counter.count();
    }
}
