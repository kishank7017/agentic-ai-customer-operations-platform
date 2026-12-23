package com.kishan.backend.booking;


import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RoomRepository extends JpaRepository<Room, UUID> {

    List<Room> findByBusinessIdAndActiveTrue(UUID businessId);

    Optional<Room> findByIdAndBusinessId(UUID id, UUID businessId);

    // Locks the room row in PostgreSQL (SELECT ... FOR UPDATE) during booking creation
    // so two simultaneous requests for the last room cannot double-book.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Room r WHERE r.id = :roomId AND r.business.id = :businessId AND r.active = true")
    Optional<Room> findByIdAndBusinessIdForUpdate(@Param("roomId") UUID roomId,
                                                  @Param("businessId") UUID businessId);
}