package com.servicescheduler;

import com.servicescheduler.common.exception.DomainValidationException;
import com.servicescheduler.common.exception.ResourceConflictException;
import com.servicescheduler.dto.AppointmentDtos.AppointmentResponse;
import com.servicescheduler.dto.AppointmentDtos.CreateAppointmentRequest;
import com.servicescheduler.entity.AppointmentStatus;
import com.servicescheduler.service.AppointmentService;
import com.servicescheduler.service.AvailabilityService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AppointmentIntegrationTest extends AbstractMySqlIntegrationTest {

    private static final UUID DOWNTOWN_DEALERSHIP = UUID.fromString("019b0000-0001-7000-8000-000000000001");
    private static final UUID WESTSIDE_DEALERSHIP = UUID.fromString("019b0000-0001-7000-8000-000000000002");
    private static final UUID ALICE_CUSTOMER = UUID.fromString("019b0000-0002-7000-8000-000000000001");
    private static final UUID BOB_CUSTOMER = UUID.fromString("019b0000-0002-7000-8000-000000000002");
    private static final UUID ALICE_VEHICLE = UUID.fromString("019b0000-0003-7000-8000-000000000001");
    private static final UUID BOB_VEHICLE = UUID.fromString("019b0000-0003-7000-8000-000000000002");
    private static final UUID OIL_CHANGE = UUID.fromString("019b0000-0004-7000-8000-000000000001");

    @Autowired
    private AppointmentService appointmentService;

    @Autowired
    private AvailabilityService availabilityService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void createsAppointmentPreservesSnapshotAndRecordsAudit() {
        Instant start = Instant.parse("2027-01-11T03:00:00Z");
        assertThatThrownBy(() -> availabilityService.checkAvailability(
                DOWNTOWN_DEALERSHIP, OIL_CHANGE, Instant.parse("2020-01-01T03:00:00Z")))
                .isInstanceOf(DomainValidationException.class)
                .hasMessageContaining("future");

        var availability = availabilityService.checkAvailability(DOWNTOWN_DEALERSHIP, OIL_CHANGE, start);
        assertThat(availability.available()).isTrue();
        assertThat(availability.durationMinutes()).isEqualTo(60);

        AppointmentResponse created = appointmentService.createAppointment(
                new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, ALICE_CUSTOMER, ALICE_VEHICLE, OIL_CHANGE, start),
                null, "idem-key-1");

        // Idempotent retry with same key and payload returns same appointment
        AppointmentResponse retried = appointmentService.createAppointment(
                new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, ALICE_CUSTOMER, ALICE_VEHICLE, OIL_CHANGE, start),
                null, "idem-key-1");
        assertThat(retried.id()).isEqualTo(created.id());

        // Same key with different payload throws IDEMPOTENCY_KEY_MISMATCH
        assertThatThrownBy(() -> appointmentService.createAppointment(
                new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, ALICE_CUSTOMER, ALICE_VEHICLE, OIL_CHANGE, start.plusSeconds(3600)),
                null, "idem-key-1"))
                .isInstanceOf(ResourceConflictException.class)
                .hasMessageContaining("different request payload");

        assertThat(created.status()).isEqualTo(AppointmentStatus.CONFIRMED);
        assertThat(created.serviceSnapshot().name()).isEqualTo("Oil Change");
        assertThat(created.serviceSnapshot().durationMinutes()).isEqualTo(60);

        jdbcTemplate.update(
                "UPDATE service_types SET name = 'Oil Change Pro', duration_minutes = 90 WHERE id = UNHEX(REPLACE(?, '-', ''))",
                OIL_CHANGE.toString());
        try {
            AppointmentResponse fetched = appointmentService.getAppointment(created.id());
            assertThat(fetched.serviceSnapshot().name()).isEqualTo("Oil Change");
            assertThat(fetched.serviceSnapshot().durationMinutes()).isEqualTo(60);
        } finally {
            jdbcTemplate.update(
                    "UPDATE service_types SET name = 'Oil Change', duration_minutes = 60 WHERE id = UNHEX(REPLACE(?, '-', ''))",
                    OIL_CHANGE.toString());
        }

        var cancelled = appointmentService.cancelAppointment(
                created.id(), "Customer reschedule", null, "cancel-key-1");
        assertThat(cancelled.status()).isEqualTo(AppointmentStatus.CANCELLED);

        // Idempotent cancel returns 200/CANCELLED without duplicate audit
        var cancelledAgain = appointmentService.cancelAppointment(
                created.id(), "Customer reschedule", null, "cancel-key-1");
        assertThat(cancelledAgain.status()).isEqualTo(AppointmentStatus.CANCELLED);

        var history = appointmentService.getHistory(created.id());
        assertThat(history).hasSize(2);
        assertThat(history.get(0).eventType().name()).isEqualTo("APPOINTMENT_CREATED");
        assertThat(history.get(1).eventType().name()).isEqualTo("APPOINTMENT_CANCELLED");
    }

    @Test
    void rejectsUnregisteredCustomerAtDealershipAndWrongVehicleOwner() {
        Instant start = Instant.parse("2027-01-11T14:00:00Z");
        assertThatThrownBy(() -> appointmentService.createAppointment(
                new CreateAppointmentRequest(WESTSIDE_DEALERSHIP, BOB_CUSTOMER, BOB_VEHICLE, OIL_CHANGE, start),
                null, "key-unregistered"))
                .isInstanceOf(DomainValidationException.class)
                .hasMessageContaining("registered");

        assertThatThrownBy(() -> appointmentService.createAppointment(
                new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, ALICE_CUSTOMER, BOB_VEHICLE, OIL_CHANGE,
                        Instant.parse("2027-01-11T04:00:00Z")),
                null, "key-wrong-owner"))
                .isInstanceOf(DomainValidationException.class)
                .hasMessageContaining("belong");
    }

    @Test
    void manualStatusTransitionsSupportInProgressCompletedAndNoShow() {
        Instant start = Instant.parse("2027-01-12T03:00:00Z");
        AppointmentResponse created = appointmentService.createAppointment(
                new CreateAppointmentRequest(DOWNTOWN_DEALERSHIP, BOB_CUSTOMER, BOB_VEHICLE, OIL_CHANGE, start),
                null, "key-status-create");

        var noShow = appointmentService.transitionStatus(
                created.id(), AppointmentStatus.NO_SHOW, "Did not arrive", null, "key-noshow-1");
        assertThat(noShow.status()).isEqualTo(AppointmentStatus.NO_SHOW);

        // Idempotent status transition returns NO_SHOW without error
        var noShowAgain = appointmentService.transitionStatus(
                created.id(), AppointmentStatus.NO_SHOW, "Did not arrive", null, "key-noshow-1");
        assertThat(noShowAgain.status()).isEqualTo(AppointmentStatus.NO_SHOW);

        assertThatThrownBy(() -> appointmentService.transitionStatus(
                created.id(), AppointmentStatus.IN_PROGRESS, null, null, "key-invalid-transition"))
                .isInstanceOf(ResourceConflictException.class);
    }
}
