package com.connecta.backend.meta.service.webhook;

import com.connecta.backend.inbox.domain.AttachmentKind;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Optional;

public record NormalizedAttachment(AttachmentKind kind, String url, String fileName, String contentType) {
    public static final String SHARED_POST = "Shared post";

    public static Optional<NormalizedAttachment> of(AttachmentKind kind, String url, String fileName,
            String contentType) {
        if (!isWebUrl(url)) {
            return Optional.empty();
        }
        return Optional.of(new NormalizedAttachment(kind, url, blankToNull(fileName), blankToNull(contentType)));
    }

    public static Optional<NormalizedAttachment> link(String url, String title) {
        return of(AttachmentKind.LINK, url, title, null);
    }

    public String label() {
        return titled() ? "[" + fileName + "]" : kind.label();
    }

    private boolean titled() {
        return fileName != null && (kind == AttachmentKind.LINK || SHARED_POST.equals(fileName));
    }

    private static boolean isWebUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }
        try {
            URI uri = new URI(url);
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null;
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
