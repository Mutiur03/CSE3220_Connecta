package com.connecta.backend.file.service;

import com.connecta.backend.config.JwtProperties;
import com.connecta.backend.config.PublicUrlProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Signs the short-lived link an outside system (Meta) uses to fetch a stored file, the same idea as
 * {@code OAuthStateSigner}: the query is {@code expires=<epochSeconds>&signature=<base64url HMAC-SHA256 of
 * "id|expires">}. The key is derived from JWT_SECRET with a fixed label, so no extra secret has to be deployed and
 * a file signature can never stand in for a token signature. Rotating JWT_SECRET only ends links still open.
 */
@Component
public class StoredFileUrlSigner {

    static final String EXPIRES_PARAM = "expires";
    static final String SIGNATURE_PARAM = "signature";

    private static final String HMAC = "HmacSHA256";
    private static final String KEY_LABEL = "connecta:stored-file-url:v1";
    private static final String SEPARATOR = "|";

    private final byte[] key;
    private final Duration ttl;
    private final Clock clock;

    public StoredFileUrlSigner(JwtProperties jwt, PublicUrlProperties urls, Clock clock) {
        this.key = hmac(jwt.secret().getBytes(StandardCharsets.UTF_8), KEY_LABEL);
        this.ttl = urls.signedFileUrlTtl();
        this.clock = clock;
    }

    /** The query string (without "?") that lets anyone read the file until the TTL has passed. */
    public String signedQuery(UUID id) {
        long expires = clock.instant().plus(ttl).getEpochSecond();
        return EXPIRES_PARAM + "=" + expires + "&" + SIGNATURE_PARAM + "=" + signature(id, expires);
    }

    /** True only for an unexpired link this server signed for this id. Missing or malformed parts are false. */
    public boolean isValid(UUID id, String expires, String signature) {
        if (expires == null || signature == null) {
            return false;
        }
        long expiresAt;
        try {
            expiresAt = Long.parseLong(expires);
        } catch (NumberFormatException e) {
            return false;
        }
        return clock.instant().getEpochSecond() < expiresAt && MessageDigest.isEqual(
                signature(id, expiresAt).getBytes(StandardCharsets.US_ASCII),
                signature.getBytes(StandardCharsets.US_ASCII));
    }

    private String signature(UUID id, long expires) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(hmac(key, id + SEPARATOR + expires));
    }

    private static byte[] hmac(byte[] key, String message) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(key, HMAC));
            return mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Stored file URL signing failed", e);
        }
    }
}
