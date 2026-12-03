package com.connecta.backend.file.controller;

import com.connecta.backend.file.service.StoredFileContent;
import com.connecta.backend.file.service.StoredFileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Two reads of a stored file, both with HTTP Range support (Spring answers a Range request on a Resource body with
 * 206 Partial Content).
 * <ul>
 * <li>Member read. Role rule: any member of the organization (ADMIN or AGENT); the URL rule in SecurityConfig is
 * "authenticated" and the service checks the membership. A non-member and another tenant's file get 404.</li>
 * <li>Signed read. Role rule: public on purpose (permit-all in SecurityConfig), because Meta fetches attachments
 * without a token. The unexpired HMAC signature is the check; without it every request is 404.</li>
 * </ul>
 */
@RestController
@Tag(name = "Files", description = "Read stored files (attachments)")
@RequiredArgsConstructor
public class StoredFileController {

    /** Short and private: a member removed from the organization must stop being served from caches soon. */
    private static final CacheControl MEMBER_CACHE = CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate();

    private final StoredFileService files;

    @Operation(summary = "Read a file of the organization (any member), with Range support",
            security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponse(responseCode = "200", description = "The bytes with their stored content type")
    @ApiResponse(responseCode = "206", description = "The requested byte range")
    @ApiResponse(responseCode = "401", description = "Missing, invalid or expired access token")
    @ApiResponse(responseCode = "404", description = "Not found, another organization's, or not a member")
    @ApiResponse(responseCode = "416", description = "The requested range is outside the file")
    @GetMapping("/api/organizations/{organizationId}/files/{fileId}")
    ResponseEntity<Resource> read(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
            @PathVariable UUID fileId) {
        return serve(files.loadForMember(jwt.getSubject(), organizationId, fileId), MEMBER_CACHE);
    }

    @Operation(summary = "Read a file through a signed, expiring link (public, used by Meta)")
    @ApiResponse(responseCode = "200", description = "The bytes with their stored content type")
    @ApiResponse(responseCode = "206", description = "The requested byte range")
    @ApiResponse(responseCode = "404", description = "Unknown id, or a missing, expired or tampered signature")
    @GetMapping("/api/files/{id}")
    ResponseEntity<Resource> readSigned(@PathVariable UUID id, @RequestParam(required = false) String expires,
            @RequestParam(required = false) String signature) {
        return serve(files.loadSigned(id, expires, signature), CacheControl.noStore());
    }

    /**
     * The bytes as a Resource, so Spring writes Content-Length, Accept-Ranges and any requested range. The file is
     * a BYTEA column, which the driver reads whole, so a range saves bandwidth, not server memory.
     */
    private static ResponseEntity<Resource> serve(StoredFileContent file, CacheControl cache) {
        ContentDisposition.Builder disposition = ContentDisposition.inline();
        if (file.fileName() != null) {
            disposition.filename(file.fileName(), StandardCharsets.UTF_8);
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(cache)
                .body(new ByteArrayResource(file.bytes()));
    }
}
