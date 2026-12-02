package com.connecta.backend.meta.repository;

import com.connecta.backend.meta.domain.MetaAuthorization;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MetaAuthorizationRepository extends JpaRepository<MetaAuthorization, UUID> {

    /** The organization's grant. Every lookup is scoped to the organization, so no other tenant's grant is returned. */
    Optional<MetaAuthorization> findByOrganizationId(UUID organizationId);

    /**
     * Every grant a Meta user made, across organizations. Used only by Meta's deauthorize and data-deletion
     * callbacks, which name the user and no organization.
     */
    List<MetaAuthorization> findAllByMetaUserId(String metaUserId);
}
