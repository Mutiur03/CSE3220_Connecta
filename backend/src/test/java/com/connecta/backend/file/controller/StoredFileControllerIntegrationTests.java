package com.connecta.backend.file.controller;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.connecta.backend.config.JwtProperties;
import com.connecta.backend.config.PublicUrlProperties;
import com.connecta.backend.file.domain.StoredFile;
import com.connecta.backend.file.repository.StoredFileRepository;
import com.connecta.backend.file.service.StoredFileUrlSigner;
import com.connecta.backend.org.domain.Membership;
import com.connecta.backend.org.repository.MembershipRepository;
import com.connecta.backend.support.MockRepositories;
import com.connecta.backend.support.TestClock;
import com.connecta.backend.support.TestTokens;
import com.connecta.backend.support.TestUsers;
import com.connecta.backend.user.domain.Roles;
import com.connecta.backend.user.domain.User;
import com.connecta.backend.user.repository.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Both reads with the real service, signer and security (repositories mocked). Member read: 401 without a token,
 * 404 for a non-member (also a removed one) and for another organization's file, 200 with safe headers, 206 for a
 * range of a 25 MB video. Signed read: no token needed, 404 for a missing, expired or tampered signature.
 */
@SpringBootTest
@AutoConfigureMockMvc
@MockRepositories
class StoredFileControllerIntegrationTests {

    private static final byte[] PDF = {'%', 'P', 'D', 'F', '-', '1'};
    private static final int VIDEO_BYTES = 25 * 1024 * 1024;

    private final UUID orgId = UUID.randomUUID();
    private final UUID fileId = UUID.randomUUID();
    private final User agent = TestUsers.user("agent@example.com", Roles.AGENT);
    private final String memberUrl = "/api/organizations/" + orgId + "/files/" + fileId;

    @Autowired
    MockMvc mvc;

    @Autowired
    JwtProperties jwt;

    @Autowired
    StoredFileUrlSigner signer;

    @Autowired
    UserRepository users;

    @Autowired
    MembershipRepository memberships;

    @Autowired
    StoredFileRepository files;

    @BeforeEach
    void setUp() {
        when(users.findById(agent.getId())).thenReturn(Optional.of(agent));
    }

    private void stores(StoredFile file) {
        when(files.findByIdAndOrganizationId(fileId, orgId)).thenReturn(Optional.of(file));
        when(files.findById(fileId)).thenReturn(Optional.of(file));
    }

    private void member() {
        when(memberships.findByOrganizationIdAndUserId(orgId, agent.getId()))
                .thenReturn(Optional.of(mock(Membership.class)));
    }

    private String bearer() {
        return TestTokens.bearer(jwt, agent);
    }

    @Nested
    class MemberRead {

        @Test
        void withoutATokenIs401() throws Exception {
            mvc.perform(get(memberUrl)).andExpect(status().isUnauthorized());
        }

        @Test
        void aMemberReadsTheBytesWithTheStoredTypeAndPrivateShortCaching() throws Exception {
            member();
            stores(new StoredFile(orgId, PDF, "application/pdf", "Rechnung März.pdf"));

            mvc.perform(get(memberUrl).header(HttpHeaders.AUTHORIZATION, bearer()))
                    .andExpect(status().isOk())
                    .andExpect(content().contentType("application/pdf"))
                    .andExpect(content().bytes(PDF))
                    .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, String.valueOf(PDF.length)))
                    .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("inline")))
                    .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                            containsString("filename*=UTF-8''Rechnung%20M%C3%A4rz.pdf")))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=300, private"));
        }

        @Test
        void aRangeOfA25MegabyteVideoIs206WithOnlyThoseBytes() throws Exception {
            byte[] video = new byte[VIDEO_BYTES];
            Arrays.fill(video, VIDEO_BYTES - 4, VIDEO_BYTES, (byte) 7);
            member();
            stores(new StoredFile(orgId, video, "video/mp4", "clip.mp4"));

            mvc.perform(get(memberUrl).header(HttpHeaders.AUTHORIZATION, bearer())
                            .header(HttpHeaders.RANGE, "bytes=" + (VIDEO_BYTES - 4) + "-"))
                    .andExpect(status().isPartialContent())
                    .andExpect(content().contentType("video/mp4"))
                    .andExpect(header().string(HttpHeaders.CONTENT_RANGE,
                            "bytes " + (VIDEO_BYTES - 4) + "-" + (VIDEO_BYTES - 1) + "/" + VIDEO_BYTES))
                    .andExpect(content().bytes(new byte[] {7, 7, 7, 7}));
        }

        @Test
        void aRangeOutsideTheFileIs416() throws Exception {
            member();
            stores(new StoredFile(orgId, PDF, "application/pdf", null));

            mvc.perform(get(memberUrl).header(HttpHeaders.AUTHORIZATION, bearer())
                            .header(HttpHeaders.RANGE, "bytes=100-200"))
                    .andExpect(status().isRequestedRangeNotSatisfiable());
        }

        @Test
        void aNonMemberOrRemovedMemberIs404AndNoFileIsRead() throws Exception {
            when(memberships.findByOrganizationIdAndUserId(orgId, agent.getId())).thenReturn(Optional.empty());

            mvc.perform(get(memberUrl).header(HttpHeaders.AUTHORIZATION, bearer()))
                    .andExpect(status().isNotFound())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
            verify(files, never()).findByIdAndOrganizationId(any(), any());
        }

        @Test
        void anotherOrganizationsFileIs404() throws Exception {
            member();
            when(files.findByIdAndOrganizationId(fileId, orgId)).thenReturn(Optional.empty());

            mvc.perform(get(memberUrl).header(HttpHeaders.AUTHORIZATION, bearer()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.detail").value("File not found"));
        }
    }

    @Nested
    class SignedRead {

        private String signedUrl() {
            return "/api/files/" + fileId + "?" + signer.signedQuery(fileId);
        }

        @Test
        void aSignedLinkServesTheFileWithoutATokenAndIsNotCached() throws Exception {
            stores(new StoredFile(orgId, PDF, "application/pdf", null));

            mvc.perform(get(signedUrl()))
                    .andExpect(status().isOk())
                    .andExpect(content().bytes(PDF))
                    .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline"))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        }

        @Test
        void aStaleAccessTokenOnTheSignedLinkIsIgnored() throws Exception {
            stores(new StoredFile(orgId, PDF, "application/pdf", null));

            mvc.perform(get(signedUrl()).header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                    .andExpect(status().isOk());
        }

        @Test
        void theBareFileLinkIs404() throws Exception {
            stores(new StoredFile(orgId, PDF, "application/pdf", null));

            mvc.perform(get("/api/files/" + fileId))
                    .andExpect(status().isNotFound())
                    .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                    .andExpect(jsonPath("$.detail").value("File not found"));
        }

        @Test
        void anExpiredLinkIs404() throws Exception {
            stores(new StoredFile(orgId, PDF, "application/pdf", null));
            Clock twoHoursAgo = Clock.fixed(TestClock.NOW.minus(Duration.ofHours(2)), ZoneOffset.UTC);
            StoredFileUrlSigner earlier = new StoredFileUrlSigner(jwt, new PublicUrlProperties("", null),
                    twoHoursAgo);

            mvc.perform(get("/api/files/" + fileId + "?" + earlier.signedQuery(fileId)))
                    .andExpect(status().isNotFound());
        }

        @Test
        void aTamperedExpiryOrALinkSignedForAnotherFileIs404() throws Exception {
            stores(new StoredFile(orgId, PDF, "application/pdf", null));
            String laterExpiry = signer.signedQuery(fileId).replaceFirst("expires=(\\d+)", "expires=9$1");

            mvc.perform(get("/api/files/" + fileId + "?" + laterExpiry)).andExpect(status().isNotFound());
            mvc.perform(get("/api/files/" + fileId + "?" + signer.signedQuery(UUID.randomUUID())))
                    .andExpect(status().isNotFound());
        }
    }
}
