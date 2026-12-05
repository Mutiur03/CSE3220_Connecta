package com.connecta.backend.meta.repository;

import com.connecta.backend.meta.domain.MetaAuthorization;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MetaAuthorizationRepository extends JpaRepository<MetaAuthorization, UUID> {
    Optional<MetaAuthorization> findByOrganizationId(UUID organizationId);

    List<MetaAuthorization> findAllByMetaUserId(String metaUserId);
}
