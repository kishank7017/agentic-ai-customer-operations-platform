package com.kishan.backend.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BusinessMemberRepository extends JpaRepository<BusinessMember, UUID> {
    List<BusinessMember> findByUserId(UUID userId);
    List<BusinessMember> findByBusinessId(UUID businessId);
    Optional<BusinessMember> findByIdAndBusinessId(UUID id, UUID businessId);
    Optional<BusinessMember> findByBusinessIdAndUserId(UUID businessId, UUID userId);
    boolean existsByBusinessIdAndUserId(UUID businessId, UUID userId);
}