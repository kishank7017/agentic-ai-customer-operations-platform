package com.kishan.backend.business;



import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public class BusinessDtos {

    public record CreateBusinessRequest(
            @NotBlank(message = "Business name is required")
            @Size(max = 255)
            String name,

            @NotBlank(message = "Business email is required")
            @Email(message = "Invalid email format")
            String email,

            @Size(max = 50)
            String phone,

            String address,

            @Size(max = 100)
            String timezone
    ) {}

    public record UpdateBusinessRequest(
            @NotBlank(message = "Business name is required")
            @Size(max = 255)
            String name,

            @Size(max = 50)
            String phone,

            String address,

            @Size(max = 100)
            String timezone
    ) {}

    public record BusinessResponse(
            UUID id,
            String name,
            String email,
            String phone,
            String address,
            String timezone,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static BusinessResponse from(Business b) {
            return new BusinessResponse(
                    b.getId(),
                    b.getName(),
                    b.getEmail(),
                    b.getPhone(),
                    b.getAddress(),
                    b.getTimezone(),
                    b.getCreatedAt(),
                    b.getUpdatedAt()
            );
        }
    }
}