package com.connecta.backend.meta.service;

import io.micrometer.core.instrument.MeterRegistry;

/** Test helper: the count of a counter, 0 when it was never created. */
final class MeterCounts {

    private MeterCounts() {
    }

    static double of(MeterRegistry meters, String name, String... tags) {
        var counter = meters.find(name).tags(tags).counter();
        return counter == null ? 0 : counter.count();
    }
}
