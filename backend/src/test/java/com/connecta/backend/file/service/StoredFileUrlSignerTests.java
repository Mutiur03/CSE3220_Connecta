package com.connecta.backend.file.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.connecta.backend.config.JwtProperties;
import com.connecta.backend.config.PublicUrlProperties;
import com.connecta.backend.support.MutableClock;
import com.connecta.backend.support.TestClock;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class StoredFileUrlSignerTests {

    private static final JwtProperties JWT = new JwtProperties("s".repeat(32), "connecta", Duration.ofMinutes(1),
            Duration.ofDays(1));
    private static final Duration TTL = Duration.ofMinutes(30);

    private final UUID fileId = UUID.randomUUID();
    private final MutableClock clock = new MutableClock(TestClock.NOW);
    private final StoredFileUrlSigner signer = new StoredFileUrlSigner(JWT, new PublicUrlProperties("", TTL), clock);

    private static String param(String query, String name) {
        for (String pair : query.split("&")) {
            if (pair.startsWith(name + "=")) {
                return pair.substring(name.length() + 1);
            }
        }
        throw new AssertionError(name);
    }

    private boolean accepts(UUID id, String query) {
        return signer.isValid(id, param(query, "expires"), param(query, "signature"));
    }

    @Nested
    class SignedQuery {

        @Test
        void expiresAfterTheConfiguredTtl() {
            assertEquals(String.valueOf(TestClock.NOW.plus(TTL).getEpochSecond()),
                    param(signer.signedQuery(fileId), "expires"));
        }

        @Test
        void aMissingTtlFallsBackToOneHour() {
            StoredFileUrlSigner defaults = new StoredFileUrlSigner(JWT, new PublicUrlProperties("", null), clock);

            assertEquals(String.valueOf(TestClock.NOW.plus(Duration.ofHours(1)).getEpochSecond()),
                    param(defaults.signedQuery(fileId), "expires"));
        }

        @Test
        void aDifferentJwtSecretGivesADifferentSignature() {
            StoredFileUrlSigner other = new StoredFileUrlSigner(new JwtProperties("t".repeat(32), "connecta",
                    Duration.ofMinutes(1), Duration.ofDays(1)), new PublicUrlProperties("", TTL), clock);

            assertNotEquals(signer.signedQuery(fileId), other.signedQuery(fileId));
        }
    }

    @Nested
    class IsValid {

        @Test
        void acceptsItsOwnLinkUntilItExpires() {
            String query = signer.signedQuery(fileId);

            assertTrue(accepts(fileId, query));
            clock.advance(TTL.minusSeconds(1));
            assertTrue(accepts(fileId, query));
            clock.advance(Duration.ofSeconds(1));
            assertFalse(accepts(fileId, query));
        }

        @Test
        void refusesALinkForAnotherFile() {
            assertFalse(accepts(UUID.randomUUID(), signer.signedQuery(fileId)));
        }

        @Test
        void refusesATamperedExpiryOrSignature() {
            String query = signer.signedQuery(fileId);
            String signature = param(query, "signature");
            long expires = Long.parseLong(param(query, "expires"));

            assertFalse(signer.isValid(fileId, String.valueOf(expires + 3600), signature));
            assertFalse(signer.isValid(fileId, String.valueOf(expires),
                    (signature.charAt(0) == 'A' ? "B" : "A") + signature.substring(1)));
        }

        @Test
        void refusesMissingOrMalformedParts() {
            String query = signer.signedQuery(fileId);

            assertFalse(signer.isValid(fileId, null, param(query, "signature")));
            assertFalse(signer.isValid(fileId, param(query, "expires"), null));
            assertFalse(signer.isValid(fileId, "soon", param(query, "signature")));
        }
    }
}
