package com.connecta.backend.file.service;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.connecta.backend.config.JwtProperties;
import com.connecta.backend.config.PublicUrlProperties;
import com.connecta.backend.file.domain.StoredFile;
import com.connecta.backend.file.repository.StoredFileRepository;
import com.connecta.backend.org.domain.Membership;
import com.connecta.backend.org.service.ActiveCaller;
import com.connecta.backend.org.service.member.exception.NotAMemberException;
import com.connecta.backend.org.service.TenantAccessService;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestUsers;
import com.connecta.backend.user.domain.User;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.connecta.backend.file.service.exception.PublicBaseUrlMissingException;
import com.connecta.backend.file.service.exception.StoredFileNotFoundException;

@ExtendWith(MockitoExtension.class)
class StoredFileServiceTests {
    private static final byte[] BYTES = {1, 2, 3};

    @Mock
    StoredFileRepository files;

    @Mock
    ActiveCaller activeCaller;

    @Mock
    TenantAccessService tenants;

    private final UUID organizationId = UUID.randomUUID();
    private final UUID fileId = UUID.randomUUID();
    private final StoredFileUrlSigner signer = new StoredFileUrlSigner(
            new JwtProperties("x".repeat(32), "connecta", Duration.ofMinutes(1), Duration.ofDays(1)),
            new PublicUrlProperties("", null), TestClock.FIXED);

    private StoredFileService service(String publicBaseUrl) {
        return new StoredFileService(files, new PublicUrlProperties(publicBaseUrl, null), signer, activeCaller,
                tenants);
    }

    @Nested
    class Store {
        @Test
        void savesTheBytesTypeAndNameForTheOrganizationAndReturnsTheId() {
            when(files.save(any(StoredFile.class))).thenAnswer(call -> {
                StoredFile file = call.getArgument(0);
                TestUsers.set(file, "id", fileId);
                return file;
            });

            assertEquals(fileId, service("https://api.example.com").store(organizationId, BYTES, "image/png",
                    "cat.png"));

            ArgumentCaptor<StoredFile> saved = ArgumentCaptor.forClass(StoredFile.class);
            verify(files).save(saved.capture());
            assertEquals(organizationId, saved.getValue().getOrganizationId());
            assertArrayEquals(BYTES, saved.getValue().getData());
            assertEquals(3, saved.getValue().getSizeBytes());
            assertEquals("image/png", saved.getValue().getContentType());
            assertEquals("cat.png", saved.getValue().getFileName());
        }
    }

    @Nested
    class SafeFileName {
        @Test
        void keepsOnlyTheLastPathSegment() {
            assertEquals("cat.png", StoredFileService.safeFileName("C:\\Users\\ann\\cat.png"));
            assertEquals("cat.png", StoredFileService.safeFileName("../../etc/cat.png"));
        }

        @Test
        void dropsControlCharactersSoNoHeaderCanBeInjected() {
            assertEquals("a.pdfX-Evil: 1", StoredFileService.safeFileName("a.pdf\r\nX-Evil: 1"));
        }

        @Test
        void cutsALongNameToTheColumn() {
            assertEquals(StoredFile.FILE_NAME_MAX_LENGTH, StoredFileService.safeFileName("a".repeat(400)).length());
        }

        @Test
        void aMissingOrBlankNameIsNull() {
            assertNull(StoredFileService.safeFileName(null));
            assertNull(StoredFileService.safeFileName("  "));
            assertNull(StoredFileService.safeFileName("dir/"));
        }
    }

    @Nested
    class PublicUrl {
        @Test
        void isTheSignedFilesPathUnderThePublicBaseUrl() {
            assertEquals("https://api.example.com/api/files/" + fileId + "?" + signer.signedQuery(fileId),
                    service("https://api.example.com/").publicUrl(fileId));
        }

        @Test
        void aBlankBaseUrlIsRefused() {
            assertThrows(PublicBaseUrlMissingException.class, () -> service(" ").publicUrl(fileId));
            assertThrows(PublicBaseUrlMissingException.class, () -> service(null).publicUrl(fileId));
        }
    }

    @Nested
    class Load {
        @Test
        void returnsTheOrganizationsStoredContent() {
            when(files.findByIdAndOrganizationId(fileId, organizationId)).thenReturn(Optional.of(
                    new StoredFile(organizationId, BYTES, "application/pdf", "a.pdf")));

            StoredFileContent content = service("").load(organizationId, fileId);

            assertEquals("application/pdf", content.contentType());
            assertEquals("a.pdf", content.fileName());
            assertArrayEquals(BYTES, content.bytes());
        }

        @Test
        void anUnknownIdOrAnotherOrganizationsFileIsNotFound() {
            when(files.findByIdAndOrganizationId(fileId, organizationId)).thenReturn(Optional.empty());

            assertThrows(StoredFileNotFoundException.class, () -> service("").load(organizationId, fileId));
        }
    }

    @Nested
    class LoadForMember {
        private final User caller = TestUsers.user("agent@example.com");
        private final String subject = caller.getId().toString();

        @Test
        void aMemberGetsTheOrganizationsFile() {
            when(activeCaller.load(subject)).thenReturn(caller);
            when(tenants.requireMembership(organizationId, caller.getId())).thenReturn(mock(Membership.class));
            when(files.findByIdAndOrganizationId(fileId, organizationId)).thenReturn(Optional.of(
                    new StoredFile(organizationId, BYTES, "image/png", null)));

            assertArrayEquals(BYTES, service("").loadForMember(subject, organizationId, fileId).bytes());
        }

        @Test
        void aNonMemberIsRefusedBeforeAnyFileIsRead() {
            when(activeCaller.load(subject)).thenReturn(caller);
            when(tenants.requireMembership(organizationId, caller.getId())).thenThrow(new NotAMemberException());

            assertThrows(NotAMemberException.class,
                    () -> service("").loadForMember(subject, organizationId, fileId));
            verifyNoInteractions(files);
        }
    }

    @Nested
    class LoadSigned {
        private String param(String query, String name) {
            for (String pair : query.split("&")) {
                if (pair.startsWith(name + "=")) {
                    return pair.substring(name.length() + 1);
                }
            }
            throw new AssertionError(name);
        }

        @Test
        void aValidSignatureGetsTheFileWithoutAnOrganization() {
            String query = signer.signedQuery(fileId);
            when(files.findById(fileId)).thenReturn(Optional.of(new StoredFile(organizationId, BYTES, "image/png",
                    null)));

            assertArrayEquals(BYTES, service("").loadSigned(fileId, param(query, "expires"),
                    param(query, "signature")).bytes());
        }

        @Test
        void aMissingOrForeignSignatureIsNotFoundWithoutReadingTheFile() {
            String query = signer.signedQuery(fileId);

            assertThrows(StoredFileNotFoundException.class, () -> service("").loadSigned(fileId, null, null));
            assertThrows(StoredFileNotFoundException.class, () -> service("").loadSigned(UUID.randomUUID(),
                    param(query, "expires"), param(query, "signature")));
            verify(files, never()).findById(any());
        }

        @Test
        void aValidSignatureForADeletedFileIsNotFound() {
            String query = signer.signedQuery(fileId);
            when(files.findById(fileId)).thenReturn(Optional.empty());

            assertThrows(StoredFileNotFoundException.class, () -> service("").loadSigned(fileId,
                    param(query, "expires"), param(query, "signature")));
        }
    }

    @Nested
    class FileIdOf {
        @Test
        void readsTheIdFromAnUnsignedOrSignedLinkOnAnyHost() {
            assertEquals(Optional.of(fileId),
                    StoredFileService.fileIdOf("https://api.example.com/api/files/" + fileId));
            assertEquals(Optional.of(fileId),
                    StoredFileService.fileIdOf("http://tunnel.dev/api/files/" + fileId + "?expires=1&signature=x"));
        }

        @Test
        void anyOtherUrlHasNoId() {
            assertTrue(StoredFileService.fileIdOf("https://scontent.fbcdn.net/v/a.jpg?oh=1").isEmpty());
            assertTrue(StoredFileService.fileIdOf("https://www.instagram.com/p/abc/").isEmpty());
            assertTrue(StoredFileService.fileIdOf("https://x.example/api/files/not-a-uuid").isEmpty());
            assertTrue(StoredFileService.fileIdOf("https://x.example/other/api/files/" + fileId).isEmpty());
            assertTrue(StoredFileService.fileIdOf(null).isEmpty());
        }
    }

    @Nested
    class Delete {
        @Test
        void deletesScopedToTheOrganization() {
            service("").delete(organizationId, fileId);

            verify(files).deleteByIdAndOrganizationId(fileId, organizationId);
        }
    }
}
