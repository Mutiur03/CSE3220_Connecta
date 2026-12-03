package com.connecta.backend.meta.service;

import com.connecta.backend.config.MetaProperties;
import com.connecta.backend.inbox.domain.Channel;
import com.connecta.backend.meta.domain.MetaAuthorization;
import com.connecta.backend.meta.domain.MetaConnectedAccount;
import com.connecta.backend.meta.repository.MetaAuthorizationRepository;
import com.connecta.backend.meta.repository.MetaConnectedAccountRepository;
import com.connecta.backend.meta.repository.MetaConnectedPageRepository;
import com.connecta.backend.meta.service.MetaSignedRequests.ConfirmationCode;
import com.connecta.backend.meta.service.MetaSignedRequests.SignedRequest;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Meta's user callbacks: a user removed the app (deauthorize) or asked for their data to be deleted. Meta names
 * only the user, so the lookup runs across organizations: for Instagram the user id is the connected account's id;
 * for Facebook it is the user who granted an organization's access ({@code meta_authorizations.meta_user_id}),
 * and that grant's organization's Pages are the user's connections. A user with no connection here is a no-op.
 *
 * <p>Deauthorize marks the connections invalid (a reconnect clears it) and drops the dead Facebook grant. Deletion
 * removes the connections and their tokens; conversations stay, unlinked by the foreign key. Logs ids only.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MetaUserCallbackService {

    /** Where Meta and the user read a deletion's status, appended to app.meta.base-url. */
    public static final String STATUS_PATH = "/api/meta/data-deletion/";

    private final MetaSignedRequests signedRequests;
    private final MetaAuthorizationRepository authorizations;
    private final MetaConnectedPageRepository pages;
    private final MetaConnectedAccountRepository accounts;
    private final MetaProperties properties;
    private final Clock clock;

    /** A completed deletion: its status URL and the confirmation code Meta shows the user. */
    public record DeletionReceipt(String url, String confirmationCode) {
    }

    @Transactional
    public void deauthorize(String signedRequest) {
        SignedRequest request = signedRequests.verify(signedRequest);
        int marked;
        if (request.product() == Channel.INSTAGRAM) {
            marked = accounts.markInvalidEverywhere(MetaConnectedAccount.PLATFORM_INSTAGRAM, request.userId(),
                    clock.instant());
        } else {
            List<MetaAuthorization> grants = authorizations.findAllByMetaUserId(request.userId());
            marked = grants.isEmpty() ? 0 : pages.markInvalidInOrganizations(organizationsOf(grants), clock.instant());
            authorizations.deleteAll(grants);
        }
        log.info("Meta deauthorized a {} user: {} connection(s) marked invalid", request.product(), marked);
    }

    @Transactional
    public DeletionReceipt deleteUserData(String signedRequest) {
        SignedRequest request = signedRequests.verify(signedRequest);
        int deleted;
        if (request.product() == Channel.INSTAGRAM) {
            deleted = accounts.deleteEverywhere(MetaConnectedAccount.PLATFORM_INSTAGRAM, request.userId());
        } else {
            List<MetaAuthorization> grants = authorizations.findAllByMetaUserId(request.userId());
            deleted = grants.isEmpty() ? 0 : pages.deleteInOrganizations(organizationsOf(grants));
            authorizations.deleteAll(grants);
        }
        ConfirmationCode code = signedRequests.issueCode(request.product(), clock.instant());
        log.info("Meta data deletion for a {} user: {} connection(s) deleted", request.product(), deleted);
        return new DeletionReceipt(statusUrl(code.code()), code.code());
    }

    /**
     * The status of a deletion. Deletion runs inside the callback, so every code this server issued is completed.
     *
     * @throws DataDeletionRequestNotFoundException when the code was not issued here
     */
    public ConfirmationCode deletionStatus(String code) {
        return signedRequests.readCode(code).orElseThrow(DataDeletionRequestNotFoundException::new);
    }

    private static List<UUID> organizationsOf(List<MetaAuthorization> grants) {
        return grants.stream().map(grant -> grant.getOrganization().getId()).toList();
    }

    private String statusUrl(String code) {
        if (properties.baseUrl() == null || properties.baseUrl().isBlank()) {
            throw new MetaNotConfiguredException();
        }
        return properties.baseUrl().replaceAll("/+$", "") + STATUS_PATH + code;
    }
}
