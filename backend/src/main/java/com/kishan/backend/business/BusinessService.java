package com.kishan.backend.business;


import com.kishan.backend.audit.ActorType;
import com.kishan.backend.audit.AuditResult;
import com.kishan.backend.audit.AuditService;
import com.kishan.backend.auth.*;
import com.kishan.backend.common.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BusinessService {

    private final BusinessRepository businessRepository;
    private final BusinessSettingsRepository businessSettingsRepository;
    private final BusinessMemberRepository businessMemberRepository;
    private final TenantAccessService tenantAccessService;
    private final AuditService auditService;


    @Transactional
    public BusinessDtos.BusinessResponse createBusiness(BusinessDtos.CreateBusinessRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();
        if (businessRepository.existsByEmail(normalizedEmail)) {
            throw new IllegalArgumentException("A business with this email already exists");
        }

        User currentUser = tenantAccessService.getCurrentUser();

        Business business = Business.builder()
                .name(request.name().trim())
                .email(normalizedEmail)
                .phone(request.phone())
                .address(request.address())
                .timezone(request.timezone() != null && !request.timezone().isBlank()
                        ? request.timezone().trim() : "UTC")
                .build();

        business = businessRepository.save(business);

        // Create default settings
        BusinessSettings settings = BusinessSettings.builder()
                .business(business)
                .welcomeMessage("Welcome to " + business.getName() + "! How can I help you today?")
                .currency("INR")
                .aiEnabled(true)
                .build();
        businessSettingsRepository.save(settings);

        // Assign creator as OWNER
        BusinessMember owner = BusinessMember.builder()
                .business(business)
                .user(currentUser)
                .role(Role.OWNER)
                .build();
        businessMemberRepository.save(owner);

        return BusinessDtos.BusinessResponse.from(business);
    }

    @Transactional(readOnly = true)
    public List<BusinessDtos.BusinessResponse> getMyBusinesses() {
        User currentUser = tenantAccessService.getCurrentUser();
        return businessMemberRepository.findByUserId(currentUser.getId())
                .stream()
                .map(member -> BusinessDtos.BusinessResponse.from(member.getBusiness()))
                .toList();
    }

    @Transactional(readOnly = true)
    public BusinessDtos.BusinessResponse getBusinessById(UUID businessId) {
        tenantAccessService.requireMembership(businessId);
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found"));
        return BusinessDtos.BusinessResponse.from(business);
    }

    @Transactional
    public BusinessDtos.BusinessResponse updateBusiness(UUID businessId, BusinessDtos.UpdateBusinessRequest request) {
        tenantAccessService.requireRole(businessId, Role.OWNER, Role.ADMIN);

        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found"));

        business.setName(request.name().trim());
        business.setPhone(request.phone());
        business.setAddress(request.address());

        if (request.timezone() != null && !request.timezone().isBlank()) {
            business.setTimezone(request.timezone().trim());
        }

        Business savedBusiness = businessRepository.save(business);

        // Record audit log
        auditService.record(
                businessId,
                ActorType.USER,
                tenantAccessService.getCurrentUser().getId(),
                "UPDATE_BUSINESS",
                "BUSINESS",
                businessId,
                AuditResult.SUCCESS,
                "Updated business profile"
        );

        return BusinessDtos.BusinessResponse.from(savedBusiness);
    }

    @Transactional
    public void deleteBusiness(UUID businessId) {
        tenantAccessService.requireRole(businessId, Role.OWNER);
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found"));
        businessRepository.delete(business);
    }
}