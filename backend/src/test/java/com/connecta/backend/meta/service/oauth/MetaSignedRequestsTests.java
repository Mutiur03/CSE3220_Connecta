package com.connecta.backend.meta.service.oauth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.connecta.backend.config.InstagramProperties;
import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.service.graph.exception.MetaNotConfiguredException;
import com.connecta.backend.meta.service.oauth.MetaSignedRequests.ConfirmationCode;
import com.connecta.backend.meta.service.oauth.MetaSignedRequests.SignedRequest;
import com.connecta.backend.meta.service.oauth.exception.InvalidSignedRequestException;
import com.connecta.backend.support.TestClock;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class MetaSignedRequestsTests {
    static final String FB_SECRET = "fb-secret";
    static final String IG_SECRET = "ig-secret";

    private final MetaSignedRequests signer = signer(FB_SECRET, IG_SECRET);

    private static MetaSignedRequests signer(String fbSecret, String igSecret) {
        return new MetaSignedRequests(new MetaProperties("app", fbSecret, null, "config", "https://api.example.com",
                null), new InstagramProperties("ig-app", igSecret), JsonMapper.builder().build());
    }

    static String signedRequest(String secret, String payloadJson) {
        Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
        String payload = base64.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return base64.encodeToString(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8))) + "." + payload;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    static String payload(String userId) {
        return "{\"algorithm\":\"HMAC-SHA256\",\"issued_at\":1764600000,\"user_id\":\"" + userId + "\"}";
    }

    @Nested
    class Verify {
        @Test
        void theFacebookSecretNamesAFacebookUser() {
            SignedRequest request = signer.verify(signedRequest(FB_SECRET, payload("fb-user")));

            assertEquals(new SignedRequest(Channel.MESSENGER, "fb-user"), request);
        }

        @Test
        void theInstagramSecretNamesAnInstagramUser() {
            SignedRequest request = signer.verify(signedRequest(IG_SECRET, payload("17841")));

            assertEquals(new SignedRequest(Channel.INSTAGRAM, "17841"), request);
        }

        @Test
        void anotherSecretIsRefused() {
            assertThrows(InvalidSignedRequestException.class,
                    () -> signer.verify(signedRequest("someone-else", payload("fb-user"))));
        }

        @Test
        void anAlteredPayloadIsRefused() {
            String valid = signedRequest(FB_SECRET, payload("fb-user"));
            String forged = valid.substring(0, valid.indexOf('.') + 1)
                    + Base64.getUrlEncoder().withoutPadding().encodeToString(payload("victim").getBytes(StandardCharsets.UTF_8));

            assertThrows(InvalidSignedRequestException.class, () -> signer.verify(forged));
        }

        @Test
        void aValueWithoutTwoPartsIsRefused() {
            assertThrows(InvalidSignedRequestException.class, () -> signer.verify("not-signed"));
            assertThrows(InvalidSignedRequestException.class, () -> signer.verify(null));
        }

        @Test
        void aSignedPayloadWithoutAUserIsRefused() {
            assertThrows(InvalidSignedRequestException.class,
                    () -> signer.verify(signedRequest(FB_SECRET, "{\"algorithm\":\"HMAC-SHA256\"}")));
        }

        @Test
        void aSignedPayloadWithAnotherAlgorithmIsRefused() {
            assertThrows(InvalidSignedRequestException.class, () -> signer.verify(
                    signedRequest(FB_SECRET, "{\"algorithm\":\"none\",\"user_id\":\"fb-user\"}")));
        }

        @Test
        void withoutAnyAppSecretNothingIsAccepted() {
            MetaSignedRequests unconfigured = signer(null, " ");

            assertThrows(MetaNotConfiguredException.class,
                    () -> unconfigured.verify(signedRequest(FB_SECRET, payload("fb-user"))));
        }
    }

    @Nested
    class ConfirmationCodes {
        @Test
        void anIssuedCodeIsReadBackWithItsTime() {
            ConfirmationCode code = signer.issueCode(Channel.INSTAGRAM, TestClock.NOW);

            assertEquals(code, signer.readCode(code.code()).orElseThrow());
        }

        @Test
        void twoCodesAreDifferent() {
            assertTrue(!signer.issueCode(Channel.MESSENGER, TestClock.NOW).code()
                    .equals(signer.issueCode(Channel.MESSENGER, TestClock.NOW).code()));
        }

        @Test
        void anAlteredOrUnknownCodeIsNotFound() {
            String code = signer.issueCode(Channel.MESSENGER, TestClock.NOW).code();

            assertTrue(signer.readCode(code + "x").isEmpty());
            assertTrue(signer.readCode("abc.def").isEmpty());
            assertTrue(signer.readCode("nonsense").isEmpty());
        }
    }
}
