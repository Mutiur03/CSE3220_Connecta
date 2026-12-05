package com.connecta.backend.product.repository;

import com.connecta.backend.product.domain.ProductImage;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductImageRepository extends JpaRepository<ProductImage, UUID> {
    List<ProductImage> findByProductIdAndOrganizationIdOrderByPositionAscIdAsc(UUID productId, UUID organizationId);

    List<ProductImage> findByProductIdInAndOrganizationIdOrderByPositionAscIdAsc(
            Collection<UUID> productIds, UUID organizationId);

    Optional<ProductImage> findByIdAndProductIdAndOrganizationId(UUID id, UUID productId, UUID organizationId);

    long countByProductIdAndOrganizationId(UUID productId, UUID organizationId);

    @Query("select coalesce(max(i.position), -1) from ProductImage i "
            + "where i.product.id = :productId and i.organization.id = :organizationId")
    int findMaxPosition(@Param("productId") UUID productId, @Param("organizationId") UUID organizationId);

    @Query("select i.objectKey from ProductImage i "
            + "where i.product.id = :productId and i.organization.id = :organizationId")
    List<String> findObjectKeys(@Param("productId") UUID productId, @Param("organizationId") UUID organizationId);
}
