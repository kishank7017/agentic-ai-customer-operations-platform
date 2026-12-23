package com.kishan.backend.business;


import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/businesses")
@RequiredArgsConstructor
public class BusinessController {

    private final BusinessService businessService;

    @PostMapping
    public ResponseEntity<BusinessDtos.BusinessResponse> createBusiness(
            @Valid @RequestBody BusinessDtos.CreateBusinessRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(businessService.createBusiness(request));
    }

    @GetMapping
    public ResponseEntity<List<BusinessDtos.BusinessResponse>> getMyBusinesses() {
        return ResponseEntity.ok(businessService.getMyBusinesses());
    }

    @GetMapping("/{id}")
    public ResponseEntity<BusinessDtos.BusinessResponse> getBusiness(@PathVariable UUID id) {
        return ResponseEntity.ok(businessService.getBusinessById(id));
    }

    @PutMapping("/{id}")
    public ResponseEntity<BusinessDtos.BusinessResponse> updateBusiness(
            @PathVariable UUID id,
            @Valid @RequestBody BusinessDtos.UpdateBusinessRequest request) {
        return ResponseEntity.ok(businessService.updateBusiness(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteBusiness(@PathVariable UUID id) {
        businessService.deleteBusiness(id);
        return ResponseEntity.noContent().build();
    }
}
