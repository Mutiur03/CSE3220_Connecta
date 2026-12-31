package com.connecta.backend.order.repository;

import com.connecta.backend.order.domain.CustomerOrder;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerOrderRepository extends JpaRepository<CustomerOrder, UUID> {
    Page<CustomerOrder> findByOrganizationIdAndConversationId(UUID organizationId, UUID conversationId,
            Pageable pageable);

    Page<CustomerOrder> findByOrganizationId(UUID organizationId, Pageable pageable);

    Optional<CustomerOrder> findByIdAndOrganizationId(UUID id, UUID organizationId);
}
