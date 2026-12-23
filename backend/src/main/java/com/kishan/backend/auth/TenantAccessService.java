package com.kishan.backend.auth;


import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TenantAccessService {

    private final BusinessMemberRepository businessMemberRepository;

    public User getCurrentUser() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof User user)) {
            throw new AccessDeniedException("User is not authenticated");
        }
        return user;
    }

    public BusinessMember requireMembership(UUID businessId) {
        User currentUser = getCurrentUser();
        return businessMemberRepository.findByBusinessIdAndUserId(businessId, currentUser.getId())
                .orElseThrow(() -> new AccessDeniedException("You do not have access to this business"));
    }

    public BusinessMember requireRole(UUID businessId, Role... allowedRoles) {
        BusinessMember member = requireMembership(businessId);
        boolean hasRole = Arrays.asList(allowedRoles).contains(member.getRole());
        if (!hasRole) {
            throw new AccessDeniedException("Insufficient permissions for this action");
        }
        return member;
    }
}