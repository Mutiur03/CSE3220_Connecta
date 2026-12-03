package com.connecta.backend.meta.service;

import java.util.UUID;

/** Published inside the intake transaction once a webhook event is stored; the broker publish waits for the commit. */
public record WebhookEventStored(UUID eventId) {
}
