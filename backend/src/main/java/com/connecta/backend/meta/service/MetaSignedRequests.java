package com.connecta.backend.meta.service;

import com.connecta.backend.config.InstagramProperties;
import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.inbox.domain.Channel;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * The app-secret signatures of Meta's user callbacks (deauthorize and data deletion).
 *
 * <p>A signed_request is "signature.payload": both base64url, the signature an HMAC-SHA256 of the encoded payload
 * keyed with the app secret, the payload JSON with {@code algorithm} and {@code user_id}. The Facebook app and the
 * Instagram app each sign with their own secret, and their user ids are different namespaces, so the secret that
 * verifies the request also says which product's user it names. One callback URL then serves both apps.
 *
 * <p>Deletion confirmation codes are signed the same way ("issuedAt|nonce" plus its HMAC), so the status endpoint
 * can recognise a code it issued without storing anything about a user who asked to be deleted.
 */
@Component
public class MetaSignedRequests {

    private static final String HMAC = "HmacSHA256";
    private static final String ALGORITHM = "HMAC-SHA256";
    private static final String SEPARATOR = "|";
    private static final int NONCE_BYTES = 12;

    private final MetaProperties meta;
    private final InstagramProperties instagram;
    private final ObjectMapper json;
    private final SecureRandom random = new SecureRandom();

    public MetaSignedRequests(MetaProperties meta, InstagramProperties instagram, ObjectMapper json) {
        this.meta = meta;
        this.instagram = instagram;
        this.json = json;
    }

    /** The product and Meta user a verified signed_request names. */
    public record SignedRequest(Channel product, String userId) {
    }

    /** A confirmation code this server issued, and when. */
    public record ConfirmationCode(String code, Instant issuedAt) {
    }

    /**
     * Verifies the signed_request against both app secrets.
     *
     * @throws InvalidSignedRequestException when it is malformed, names no user or matches neither secret
     * @throws MetaNotConfiguredException when neither app secret is set (fails closed)
     */
    public SignedRequest verify(String signedRequest) {
        String[] parts = signedRequest == null ? new String[0] : signedRequest.split("\\.", -1);
        if (parts.length != 2) {
            throw new InvalidSignedRequestException();
        }
        Channel product = productSigning(parts[1], decode(parts[0]))
                .orElseThrow(InvalidSignedRequestException::new);
        JsonNode payload = parse(decode(parts[1]));
        String userId = payload.path("user_id").asString("");
        if (!ALGORITHM.equalsIgnoreCase(payload.path("algorithm").asString("")) || userId.isBlank()) {
            throw new InvalidSignedRequestException();
        }
        return new SignedRequest(product, userId);
    }

    /** A new confirmation code signed with the product's app secret. */
    public ConfirmationCode issueCode(Channel product, Instant now) {
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        String payload = encode((now.getEpochSecond() + SEPARATOR + encode(nonce)).getBytes(StandardCharsets.UTF_8));
        return new ConfirmationCode(payload + "." + encode(hmac(secrets().get(product), payload)), now);
    }

    /** The code with its issue time when this server signed it; empty for any other value. */
    public Optional<ConfirmationCode> readCode(String code) {
        String[] parts = code == null ? new String[0] : code.split("\\.", -1);
        if (parts.length != 2 || productSigning(parts[0], decode(parts[1])).isEmpty()) {
            return Optional.empty();
        }
        String[] fields = new String(decode(parts[0]), StandardCharsets.UTF_8).split("\\|", -1);
        try {
            return Optional.of(new ConfirmationCode(code, Instant.ofEpochSecond(Long.parseLong(fields[0]))));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** The product whose secret produced {@code signature} over {@code signed}, if any. */
    private Optional<Channel> productSigning(String signed, byte[] signature) {
        return secrets().entrySet().stream()
                .filter(secret -> MessageDigest.isEqual(hmac(secret.getValue(), signed), signature))
                .map(Map.Entry::getKey)
                .findFirst();
    }

    private Map<Channel, String> secrets() {
        Map<Channel, String> secrets = new LinkedHashMap<>();
        if (notBlank(meta.appSecret())) {
            secrets.put(Channel.MESSENGER, meta.appSecret());
        }
        if (notBlank(instagram.appSecret())) {
            secrets.put(Channel.INSTAGRAM, instagram.appSecret());
        }
        if (secrets.isEmpty()) {
            throw new MetaNotConfiguredException();
        }
        return secrets;
    }

    private JsonNode parse(byte[] payload) {
        try {
            return json.readTree(payload);
        } catch (JacksonException e) {
            throw new InvalidSignedRequestException();
        }
    }

    private static byte[] hmac(String secret, String data) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Signed request check failed", e);
        }
    }

    /** Meta pads some values and not others; a value that is not base64url decodes to nothing, which never matches. */
    private static byte[] decode(String value) {
        try {
            return Base64.getUrlDecoder().decode(value);
        } catch (IllegalArgumentException e) {
            return new byte[0];
        }
    }

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
