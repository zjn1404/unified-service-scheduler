package com.servicescheduler;

import com.servicescheduler.common.exception.ResourceConflictException;
import com.servicescheduler.dto.AppointmentDtos.AppointmentResponse;
import com.servicescheduler.dto.AppointmentDtos.CreateAppointmentRequest;
import com.servicescheduler.repository.AppointmentRepository;
import com.servicescheduler.service.AppointmentAuditService;
import com.servicescheduler.service.AppointmentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

class AppointmentConcurrencyTest extends AbstractMySqlIntegrationTest {

    private static final UUID DOWNTOWN_DEALERSHIP = UUID.fromString("019b0000-0001-7000-8000-000000000001");
    private static final UUID ALICE_CUSTOMER = UUID.fromString("019b0000-0002-7000-8000-000000000001");
    private static final UUID BOB_CUSTOMER = UUID.fromString("019b0000-0002-7000-8000-000000000002");
    private static final UUID ALICE_VEHICLE = UUID.fromString("019b0000-0003-7000-8000-000000000001");
    private static final UUID BOB_VEHICLE = UUID.fromString("019b0000-0003-7000-8000-000000000002");
    private static final UUID OIL_CHANGE = UUID.fromString("019b0000-0004-7000-8000-000000000001");
    private static final UUID TIRE_REPLACEMENT = UUID.fromString("019b0000-0004-7000-8000-000000000003");
    private static final UUID ENGINE_REPAIR = UUID.fromString("019b0000-0004-7000-8000-000000000004");
    private static final UUID BAY_2 = UUID.fromString("019b0000-0006-7000-8000-000000000002");
    private static final UUID BAY_3 = UUID.fromString("019b0000-0006-7000-8000-000000000003");

    @Autowired
    private AppointmentService appointmentService;

    @Autowired
    private AppointmentRepository appointmentRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoSpyBean
    private AppointmentAuditService auditService;

    @Test
    void test1_sameTechnicianOverlappingRequests_onlyOneSucceeds() throws Exception {
        Instant start = Instant.parse("2027-02-01T02:00:00Z");
        List<Outcome> outcomes = runConcurrently(
                () -> appointmentService.createAppointment(
                        new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, ALICE_CUSTOMER, ALICE_VEHICLE, TIRE_REPLACEMENT, start), null, "c-t1-a"),
                () -> appointmentService.createAppointment(
                        new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, BOB_CUSTOMER, BOB_VEHICLE, TIRE_REPLACEMENT, start), null, "c-t1-b")
        );
        assertThat(outcomes.stream().filter(Outcome::succeeded)).hasSize(1);
        assertThat(outcomes.stream().filter(o -> o.error instanceof ResourceConflictException)).hasSize(1);
    }

    @Test
    void test2_sameServiceBayOverlappingRequests_onlyOneSucceeds() throws Exception {
        // Deactivate Bay 2 and Bay 3 so only Bay 1 is active, while 2 technicians (John & Sarah) are eligible for Oil Change
        setBaysActive(false, BAY_2, BAY_3);
        try {
            Instant start = Instant.parse("2027-02-01T05:00:00Z");
            List<Outcome> outcomes = runConcurrently(
                    () -> appointmentService.createAppointment(
                            new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, ALICE_CUSTOMER, ALICE_VEHICLE, OIL_CHANGE, start), null, "c-t2-onlybay-a"),
                    () -> appointmentService.createAppointment(
                            new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, BOB_CUSTOMER, BOB_VEHICLE, OIL_CHANGE, start), null, "c-t2-onlybay-b")
            );
            assertThat(outcomes.stream().filter(Outcome::succeeded)).hasSize(1);
            assertThat(outcomes.stream().filter(o -> o.error instanceof ResourceConflictException)).hasSize(1);
        } finally {
            setBaysActive(true, BAY_2, BAY_3);
        }
    }

    @Test
    void test3_sameTechnicianAndBay_onlyOneSucceeds() throws Exception {
        // Only Bay 1 active and only John qualified for Tire Replacement
        setBaysActive(false, BAY_2, BAY_3);
        try {
            Instant start = Instant.parse("2027-02-01T07:00:00Z");
            List<Outcome> outcomes = runConcurrently(
                    () -> appointmentService.createAppointment(
                            new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, ALICE_CUSTOMER, ALICE_VEHICLE, TIRE_REPLACEMENT, start), null, "c-t3-a"),
                    () -> appointmentService.createAppointment(
                            new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, BOB_CUSTOMER, BOB_VEHICLE, TIRE_REPLACEMENT, start), null, "c-t3-b")
            );
            assertThat(outcomes.stream().filter(Outcome::succeeded)).hasSize(1);
            assertThat(outcomes.stream().filter(o -> o.error instanceof ResourceConflictException)).hasSize(1);
        } finally {
            setBaysActive(true, BAY_2, BAY_3);
        }
    }

    @Test
    void test4_alternativeResources_bothSucceedWithDistinctTechAndBay() throws Exception {
        Instant start = Instant.parse("2027-02-02T02:00:00Z");
        List<Outcome> outcomes = runConcurrently(
                () -> appointmentService.createAppointment(
                        new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, ALICE_CUSTOMER, ALICE_VEHICLE, OIL_CHANGE, start), null, "c-t4-a"),
                () -> appointmentService.createAppointment(
                        new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, BOB_CUSTOMER, BOB_VEHICLE, OIL_CHANGE, start), null, "c-t4-b")
        );
        assertThat(outcomes.stream().filter(Outcome::succeeded)).hasSize(2);
        AppointmentResponse first = outcomes.get(0).response;
        AppointmentResponse second = outcomes.get(1).response;
        assertThat(first.technician().id()).isNotEqualTo(second.technician().id());
        assertThat(first.serviceBay().id()).isNotEqualTo(second.serviceBay().id());
    }

    @Test
    void test5_adjacentAppointments_bothSucceed() throws Exception {
        Instant slot1 = Instant.parse("2027-02-03T03:00:00Z");
        Instant slot2 = Instant.parse("2027-02-03T05:00:00Z");
        List<Outcome> outcomes = runConcurrently(
                () -> appointmentService.createAppointment(
                        new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, ALICE_CUSTOMER, ALICE_VEHICLE, TIRE_REPLACEMENT, slot1), null, "c-t5-a"),
                () -> appointmentService.createAppointment(
                        new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, BOB_CUSTOMER, BOB_VEHICLE, TIRE_REPLACEMENT, slot2), null, "c-t5-b")
        );
        assertThat(outcomes.stream().filter(Outcome::succeeded)).hasSize(2);
    }

    @Test
    void test6_cancellationFollowedByRebooking_succeeds() {
        Instant start = Instant.parse("2027-02-04T02:00:00Z");
        AppointmentResponse first = appointmentService.createAppointment(
                new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, ALICE_CUSTOMER, ALICE_VEHICLE, ENGINE_REPAIR, start), null, "c-t6-a");

        appointmentService.cancelAppointment(first.id(), "Cancelled", null, "c-t6-cancel");

        AppointmentResponse rebooked = appointmentService.createAppointment(
                new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, BOB_CUSTOMER, BOB_VEHICLE, ENGINE_REPAIR, start), null, "c-t6-b");
        assertThat(rebooked.technician().id()).isEqualTo(first.technician().id());
    }

    @Test
    void test7_auditInsertionFailure_rollsBackAppointment() {
        long beforeCount = appointmentRepository.count();
        Instant start = Instant.parse("2027-02-05T02:00:00Z");
        doThrow(new RuntimeException("Simulated audit failure"))
                .when(auditService).recordCreated(any(), any(), any(), any());

        assertThatThrownBy(() -> appointmentService.createAppointment(
                new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, ALICE_CUSTOMER, ALICE_VEHICLE, OIL_CHANGE, start), null, "c-t7-a"))
                .isInstanceOf(RuntimeException.class);

        assertThat(appointmentRepository.count()).isEqualTo(beforeCount);
    }

    @Test
    void test8_sameVehicleDifferentTechniciansAndBays_onlyOneSucceeds() throws Exception {
        // Alice's vehicle booked simultaneously twice for Oil Change (2 techs & 3 bays available)
        Instant start = Instant.parse("2027-02-06T02:00:00Z");
        List<Outcome> outcomes = runConcurrently(
                () -> appointmentService.createAppointment(
                        new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, ALICE_CUSTOMER, ALICE_VEHICLE, OIL_CHANGE, start), null, "c-t8-a"),
                () -> appointmentService.createAppointment(
                        new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, ALICE_CUSTOMER, ALICE_VEHICLE, OIL_CHANGE, start), null, "c-t8-b")
        );
        assertThat(outcomes.stream().filter(Outcome::succeeded)).hasSize(1);
        assertThat(outcomes.stream().filter(o -> o.error instanceof ResourceConflictException)).hasSize(1);
    }

    @Test
    void test9_simultaneousSameIdempotencyKey_executesOnceAndReturnsSameAppointment() throws Exception {
        Instant start = Instant.parse("2027-02-08T02:00:00Z"); // Monday 09:00+07:00
        CreateAppointmentRequest req = new CreateAppointmentRequest(
                DOWNTOWN_DEALERSHIP, ALICE_CUSTOMER, ALICE_VEHICLE, OIL_CHANGE, start);
        List<Outcome> outcomes = runConcurrently(
                () -> appointmentService.createAppointment(req, null, "c-t9-shared-key"),
                () -> appointmentService.createAppointment(req, null, "c-t9-shared-key")
        );
        assertThat(outcomes.stream().filter(Outcome::succeeded)).hasSize(2);
        assertThat(outcomes.get(0).response.id()).isEqualTo(outcomes.get(1).response.id());
    }

    private void setBaysActive(boolean active, UUID... bayIds) {
        for (UUID id : bayIds) {
            jdbcTemplate.update(
                    "UPDATE service_bays SET active = ? WHERE id = UNHEX(REPLACE(?, '-', ''))",
                    active, id.toString());
        }
    }

    private List<Outcome> runConcurrently(Callable<AppointmentResponse> task1, Callable<AppointmentResponse> task2)
            throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Outcome>> futures = new ArrayList<>();
            for (Callable<AppointmentResponse> task : List.of(task1, task2)) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        return new Outcome(task.call(), null);
                    } catch (Throwable t) {
                        return new Outcome(null, t);
                    }
                }));
            }
            ready.await();
            go.countDown();
            List<Outcome> results = new ArrayList<>();
            for (Future<Outcome> f : futures) {
                results.add(f.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private record Outcome(AppointmentResponse response, Throwable error) {
        boolean succeeded() {
            return response != null && error == null;
        }
    }
}
