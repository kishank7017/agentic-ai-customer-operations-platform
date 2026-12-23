package com.kishan.backend.booking;



import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/businesses/{businessId}/rooms")
@RequiredArgsConstructor
public class RoomController {

    private final BookingService bookingService;

    @PostMapping
    public ResponseEntity<BookingDtos.RoomResponse> createRoom(
            @PathVariable UUID businessId,
            @Valid @RequestBody BookingDtos.CreateRoomRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(bookingService.createRoom(businessId, request));
    }

    @GetMapping
    public ResponseEntity<List<BookingDtos.RoomResponse>> listRooms(@PathVariable UUID businessId) {
        return ResponseEntity.ok(bookingService.listRooms(businessId));
    }
}
