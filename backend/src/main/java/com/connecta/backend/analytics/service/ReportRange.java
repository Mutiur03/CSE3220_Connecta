package com.connecta.backend.analytics.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

public record ReportRange(LocalDate from, LocalDate to, ZoneId zone) {
    public static final int DEFAULT_DAYS = 30;
    public static final int MAX_DAYS = 366;
    public static final ZoneId DEFAULT_ZONE = ZoneId.of("UTC");

    public ReportRange {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(zone, "zone");
        if (from.isAfter(to)) {
            throw new InvalidReportRangeException("'from' must not be after 'to'");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
            throw new InvalidReportRangeException("The range must not be longer than " + MAX_DAYS + " days");
        }
    }

    public static ReportRange of(LocalDate from, LocalDate to, String zone, Clock clock) {
        ZoneId zoneId = parseZone(zone);
        LocalDate end = to != null ? to : LocalDate.now(clock.withZone(zoneId));
        LocalDate start = from != null ? from : end.minusDays(DEFAULT_DAYS - 1L);
        return new ReportRange(start, end, zoneId);
    }

    public Instant start() {
        return from.atStartOfDay(zone).toInstant();
    }

    public Instant end() {
        return to.plusDays(1).atStartOfDay(zone).toInstant();
    }

    private static ZoneId parseZone(String zone) {
        if (zone == null || zone.isBlank()) {
            return DEFAULT_ZONE;
        }
        if (!ZoneId.getAvailableZoneIds().contains(zone)) {
            throw new InvalidReportRangeException("Unknown time zone: use an IANA zone id such as Asia/Dhaka");
        }
        return ZoneId.of(zone);
    }
}
