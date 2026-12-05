package com.connecta.backend.meta.controller;

import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

final class MetaCallbackRedirects {
    private MetaCallbackRedirects() {
    }

    static ResponseEntity<Void> to(String location) {
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(location)).build();
    }

    static String integrations(String frontendBase, UUID organizationId, String query) {
        return frontendBase + "/organizations/" + organizationId + "/integrations?" + query;
    }

    static String organizations(String frontendBase, String errorCode) {
        return frontendBase + "/organizations?metaError=" + errorCode;
    }
}
