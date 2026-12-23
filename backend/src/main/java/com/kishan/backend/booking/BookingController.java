package com.kishan.backend.booking;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/bookings")
@RequiredArgsConstructor
public class BookingController {

    private final BookingService bookingService;

    @PostMapping("/availability")
    public ResponseEntity<List<BookingDtos.AvailableRoomResponse>> checkAvailability(
            @Valid @RequestBody BookingDtos.AvailabilityRequest request) {
        return ResponseEntity.ok(bookingService.checkAvailability(request));
    }

    @GetMapping
    public ResponseEntity<List<BookingDtos.BookingResponse>> listBookings(
            @RequestParam UUID businessId,
            @RequestParam(required = false) UUID customerId) {
        return ResponseEntity.ok(bookingService.listBookings(businessId, customerId));
    }

    @PostMapping
    public ResponseEntity<BookingDtos.BookingResponse> createBooking(
            @Valid @RequestBody BookingDtos.CreateBookingRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(bookingService.createBooking(request));
    }

    @GetMapping("/{id}")
    public ResponseEntity<BookingDtos.BookingResponse> getBooking(
            @PathVariable UUID id,
            @RequestParam UUID businessId,
            @RequestParam(required = false) UUID customerId) {
        return ResponseEntity.ok(bookingService.getBooking(id, businessId, customerId));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<BookingDtos.BookingResponse> cancelBooking(
            @PathVariable UUID id,
            @Valid @RequestBody BookingDtos.CancelBookingRequest request) {
        return ResponseEntity.ok(bookingService.cancelBooking(id, request));
    }
}
