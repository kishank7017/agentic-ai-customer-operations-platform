package com.kishan.backend.booking;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public class BookingDtos {

    public record CreateRoomRequest(
            @NotBlank @Size(max = 150) String name,
            String description,
            @NotNull @DecimalMin("0.00") BigDecimal pricePerNight,
            @Min(1) int maxGuests,
            @Min(1) int totalRooms
    ) {}

    public record UpdateRoomRequest(
            @NotBlank @Size(max = 150) String name,
            String description,
            @NotNull @DecimalMin("0.00") BigDecimal pricePerNight,
            @Min(1) int maxGuests,
            @Min(1) int totalRooms,
            boolean active
    ) {}

    public record RoomResponse(
            UUID id,
            UUID businessId,
            String name,
            String description,
            BigDecimal pricePerNight,
            int maxGuests,
            int totalRooms,
            boolean active
    ) {
        public static RoomResponse from(Room r) {
            return new RoomResponse(
                    r.getId(), r.getBusiness().getId(), r.getName(), r.getDescription(),
                    r.getPricePerNight(), r.getMaxGuests(), r.getTotalRooms(), r.isActive()
            );
        }
    }

    public record AvailabilityRequest(
            @NotNull UUID businessId,
            @NotNull LocalDate checkInDate,
            @NotNull LocalDate checkOutDate,
            @Min(1) int guestCount,
            @Min(1) int roomsRequested
    ) {}

    public record AvailableRoomResponse(
            UUID roomId,
            String roomName,
            String description,
            BigDecimal pricePerNight,
            long nights,
            BigDecimal estimatedTotalPrice,
            int availableRooms,
            int maxGuests
    ) {}

    public record CreateBookingRequest(
            @NotNull UUID businessId,
            @NotNull UUID roomId,
            @NotNull UUID customerId,
            @NotNull LocalDate checkInDate,
            @NotNull LocalDate checkOutDate,
            @Min(1) int guestCount,
            @Min(1) int roomsBooked,
            @Size(max = 128) String idempotencyKey
    ) {}

    public record CancelBookingRequest(
            @NotNull UUID businessId,
            @NotNull UUID customerId,
            String reason
    ) {}

    public record BookingResponse(
            UUID id,
            UUID businessId,
            UUID roomId,
            String roomName,
            UUID customerId,
            String customerName,
            LocalDate checkInDate,
            LocalDate checkOutDate,
            int guestCount,
            int roomsBooked,
            BigDecimal totalPrice,
            BookingStatus status,
            String cancellationReason,
            String idempotencyKey,
            Instant createdAt
    ) {
        public static BookingResponse from(Booking b) {
            return new BookingResponse(
                    b.getId(), b.getBusiness().getId(), b.getRoom().getId(), b.getRoom().getName(),
                    b.getCustomer().getId(), b.getCustomer().getFullName(),
                    b.getCheckInDate(), b.getCheckOutDate(),
                    b.getGuestCount(), b.getRoomsBooked(), b.getTotalPrice(),
                    b.getStatus(), b.getCancellationReason(), b.getIdempotencyKey(), b.getCreatedAt()
            );
        }
    }
}
