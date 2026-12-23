package com.kishan.backend.booking;

import com.kishan.backend.audit.ActorType;
import com.kishan.backend.audit.AuditResult;
import com.kishan.backend.audit.AuditService;
import com.kishan.backend.auth.Role;
import com.kishan.backend.auth.TenantAccessService;
import com.kishan.backend.business.Business;
import com.kishan.backend.business.BusinessRepository;
import com.kishan.backend.common.ResourceNotFoundException;
import com.kishan.backend.customer.Customer;
import com.kishan.backend.customer.CustomerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BookingService {

    private final RoomRepository roomRepository;
    private final BookingRepository bookingRepository;
    private final BusinessRepository businessRepository;
    private final CustomerRepository customerRepository;
    private final TenantAccessService tenantAccessService;
    private final AuditService auditService;

    @Transactional
    public BookingDtos.RoomResponse createRoom(UUID businessId, BookingDtos.CreateRoomRequest req) {
        tenantAccessService.requireRole(businessId, Role.OWNER, Role.ADMIN);
        Business business = businessRepository.findById(businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found"));

        Room room = Room.builder()
                .business(business)
                .name(req.name().trim())
                .description(req.description())
                .pricePerNight(req.pricePerNight())
                .maxGuests(req.maxGuests())
                .totalRooms(req.totalRooms())
                .active(true)
                .build();

        return BookingDtos.RoomResponse.from(roomRepository.save(room));
    }

    @Transactional
    public BookingDtos.RoomResponse updateRoom(UUID businessId, UUID roomId, BookingDtos.UpdateRoomRequest req) {
        tenantAccessService.requireRole(businessId, Role.OWNER, Role.ADMIN);
        Room room = roomRepository.findByIdAndBusinessId(roomId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Room not found"));

        room.setName(req.name().trim());
        room.setDescription(req.description());
        room.setPricePerNight(req.pricePerNight());
        room.setMaxGuests(req.maxGuests());
        room.setTotalRooms(req.totalRooms());
        room.setActive(req.active());

        return BookingDtos.RoomResponse.from(roomRepository.save(room));
    }

    @Transactional
    public void deleteRoom(UUID businessId, UUID roomId) {
        tenantAccessService.requireRole(businessId, Role.OWNER, Role.ADMIN);
        Room room = roomRepository.findByIdAndBusinessId(roomId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Room not found"));
        room.setActive(false);
        roomRepository.save(room);
    }

    @Transactional(readOnly = true)
    public List<BookingDtos.RoomResponse> listRooms(UUID businessId) {
        tenantAccessService.requireMembership(businessId);
        return roomRepository.findByBusinessIdAndActiveTrue(businessId)
                .stream()
                .map(BookingDtos.RoomResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BookingDtos.AvailableRoomResponse> checkAvailability(BookingDtos.AvailabilityRequest req) {
        tenantAccessService.requireMembership(req.businessId());
        return checkAvailabilityInternal(req);
    }

    @Transactional(readOnly = true)
    public List<BookingDtos.AvailableRoomResponse> checkAvailabilityInternal(BookingDtos.AvailabilityRequest req) {
        long nights = validateDatesAndGetNights(req.checkInDate(), req.checkOutDate());

        return roomRepository.findByBusinessIdAndActiveTrue(req.businessId())
                .stream()
                .filter(room -> room.getMaxGuests() * req.roomsRequested() >= req.guestCount())
                .map(room -> {
                    int booked = bookingRepository.countOverlappingBookedRooms(
                            room.getId(), req.checkInDate(), req.checkOutDate());
                    int available = room.getTotalRooms() - booked;
                    BigDecimal totalPrice = room.getPricePerNight()
                            .multiply(BigDecimal.valueOf(nights))
                            .multiply(BigDecimal.valueOf(req.roomsRequested()));

                    return new BookingDtos.AvailableRoomResponse(
                            room.getId(), room.getName(), room.getDescription(),
                            room.getPricePerNight(), nights, totalPrice, available, room.getMaxGuests()
                    );
                })
                .filter(r -> r.availableRooms() >= req.roomsRequested())
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BookingDtos.BookingResponse> listBookings(UUID businessId, UUID customerId) {
        tenantAccessService.requireMembership(businessId);
        List<Booking> bookings = (customerId != null)
                ? bookingRepository.findByBusinessIdAndCustomerIdOrderByCreatedAtDesc(businessId, customerId)
                : bookingRepository.findByBusinessIdOrderByCreatedAtDesc(businessId);
        return bookings.stream().map(BookingDtos.BookingResponse::from).toList();
    }

    @Transactional
    public BookingDtos.BookingResponse createBooking(BookingDtos.CreateBookingRequest req) {
        tenantAccessService.requireMembership(req.businessId());
        return createBookingCore(req, ActorType.USER, tenantAccessService.getCurrentUser().getId());
    }

    @Transactional
    public BookingDtos.BookingResponse createBookingInternal(BookingDtos.CreateBookingRequest req, ActorType actorType, UUID actorId) {
        return createBookingCore(req, actorType, actorId);
    }

    private BookingDtos.BookingResponse createBookingCore(BookingDtos.CreateBookingRequest req, ActorType actorType, UUID actorId) {
        // Idempotency check: return existing booking if key already used for this business
        if (req.idempotencyKey() != null && !req.idempotencyKey().isBlank()) {
            var existing = bookingRepository.findByBusinessIdAndIdempotencyKey(
                    req.businessId(), req.idempotencyKey().trim());
            if (existing.isPresent()) {
                return BookingDtos.BookingResponse.from(existing.get());
            }
        }

        long nights = validateDatesAndGetNights(req.checkInDate(), req.checkOutDate());

        // 1. Acquire PESSIMISTIC_WRITE lock on the room row to prevent double-booking
        Room room = roomRepository.findByIdAndBusinessIdForUpdate(req.roomId(), req.businessId())
                .orElseThrow(() -> new ResourceNotFoundException("Room not found for this business"));

        // 2. Verify guest capacity
        if (req.guestCount() > room.getMaxGuests() * req.roomsBooked()) {
            throw new IllegalArgumentException("Guest count exceeds maximum room capacity");
        }

        // 3. Revalidate inventory inside the transaction
        int alreadyBooked = bookingRepository.countOverlappingBookedRooms(
                room.getId(), req.checkInDate(), req.checkOutDate());
        int available = room.getTotalRooms() - alreadyBooked;
        if (available < req.roomsBooked()) {
            throw new IllegalArgumentException("Not enough rooms available for the selected dates");
        }

        // 4. Verify customer belongs to this business
        Customer customer = customerRepository.findByIdAndBusinessId(req.customerId(), req.businessId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer not found for this business"));

        // 5. Calculate exact total price on the backend
        BigDecimal totalPrice = room.getPricePerNight()
                .multiply(BigDecimal.valueOf(nights))
                .multiply(BigDecimal.valueOf(req.roomsBooked()));

        Booking booking = Booking.builder()
                .business(room.getBusiness())
                .room(room)
                .customer(customer)
                .checkInDate(req.checkInDate())
                .checkOutDate(req.checkOutDate())
                .guestCount(req.guestCount())
                .roomsBooked(req.roomsBooked())
                .totalPrice(totalPrice)
                .status(BookingStatus.CONFIRMED)
                .idempotencyKey(req.idempotencyKey() != null && !req.idempotencyKey().isBlank()
                        ? req.idempotencyKey().trim() : null)
                .build();

        Booking savedBooking = bookingRepository.save(booking);

        auditService.record(
                req.businessId(),
                actorType,
                actorId,
                "CREATE_BOOKING",
                "BOOKING",
                savedBooking.getId(),
                AuditResult.SUCCESS,
                "Booked " + req.roomsBooked() + " room(s) from " + req.checkInDate() + " to " + req.checkOutDate()
        );

        return BookingDtos.BookingResponse.from(savedBooking);
    }

    @Transactional(readOnly = true)
    public BookingDtos.BookingResponse getBooking(UUID bookingId, UUID businessId, UUID customerId) {
        tenantAccessService.requireMembership(businessId);
        return getBookingInternal(bookingId, businessId, customerId);
    }

    @Transactional(readOnly = true)
    public BookingDtos.BookingResponse getBookingInternal(UUID bookingId, UUID businessId, UUID customerId) {
        Booking booking = bookingRepository.findByIdAndBusinessId(bookingId, businessId)
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));

        if (customerId != null && !booking.getCustomer().getId().equals(customerId)) {
            throw new AccessDeniedException("Customer does not own this booking");
        }
        return BookingDtos.BookingResponse.from(booking);
    }

    @Transactional
    public BookingDtos.BookingResponse cancelBooking(UUID bookingId, BookingDtos.CancelBookingRequest req) {
        tenantAccessService.requireMembership(req.businessId());
        return cancelBookingInternal(bookingId, req, ActorType.USER, tenantAccessService.getCurrentUser().getId());
    }

    @Transactional
    public BookingDtos.BookingResponse cancelBookingInternal(UUID bookingId, BookingDtos.CancelBookingRequest req, ActorType actorType, UUID actorId) {
        Booking booking = bookingRepository.findByIdAndBusinessId(bookingId, req.businessId())
                .orElseThrow(() -> new ResourceNotFoundException("Booking not found"));

        if (!booking.getCustomer().getId().equals(req.customerId())) {
            auditService.record(
                    req.businessId(), actorType, actorId,
                    "CANCEL_BOOKING", "BOOKING", bookingId,
                    AuditResult.DENIED, "Customer ownership check failed"
            );
            throw new AccessDeniedException("Customer does not own this booking");
        }

        if (booking.getStatus() == BookingStatus.CANCELLED) {
            throw new IllegalArgumentException("Booking is already cancelled");
        }

        booking.setStatus(BookingStatus.CANCELLED);
        booking.setCancellationReason(req.reason());

        Booking savedBooking = bookingRepository.save(booking);

        auditService.record(
                req.businessId(), actorType, actorId,
                "CANCEL_BOOKING", "BOOKING", savedBooking.getId(),
                AuditResult.SUCCESS,
                "Reason: " + (req.reason() != null ? req.reason() : "None provided")
        );

        return BookingDtos.BookingResponse.from(savedBooking);
    }

    private long validateDatesAndGetNights(LocalDate checkIn, LocalDate checkOut) {
        if (checkIn.isBefore(LocalDate.now())) {
            throw new IllegalArgumentException("Check-in date cannot be in the past");
        }
        long nights = ChronoUnit.DAYS.between(checkIn, checkOut);
        if (nights <= 0) {
            throw new IllegalArgumentException("Check-out date must be after check-in date");
        }
        return nights;
    }
}
