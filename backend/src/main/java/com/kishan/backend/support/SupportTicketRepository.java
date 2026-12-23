package com.kishan.backend.support;


import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SupportTicketRepository extends JpaRepository<SupportTicket, UUID> {

    List<SupportTicket> findByBusinessIdOrderByCreatedAtDesc(UUID businessId);

    List<SupportTicket> findByBusinessIdAndCustomerIdOrderByCreatedAtDesc(UUID businessId, UUID customerId);

    Optional<SupportTicket> findByIdAndBusinessId(UUID id, UUID businessId);
}
