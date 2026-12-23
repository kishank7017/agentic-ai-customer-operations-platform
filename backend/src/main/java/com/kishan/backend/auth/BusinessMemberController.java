package com.kishan.backend.auth;

import com.kishan.backend.audit.ActorType;
import com.kishan.backend.audit.AuditResult;
import com.kishan.backend.audit.AuditService;
import com.kishan.backend.business.Business;
import com.kishan.backend.business.BusinessRepository;
import com.kishan.backend.common.ConflictException;
import com.kishan.backend.common.ResourceNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/businesses/{businessId}/members")
@RequiredArgsConstructor
public class BusinessMemberController {

    private final BusinessMemberRepository memberRepository;
    private final BusinessRepository businessRepository;
    private final UserRepository userRepository;
    private final TenantAccessService tenantAccessService;
    private final AuditService auditService;

    public record AddMemberRequest(@NotBlank @Email String email, @NotNull Role role) {}
    public record UpdateMemberRoleRequest(@NotNull Role role) {}
    public record MemberResponse(UUID id, UUID userId, String email, String fullName, Role role, Instant createdAt) {
        static MemberResponse from(BusinessMember m) {
            return new MemberResponse(
                    m.getId(),
                    m.getUser().getId(),
                    m.getUser().getEmail(),
                    m.getUser().getFullName(),
                    m.getRole(),
                    m.getCreatedAt()
            );
        }
    }

    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<List<MemberResponse>> listMembers(@PathVariable UUID businessId) {
        tenantAccessService.requireMembership(businessId);
        List<MemberResponse> members = memberRepository.findByBusinessId(businessId)
                .stream()
                .map(MemberResponse::from)
                .toList();
        return ResponseEntity.ok(members);
    }

    @PostMapping
    @Transactional
    public ResponseEntity<MemberResponse> addMember(
            @PathVariable UUID businessId,
            @Valid @RequestBody AddMemberRequest req) {
        tenantAccessService.requireRole(businessId, Role.OWNER, Role.ADMIN);
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found"));
        User user = userRepository.findByEmail(req.email().trim().toLowerCase())
                .orElseThrow(() -> new ResourceNotFoundException("User with that email not found"));

        if (memberRepository.existsByBusinessIdAndUserId(businessId, user.getId())) {
            throw new ConflictException("User is already a member of this business");
        }

        BusinessMember member = memberRepository.save(BusinessMember.builder()
                .business(business)
                .user(user)
                .role(req.role())
                .build());

        auditService.record(
                businessId,
                ActorType.USER,
                tenantAccessService.getCurrentUser().getId(),
                "ADD_MEMBER",
                "BUSINESS_MEMBER",
                member.getId(),
                AuditResult.SUCCESS,
                "Added user " + user.getEmail() + " with role " + req.role()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(MemberResponse.from(member));
    }

    @PatchMapping("/{memberId}")
    @Transactional
    public ResponseEntity<MemberResponse> updateMemberRole(
            @PathVariable UUID businessId,
            @PathVariable UUID memberId,
            @Valid @RequestBody UpdateMemberRoleRequest req) {
        tenantAccessService.requireRole(businessId, Role.OWNER);
        BusinessMember member = memberRepository.findByIdAndBusinessId(memberId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Member not found"));
        member.setRole(req.role());
        BusinessMember saved = memberRepository.save(member);

        auditService.record(
                businessId,
                ActorType.USER,
                tenantAccessService.getCurrentUser().getId(),
                "UPDATE_MEMBER_ROLE",
                "BUSINESS_MEMBER",
                saved.getId(),
                AuditResult.SUCCESS,
                "Changed role to " + req.role()
        );
        return ResponseEntity.ok(MemberResponse.from(saved));
    }

    @DeleteMapping("/{memberId}")
    @Transactional
    public ResponseEntity<Void> removeMember(
            @PathVariable UUID businessId,
            @PathVariable UUID memberId) {
        tenantAccessService.requireRole(businessId, Role.OWNER, Role.ADMIN);
        BusinessMember member = memberRepository.findByIdAndBusinessId(memberId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Member not found"));
        if (member.getRole() == Role.OWNER) {
            throw new IllegalArgumentException("Cannot remove a business OWNER directly");
        }
        memberRepository.delete(member);

        auditService.record(
                businessId,
                ActorType.USER,
                tenantAccessService.getCurrentUser().getId(),
                "REMOVE_MEMBER",
                "BUSINESS_MEMBER",
                memberId,
                AuditResult.SUCCESS,
                "Removed member from business"
        );
        return ResponseEntity.noContent().build();
    }
}
