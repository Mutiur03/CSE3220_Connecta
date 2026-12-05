package com.connecta.backend.meta.service.graph.exception;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.ResourceAccessException;

class ScrubbedCauseExceptionTests {
    @Test
    void theQueryStringIsRemovedFromTheMessage() {
        String message = ScrubbedCauseException
                .scrub("I/O error on GET request for \"https://graph.facebook.com/v27.0/me?access_token=abc123\": reset");

        assertFalse(message.contains("abc123"));
        assertTrue(message.contains("https://graph.facebook.com/v27.0/me"));
        assertTrue(message.endsWith("\": reset"));
    }

    @Test
    void aCredentialParameterWithoutAUrlIsRemoved() {
        String message = ScrubbedCauseException.scrub("bad body client_secret=s3cret&x=1");

        assertFalse(message.contains("s3cret"));
    }

    @Test
    void everyCauseInTheChainIsScrubbedAndTheClassNameAndStackAreKept() {
        IOException inner = new IOException("failed for https://h/p?access_token=inner-token");
        ResourceAccessException outer = new ResourceAccessException("I/O error on GET request for \"https://h/p?"
                + "access_token=outer-token\"", inner);

        Throwable scrubbed = ScrubbedCauseException.of(outer);

        assertFalse(scrubbed.getMessage().contains("outer-token"));
        assertTrue(scrubbed.getMessage().startsWith(ResourceAccessException.class.getName()));
        assertFalse(scrubbed.getCause().getMessage().contains("inner-token"));
        assertTrue(scrubbed.getCause().getMessage().startsWith(IOException.class.getName()));
        assertEquals(outer.getStackTrace().length, scrubbed.getStackTrace().length);
    }

    @Test
    void nullStaysNull() {
        assertNull(ScrubbedCauseException.of(null));
        assertNull(ScrubbedCauseException.scrub(null));
    }
}
