package com.kishan.backend.customer;

import com.kishan.backend.auth.TenantAccessService;
import com.kishan.backend.business.Business;
import com.kishan.backend.business.BusinessRepository;
import com.kishan.backend.common.ResourceNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customers")
@RequiredArgsConstructor
public class CustomerController {

    private final CustomerRepository customerRepository;
    private final BusinessRepository businessRepository;
    private final TenantAccessService tenantAccessService;

    public record CreateCustomerRequest(
            @jakarta.validation.constraints.NotNull UUID businessId,
            @NotBlank @Size(max = 255) String fullName,
            @Email @Size(max = 255) String email,
            @Size(max = 50) String phone
    ) {}

    public record CustomerResponse(
            UUID id,
            UUID businessId,
            String fullName,
            String email,
            String phone,
            Instant createdAt
    ) {
        public static CustomerResponse from(Customer c) {
            return new CustomerResponse(
                    c.getId(), c.getBusiness().getId(),
                    c.getFullName(), c.getEmail(), c.getPhone(), c.getCreatedAt()
            );
        }
    }

    @PostMapping
    @Transactional
    public ResponseEntity<CustomerResponse> createCustomer(@Valid @RequestBody CreateCustomerRequest req) {
        tenantAccessService.requireMembership(req.businessId());
        Business business = businessRepository.findById(req.businessId())
                .orElseThrow(() -> new ResourceNotFoundException("Business not found"));

        String email = req.email() != null ? req.email().trim().toLowerCase() : null;
        if (email != null && !email.isBlank()) {
            var existing = customerRepository.findByEmailAndBusinessId(email, req.businessId());
            if (existing.isPresent()) {
                return ResponseEntity.ok(CustomerResponse.from(existing.get()));
            }
        }

        Customer saved = customerRepository.save(Customer.builder()
                .business(business)
                .fullName(req.fullName().trim())
                .email(email)
                .phone(req.phone())
                .build());
        return ResponseEntity.status(HttpStatus.CREATED).body(CustomerResponse.from(saved));
    }

    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<List<CustomerResponse>> listCustomers(@RequestParam UUID businessId) {
        tenantAccessService.requireMembership(businessId);
        return ResponseEntity.ok(
                customerRepository.findByBusinessId(businessId).stream().map(CustomerResponse::from).toList()
        );
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<CustomerResponse> getCustomer(@PathVariable UUID id, @RequestParam UUID businessId) {
        tenantAccessService.requireMembership(businessId);
        Customer customer = customerRepository.findByIdAndBusinessId(id, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found"));
        return ResponseEntity.ok(CustomerResponse.from(customer));
    }
}
