package com.connecta.backend.file.service;

import com.connecta.backend.config.PublicUrlProperties;
import com.connecta.backend.file.domain.StoredFile;
import com.connecta.backend.file.repository.StoredFileRepository;
import com.connecta.backend.file.service.exception.PublicBaseUrlMissingException;
import com.connecta.backend.file.service.exception.StoredFileNotFoundException;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.org.service.TenantAccessService;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class StoredFileService {
    static final String FILES_PATH = "/api/files/";

    private static final Pattern FILE_URL = Pattern.compile(
            "^https?://[^/?#]+" + FILES_PATH + "([0-9a-fA-F-]{36})(?:[?#].*)?$");

    private final StoredFileRepository files;
    private final PublicUrlProperties publicUrls;
    private final StoredFileUrlSigner signer;
    private final ActiveCaller activeCaller;
    private final TenantAccessService tenants;

    @Transactional
    public UUID store(UUID organizationId, byte[] bytes, String contentType, String fileName) {
        return files.save(new StoredFile(organizationId, bytes, contentType, safeFileName(fileName))).getId();
    }

    public String publicUrl(UUID id) {
        String base = publicUrls.baseUrl();
        if (base.isEmpty()) {
            throw new PublicBaseUrlMissingException();
        }
        return base + FILES_PATH + id + "?" + signer.signedQuery(id);
    }

    @Transactional(readOnly = true)
    public StoredFileContent loadForMember(String subject, UUID organizationId, UUID id) {
        tenants.requireMembership(organizationId, activeCaller.load(subject).getId());
        return load(organizationId, id);
    }

    @Transactional(readOnly = true)
    public StoredFileContent load(UUID organizationId, UUID id) {
        return files.findByIdAndOrganizationId(id, organizationId).map(StoredFileService::content)
                .orElseThrow(StoredFileNotFoundException::new);
    }

    @Transactional(readOnly = true)
    public StoredFileContent loadSigned(UUID id, String expires, String signature) {
        if (!signer.isValid(id, expires, signature)) {
            throw new StoredFileNotFoundException();
        }
        return files.findById(id).map(StoredFileService::content).orElseThrow(StoredFileNotFoundException::new);
    }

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

    @Transactional
    public void delete(UUID organizationId, UUID id) {
        files.deleteByIdAndOrganizationId(id, organizationId);
    }

    private static StoredFileContent content(StoredFile file) {
        return new StoredFileContent(file.getContentType(), file.getFileName(), file.getData());
    }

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
