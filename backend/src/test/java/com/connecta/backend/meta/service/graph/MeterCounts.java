package com.connecta.backend.meta.service.graph;

import io.micrometer.core.instrument.MeterRegistry;

public final class MeterCounts {
    private MeterCounts() {
    }

    public static double of(MeterRegistry meters, String name, String... tags) {
        var counter = meters.find(name).tags(tags).counter();
        return counter == null ? 0 : counter.count();
    }
}
