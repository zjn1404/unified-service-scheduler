package com.servicescheduler.service;

import com.servicescheduler.common.exception.DomainValidationException;
import com.servicescheduler.common.exception.ResourceConflictException;
import com.servicescheduler.common.exception.ResourceNotFoundException;
import com.servicescheduler.entity.ActorType;
import com.servicescheduler.entity.Appointment;
import com.servicescheduler.entity.AppointmentStatus;
import com.servicescheduler.entity.AuditEventType;
import com.servicescheduler.entity.Dealership;
import com.servicescheduler.entity.ServiceBay;
import com.servicescheduler.entity.ServiceType;
import com.servicescheduler.entity.Technician;
import com.servicescheduler.repository.AppointmentRepository;
import com.servicescheduler.repository.ServiceBayRepository;
import com.servicescheduler.repository.ServiceTypeRepository;
import com.servicescheduler.repository.TechnicianRepository;
import com.servicescheduler.service.BookingAttemptTx.BookingAttemptCommand;
import com.servicescheduler.service.BookingAttemptTx.BookingAttemptResult;
import com.servicescheduler.service.BookingAttemptTx.StatusTransitionResult;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Sole owner of reservation allocation, overlap validation, and locking retries.
 * Intentionally NOT annotated with @Transactional so each attempt runs in an isolated transaction.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SchedulingService {

    private static final int MAX_CANDIDATE_ATTEMPTS = 10;
    private static final int MAX_DEADLOCK_RETRIES = 3;

    private final ServiceTypeRepository serviceTypeRepository;
    private final TechnicianRepository technicianRepository;
    private final ServiceBayRepository serviceBayRepository;
    private final AppointmentRepository appointmentRepository;
    private final BusinessHoursValidator businessHoursValidator;
    private final BookingAttemptTx bookingAttemptTx;
    private final MeterRegistry meterRegistry;

    public BookingResult allocateAndBook(
            Dealership dealership,
            UUID customerId,
            UUID vehicleId,
            ServiceType serviceType,
            Instant startTime,
            UUID actorId,
            ActorType actorType) {
        Timer.Sample sample = Timer.start(meterRegistry);
        String outcomeTag = "failure";
        try {
            businessHoursValidator.validateFutureStart(startTime);
            Instant endTime = startTime.plusSeconds(serviceType.getDurationMinutes() * 60L);

            if (!businessHoursValidator.isWithinBusinessHours(
                    dealership.getId(), dealership.getTimezone(), startTime, endTime)) {
                throw new DomainValidationException(
                        "OUTSIDE_BUSINESS_HOURS",
                        "Requested appointment interval falls outside dealership operating hours (08:00-20:00).");
            }

            List<Long> requiredQualIds = serviceTypeRepository.findRequiredQualificationIds(serviceType.getId());
            List<Technician> eligibleTechs = requiredQualIds.isEmpty()
                    ? technicianRepository.findByDealershipIdAndActiveTrueOrderByIdAsc(dealership.getId())
                    : technicianRepository.findQualifiedActiveTechnicians(
                            dealership.getId(), requiredQualIds, requiredQualIds.size());

            List<ServiceBay> activeBays = serviceBayRepository
                    .findByDealershipIdAndActiveTrueOrderByIdAsc(dealership.getId());

            if (eligibleTechs.isEmpty() || activeBays.isEmpty()) {
                outcomeTag = "conflict";
                throw new ResourceConflictException(
                        "NO_ELIGIBLE_RESOURCES",
                        "No qualified active technician or active service bay is configured at this dealership.");
            }

            List<CandidatePair> candidates = buildCandidatePairs(activeBays, eligibleTechs);
            int attempts = Math.min(candidates.size(), MAX_CANDIDATE_ATTEMPTS);

            for (int i = 0; i < attempts; i++) {
                CandidatePair pair = candidates.get(i);
                BookingAttemptResult result = executeWithDeadlockRetry(new BookingAttemptCommand(
                        dealership.getId(),
                        customerId,
                        vehicleId,
                        serviceType.getId(),
                        serviceType.getName(),
                        serviceType.getDescription(),
                        serviceType.getDurationMinutes(),
                        pair.bayId(),
                        pair.technicianId(),
                        startTime,
                        endTime,
                        actorId,
                        actorType
                ));

                if (result.outcome() == BookingAttemptResult.Outcome.SUCCESS) {
                    outcomeTag = "success";
                    log.info("Appointment booked id={} dealershipId={} techId={} bayId={}",
                            result.appointment().getId(), dealership.getId(), pair.technicianId(), pair.bayId());
                    return new BookingResult(
                            result.appointment(),
                            result.technicianName(),
                            result.serviceBayName());
                }
                if (result.outcome() == BookingAttemptResult.Outcome.VEHICLE_CONFLICT) {
                    outcomeTag = "conflict";
                    throw new ResourceConflictException(
                            "VEHICLE_CONFLICT",
                            "Vehicle already has an overlapping active appointment.");
                }
            }

            outcomeTag = "conflict";
            throw new ResourceConflictException(
                    "RESOURCE_CONFLICT",
                    "No qualified technician and service bay combination is available for the requested interval.");
        } finally {
            meterRegistry.counter("appointments.booking.total", "result", outcomeTag).increment();
            sample.stop(meterRegistry.timer("appointments.booking.duration", "result", outcomeTag));
        }
    }

    public Appointment transitionStatus(
            UUID appointmentId,
            AppointmentStatus targetStatus,
            AuditEventType eventType,
            String reason,
            UUID actorId,
            ActorType actorType) {
        for (int retry = 0; retry < MAX_DEADLOCK_RETRIES; retry++) {
            Appointment snapshot = appointmentRepository.findById(appointmentId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "APPOINTMENT_NOT_FOUND", "Appointment not found: " + appointmentId));
            try {
                StatusTransitionResult result = bookingAttemptTx.tryTransitionStatus(
                        appointmentId,
                        snapshot.getServiceBayId(),
                        snapshot.getTechnicianId(),
                        snapshot.getVehicleId(),
                        targetStatus,
                        eventType,
                        reason,
                        actorId,
                        actorType);
                if (!result.retryNeeded()) {
                    return result.appointment();
                }
            } catch (CannotAcquireLockException ex) {
                meterRegistry.counter("appointments.locking.retries.total", "operation", "transition").increment();
                if (retry == MAX_DEADLOCK_RETRIES - 1) {
                    throw ex;
                }
            }
        }
        throw new ResourceConflictException(
                "CONCURRENT_MODIFICATION",
                "Could not update appointment due to concurrent modifications.");
    }

    private BookingAttemptResult executeWithDeadlockRetry(BookingAttemptCommand cmd) {
        for (int retry = 0; retry < MAX_DEADLOCK_RETRIES; retry++) {
            try {
                return bookingAttemptTx.tryBook(cmd);
            } catch (CannotAcquireLockException ex) {
                meterRegistry.counter("appointments.locking.retries.total", "operation", "booking").increment();
                log.warn("Transient lock/deadlock during booking attempt techId={} bayId={} retry={}",
                        cmd.technicianId(), cmd.serviceBayId(), retry + 1);
                if (retry == MAX_DEADLOCK_RETRIES - 1) {
                    return BookingAttemptResult.resourceUnavailable();
                }
            }
        }
        return BookingAttemptResult.resourceUnavailable();
    }

    private List<CandidatePair> buildCandidatePairs(List<ServiceBay> bays, List<Technician> techs) {
        List<CandidatePair> pairs = new ArrayList<>(bays.size() * techs.size());
        for (ServiceBay bay : bays) {
            for (Technician tech : techs) {
                pairs.add(new CandidatePair(bay.getId(), tech.getId()));
            }
        }
        return pairs;
    }

    private record CandidatePair(UUID bayId, UUID technicianId) {}

    public record BookingResult(
            Appointment appointment,
            String technicianName,
            String serviceBayName) {}
}
