package com.kishan.backend.booking;


import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingRepository extends JpaRepository<Booking, UUID> {

    List<Booking> findByBusinessIdOrderByCreatedAtDesc(UUID businessId);

    Optional<Booking> findByIdAndBusinessId(UUID id, UUID businessId);

    // Counts how many rooms of this type are already booked for any overlapping dates
    @Query("""
        SELECT COALESCE(SUM(b.roomsBooked), 0)
        FROM Booking b
        WHERE b.room.id = :roomId
          AND b.status = 'CONFIRMED'
          AND b.checkInDate < :checkOutDate
          AND b.checkOutDate > :checkInDate
    """)
    int countOverlappingBookedRooms(@Param("roomId") UUID roomId,
                                    @Param("checkInDate") LocalDate checkInDate,
                                    @Param("checkOutDate") LocalDate checkOutDate);
}