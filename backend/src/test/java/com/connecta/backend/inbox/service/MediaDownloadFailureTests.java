package com.connecta.backend.inbox.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** Which download failures give the copy up for good and which are retried by the sweep. */
class MediaDownloadFailureTests {

    @ParameterizedTest
    @EnumSource(names = {"INVALID_URL", "NOT_HTTPS", "HOST_NOT_ALLOWED", "TOO_LARGE", "EMPTY"})
    void aFailureOfTheLinkOrTheFileItselfIsPermanent(MediaDownloadFailure reason) {
        assertTrue(reason.isPermanent());
    }

    @ParameterizedTest
    @EnumSource(names = {"UNRESOLVABLE_HOST", "PRIVATE_ADDRESS", "TOO_MANY_REDIRECTS", "HTTP_ERROR", "NETWORK"})
    void aFailureThatDependsOnTheNetworkOrMetaIsRetried(MediaDownloadFailure reason) {
        assertFalse(reason.isPermanent());
    }
}
