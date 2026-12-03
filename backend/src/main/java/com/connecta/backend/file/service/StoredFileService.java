package com.connecta.backend.file.service;

import com.connecta.backend.config.PublicUrlProperties;
import com.connecta.backend.file.domain.StoredFile;
import com.connecta.backend.file.repository.StoredFileRepository;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.org.service.TenantAccessService;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores files in PostgreSQL. Members of the owning organization read them through the authenticated, org-scoped
 * route; an outside system such as Meta gets a short-lived signed link ({@code /api/files/{id}?expires&signature}).
 * Reusable by any feature: it knows nothing about messages. Callers validate type and size first; this class only
 * keeps the bytes, the declared type and a safe file name.
 */
@Service
@RequiredArgsConstructor
public class StoredFileService {

    static final String FILES_PATH = "/api/files/";

    /** A link to the public files endpoint on any host: older rows stored it unsigned, newer ones signed. */
    private static final Pattern FILE_URL = Pattern.compile(
            "^https?://[^/?#]+" + FILES_PATH + "([0-9a-fA-F-]{36})(?:[?#].*)?$");

    private final StoredFileRepository files;
    private final PublicUrlProperties publicUrls;
    private final StoredFileUrlSigner signer;
    private final ActiveCaller activeCaller;
    private final TenantAccessService tenants;

    /** Stores the bytes for the organization and returns the new file's id. */
    @Transactional
    public UUID store(UUID organizationId, byte[] bytes, String contentType, String fileName) {
        return files.save(new StoredFile(organizationId, bytes, contentType, safeFileName(fileName))).getId();
    }

    /**
     * The absolute, signed URL of the file, readable without a token until it expires (app.signed-file-url-ttl).
     *
     * @throws PublicBaseUrlMissingException PUBLIC_BASE_URL is not set, so no outside system could fetch it
     */
    public String publicUrl(UUID id) {
        String base = publicUrls.baseUrl();
        if (base.isEmpty()) {
            throw new PublicBaseUrlMissingException();
        }
        return base + FILES_PATH + id + "?" + signer.signedQuery(id);
    }

    /**
     * The file for a member of its organization. A non-member, a removed member and another organization's file
     * all look like a missing file.
     *
     * @throws com.connecta.backend.org.service.NotAMemberException the caller is not a member (404)
     * @throws StoredFileNotFoundException the organization has no file with this id
     */
    @Transactional(readOnly = true)
    public StoredFileContent loadForMember(String subject, UUID organizationId, UUID id) {
        tenants.requireMembership(organizationId, activeCaller.load(subject).getId());
        return load(organizationId, id);
    }

    /**
     * The organization's file.
     *
     * @throws StoredFileNotFoundException the organization has no file with this id
     */
    @Transactional(readOnly = true)
    public StoredFileContent load(UUID organizationId, UUID id) {
        return files.findByIdAndOrganizationId(id, organizationId).map(StoredFileService::content)
                .orElseThrow(StoredFileNotFoundException::new);
    }

    /**
     * The file behind a signed link from {@link #publicUrl}. A missing, expired or tampered signature looks like a
     * missing file, so the endpoint reveals nothing about which ids exist.
     *
     * @throws StoredFileNotFoundException the signature does not hold, or no file has this id
     */
    @Transactional(readOnly = true)
    public StoredFileContent loadSigned(UUID id, String expires, String signature) {
        if (!signer.isValid(id, expires, signature)) {
            throw new StoredFileNotFoundException();
        }
        return files.findById(id).map(StoredFileService::content).orElseThrow(StoredFileNotFoundException::new);
    }

    /** The stored file id inside a link to the public files endpoint, empty for any other URL (Meta's CDN). */
    public static Optional<UUID> fileIdOf(String url) {
        Matcher match = url == null ? null : FILE_URL.matcher(url);
        if (match == null || !match.matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(match.group(1)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** Deletes the organization's file. Another organization's id, or an unknown one, deletes nothing. */
    @Transactional
    public void delete(UUID organizationId, UUID id) {
        files.deleteByIdAndOrganizationId(id, organizationId);
    }

    private static StoredFileContent content(StoredFile file) {
        return new StoredFileContent(file.getContentType(), file.getFileName(), file.getData());
    }

    /** The last path segment without control characters, cut to the column; null when nothing is left. */
    public static String safeFileName(String fileName) {
        if (fileName == null) {
            return null;
        }
        String name = fileName.substring(Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\')) + 1)
                .replaceAll("\\p{Cntrl}", "").strip();
        if (name.isEmpty()) {
            return null;
        }
        return name.length() <= StoredFile.FILE_NAME_MAX_LENGTH ? name
                : name.substring(0, StoredFile.FILE_NAME_MAX_LENGTH);
    }
}
