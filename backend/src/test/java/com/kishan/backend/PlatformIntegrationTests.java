package com.kishan.backend;

import com.kishan.backend.auth.*;
import com.kishan.backend.booking.*;
import com.kishan.backend.business.*;
import com.kishan.backend.conversation.*;
import com.kishan.backend.customer.*;
import com.kishan.backend.support.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class PlatformIntegrationTests {

    @Autowired private AuthService authService;
    @Autowired private BusinessService businessService;
    @Autowired private BusinessSettingsRepository settingsRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private BookingService bookingService;
    @Autowired private SupportService supportService;
    @Autowired private ConversationService conversationService;
    @Autowired private UserRepository userRepository;
    @Autowired private BusinessRepository businessRepository;
    @Autowired private RoomRepository roomRepository;
    @Autowired private BookingRepository bookingRepository;

    private User registerAndAuthenticate(String prefix) {
        String email = (prefix + "_" + UUID.randomUUID().toString().substring(0, 8) + "@example.com").toLowerCase();
        var resp = authService.register(new AuthDtos.RegisterRequest(email, "StrongPass123!", "Test " + prefix));
        assertNotNull(resp.token());
        User user = userRepository.findByEmail(email).orElseThrow();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, Collections.emptyList()));
        return user;
    }

    @Test
    void tenantIsolationAndOperationsEndToEnd() {
        // Owner A creates Business A
        User ownerA = registerAndAuthenticate("ownerA");
        var bizA = businessService.createBusiness(new BusinessDtos.CreateBusinessRequest(
                "Grand Hotel A", "bizA_" + UUID.randomUUID() + "@hotel.com", "9999999999", "Mumbai", "Asia/Kolkata"));
        User ownerB = null;
        try {
            assertNotNull(bizA.id());
            var settingsA = settingsRepository.findByBusinessId(bizA.id()).orElseThrow();
            assertNotNull(settingsA.getPublicId());

            // Room + Customer in Business A
            var roomA = bookingService.createRoom(bizA.id(), new BookingDtos.CreateRoomRequest(
                    "Deluxe King", "Sea view", new BigDecimal("5000.00"), 2, 3));
            Customer custA = customerRepository.save(Customer.builder()
                    .business(businessRepository.findById(bizA.id()).orElseThrow())
                    .fullName("Alice Guest")
                    .email("alice@guest.com")
                    .build());

            // Availability + Booking with idempotency key
            LocalDate in = LocalDate.now().plusDays(10);
            LocalDate out = LocalDate.now().plusDays(13);
            var avail = bookingService.checkAvailability(new BookingDtos.AvailabilityRequest(bizA.id(), in, out, 2, 1));
            assertEquals(1, avail.size());
            assertEquals(3, avail.get(0).availableRooms());
            assertEquals(0, new BigDecimal("15000.00").compareTo(avail.get(0).estimatedTotalPrice()));

            String idemKey = "idem-" + UUID.randomUUID();
            var b1 = bookingService.createBooking(new BookingDtos.CreateBookingRequest(
                    bizA.id(), roomA.id(), custA.getId(), in, out, 2, 1, idemKey));
            var b2 = bookingService.createBooking(new BookingDtos.CreateBookingRequest(
                    bizA.id(), roomA.id(), custA.getId(), in, out, 2, 1, idemKey));
            assertEquals(b1.id(), b2.id(), "Duplicate request with same idempotency key must return existing booking");

            // Customer ownership check on cancellation
            Customer custOther = customerRepository.save(Customer.builder()
                    .business(businessRepository.findById(bizA.id()).orElseThrow())
                    .fullName("Bob Stranger").email("bob@stranger.com").build());
            assertThrows(AccessDeniedException.class, () -> bookingService.cancelBooking(
                    b1.id(), new BookingDtos.CancelBookingRequest(bizA.id(), custOther.getId(), "nope")));

            var cancelled = bookingService.cancelBooking(
                    b1.id(), new BookingDtos.CancelBookingRequest(bizA.id(), custA.getId(), "Plans changed"));
            assertEquals(BookingStatus.CANCELLED, cancelled.status());

            // Support ticket + conversation + human takeover
            var ticket = supportService.createTicket(new SupportDtos.CreateTicketRequest(
                    bizA.id(), custA.getId(), "Early check-in", "Arriving at 9 AM", TicketPriority.HIGH));
            assertEquals(TicketStatus.OPEN, ticket.status());

            var conv = conversationService.startConversation(new ConversationDtos.CreateConversationRequest(bizA.id(), custA.getId()));
            conversationService.addMessage(conv.id(), new ConversationDtos.AddMessageRequest(bizA.id(), SenderType.CUSTOMER, custA.getId(), "Hi there"));
            var takenOver = conversationService.updateStatus(conv.id(), new ConversationDtos.UpdateStatusRequest(bizA.id(), ConversationStatus.HUMAN_TAKEOVER));
            assertEquals(ConversationStatus.HUMAN_TAKEOVER, takenOver.status());
            assertEquals(ownerA.getId(), takenOver.assignedStaffId());

            // Owner B cannot access Business A
            ownerB = registerAndAuthenticate("ownerB");
            assertThrows(AccessDeniedException.class, () -> businessService.getBusinessById(bizA.id()));
            assertThrows(AccessDeniedException.class, () -> bookingService.listRooms(bizA.id()));
            assertThrows(AccessDeniedException.class, () -> conversationService.listConversations(bizA.id(), null));
        } finally {
            SecurityContextHolder.clearContext();
            businessRepository.deleteById(bizA.id());
            userRepository.deleteById(ownerA.getId());
            if (ownerB != null) {
                userRepository.deleteById(ownerB.getId());
            }
        }
    }

    @Test
    void concurrentBookingPreventsOverbooking() throws Exception {
        // Committed fixtures so multiple threads/connections see the room
        User owner = registerAndAuthenticate("concOwner");
        var biz = businessService.createBusiness(new BusinessDtos.CreateBusinessRequest(
                "Concurrency Hotel " + UUID.randomUUID().toString().substring(0, 6),
                "conc_" + UUID.randomUUID() + "@hotel.com", "8888888888", "Goa", "UTC"));
        var room = bookingService.createRoom(biz.id(), new BookingDtos.CreateRoomRequest(
                "Last Suite", "Only one room!", new BigDecimal("8000.00"), 2, 1));
        Customer customer = customerRepository.save(Customer.builder()
                .business(businessRepository.findById(biz.id()).orElseThrow())
                .fullName("Race Guest").email("race@guest.com").build());

        LocalDate in = LocalDate.now().plusDays(20);
        LocalDate out = LocalDate.now().plusDays(22);

        int threads = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger(0);
        AtomicInteger rejections = new AtomicInteger(0);

        List<Future<?>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                SecurityContextHolder.getContext().setAuthentication(
                        new UsernamePasswordAuthenticationToken(owner, null, Collections.emptyList()));
                ready.countDown();
                try {
                    go.await();
                    bookingService.createBooking(new BookingDtos.CreateBookingRequest(
                            biz.id(), room.id(), customer.getId(), in, out, 2, 1, null));
                    successes.incrementAndGet();
                } catch (IllegalArgumentException e) {
                    rejections.incrementAndGet();
                } catch (Exception e) {
                    rejections.incrementAndGet();
                } finally {
                    SecurityContextHolder.clearContext();
                }
            }));
        }

        assertTrue(ready.await(10, TimeUnit.SECONDS));
        go.countDown();
        for (Future<?> f : futures) f.get(15, TimeUnit.SECONDS);
        pool.shutdown();

        assertEquals(1, successes.get(), "Exactly ONE concurrent booking must succeed for a 1-room inventory");
        assertEquals(threads - 1, rejections.get(), "All other concurrent attempts must be rejected");

        // Clean up test business (cascades rooms, bookings, customers, settings, members)
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(owner, null, Collections.emptyList()));
        businessRepository.deleteById(biz.id());
        userRepository.deleteById(owner.getId());
        SecurityContextHolder.clearContext();
    }
}
