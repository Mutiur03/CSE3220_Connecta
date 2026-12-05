package com.connecta.backend.product.repository;

import com.connecta.backend.product.domain.Product;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<Product, UUID>, JpaSpecificationExecutor<Product> {
    @EntityGraph(attributePaths = {"category"})
    Optional<Product> findByIdAndOrganizationId(UUID id, UUID organizationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Product> findForUpdateByIdAndOrganizationId(UUID id, UUID organizationId);

    @Query("select new com.connecta.backend.product.repository.InventoryTotals("
            + "sum(p.stockQuantity), sum(p.stockQuantity * p.unitPrice)) "
            + "from Product p where p.organization.id = :organizationId")
    InventoryTotals sumStock(@Param("organizationId") UUID organizationId);

    @Override
    @EntityGraph(attributePaths = {"category"})
    Page<Product> findAll(Specification<Product> spec, Pageable pageable);

    boolean existsByOrganizationIdAndName(UUID organizationId, String name);

    boolean existsByOrganizationIdAndSkuIgnoreCase(UUID organizationId, String sku);
}
