package com.servicescheduler.service;

import com.servicescheduler.common.exception.ResourceConflictException;
import com.servicescheduler.common.exception.ResourceNotFoundException;
import com.servicescheduler.common.id.UuidGenerator;
import com.servicescheduler.entity.ActorType;
import com.servicescheduler.entity.Appointment;
import com.servicescheduler.entity.AppointmentStatus;
import com.servicescheduler.entity.AuditEventType;
import com.servicescheduler.entity.ServiceBay;
import com.servicescheduler.entity.Technician;
import com.servicescheduler.entity.Vehicle;
import com.servicescheduler.repository.AppointmentRepository;
import com.servicescheduler.repository.ServiceBayRepository;
import com.servicescheduler.repository.TechnicianRepository;
import com.servicescheduler.repository.VehicleRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

/**
 * Executes individual locking transaction attempts using READ_COMMITTED and PROPAGATION_REQUIRES_NEW.
 * Always acquires locks in strict order: ServiceBay -> Technician -> Vehicle -> Appointment.
 */
@Component
public class BookingAttemptTx {

    private final TransactionTemplate txTemplate;
    private final ServiceBayRepository serviceBayRepository;
    private final TechnicianRepository technicianRepository;
    private final VehicleRepository vehicleRepository;
    private final AppointmentRepository appointmentRepository;
    private final AppointmentAuditService auditService;
    private final UuidGenerator uuidGenerator;
    private final Clock clock;

    public BookingAttemptTx(
            PlatformTransactionManager transactionManager,
            ServiceBayRepository serviceBayRepository,
            TechnicianRepository technicianRepository,
            VehicleRepository vehicleRepository,
            AppointmentRepository appointmentRepository,
            AppointmentAuditService auditService,
            UuidGenerator uuidGenerator,
            Clock clock) {
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.txTemplate.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.serviceBayRepository = serviceBayRepository;
        this.technicianRepository = technicianRepository;
        this.vehicleRepository = vehicleRepository;
        this.appointmentRepository = appointmentRepository;
        this.auditService = auditService;
        this.uuidGenerator = uuidGenerator;
        this.clock = clock;
    }

    public BookingAttemptResult tryBook(BookingAttemptCommand cmd) {
        return txTemplate.execute(status -> {
            // 1. Lock ServiceBay
            ServiceBay bay = serviceBayRepository.findByIdForUpdate(cmd.serviceBayId()).orElse(null);
            if (bay == null || !bay.isActive()) {
                status.setRollbackOnly();
                return BookingAttemptResult.resourceUnavailable();
            }

            // 2. Lock Technician
            Technician technician = technicianRepository.findByIdForUpdate(cmd.technicianId()).orElse(null);
            if (technician == null || !technician.isActive()) {
                status.setRollbackOnly();
                return BookingAttemptResult.resourceUnavailable();
            }

            // 3. Lock Vehicle
            Vehicle vehicle = vehicleRepository.findByIdForUpdate(cmd.vehicleId()).orElse(null);
            if (vehicle == null) {
                status.setRollbackOnly();
                return BookingAttemptResult.vehicleConflict();
            }

            // 4. Fresh overlap checks under READ_COMMITTED after acquiring all resource locks
            if (appointmentRepository.existsOverlappingForVehicle(cmd.vehicleId(), cmd.startTime(), cmd.endTime())) {
                status.setRollbackOnly();
                return BookingAttemptResult.vehicleConflict();
            }
            if (appointmentRepository.existsOverlappingForBay(cmd.serviceBayId(), cmd.startTime(), cmd.endTime())) {
                status.setRollbackOnly();
                return BookingAttemptResult.resourceUnavailable();
            }
            if (appointmentRepository.existsOverlappingForTechnician(cmd.technicianId(), cmd.startTime(), cmd.endTime())) {
                status.setRollbackOnly();
                return BookingAttemptResult.resourceUnavailable();
            }

            // 4. Persist Appointment + Audit atomically
            Instant now = clock.instant();
            Appointment appointment = Appointment.createConfirmed(
                    uuidGenerator.nextId(),
                    cmd.dealershipId(),
                    cmd.customerId(),
                    cmd.vehicleId(),
                    cmd.serviceTypeId(),
                    cmd.technicianId(),
                    cmd.serviceBayId(),
                    cmd.serviceName(),
                    cmd.serviceDescription(),
                    cmd.serviceDurationMinutes(),
                    cmd.startTime(),
                    cmd.endTime(),
                    cmd.actorId(),
                    now
            );
            appointmentRepository.save(appointment);
            auditService.recordCreated(appointment, cmd.actorId(), cmd.actorType(), now);

            return BookingAttemptResult.success(appointment, technician.getName(), bay.getName());
        });
    }

    public StatusTransitionResult tryTransitionStatus(
            UUID appointmentId,
            UUID expectedBayId,
            UUID expectedTechId,
            UUID expectedVehicleId,
            AppointmentStatus targetStatus,
            AuditEventType eventType,
            String reason,
            UUID actorId,
            ActorType actorType) {
        return txTemplate.execute(status -> {
            // Strict global lock order: ServiceBay -> Technician -> Vehicle -> Appointment
            serviceBayRepository.findByIdForUpdate(expectedBayId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "SERVICE_BAY_NOT_FOUND", "ServiceBay not found: " + expectedBayId));
            technicianRepository.findByIdForUpdate(expectedTechId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "TECHNICIAN_NOT_FOUND", "Technician not found: " + expectedTechId));
            vehicleRepository.findByIdForUpdate(expectedVehicleId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "VEHICLE_NOT_FOUND", "Vehicle not found: " + expectedVehicleId));

            Appointment appointment = appointmentRepository.findByIdForUpdate(appointmentId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "APPOINTMENT_NOT_FOUND", "Appointment not found: " + appointmentId));

            if (!appointment.getServiceBayId().equals(expectedBayId)
                    || !appointment.getTechnicianId().equals(expectedTechId)
                    || !appointment.getVehicleId().equals(expectedVehicleId)) {
                status.setRollbackOnly();
                return StatusTransitionResult.ofRetryNeeded();
            }

            AppointmentStatus previous = appointment.getStatus();
            if (previous == targetStatus) {
                return StatusTransitionResult.success(appointment);
            }
            if (!previous.canTransitionTo(targetStatus)) {
                throw new ResourceConflictException(
                        "INVALID_STATUS_TRANSITION",
                        "Cannot transition appointment from " + previous + " to " + targetStatus);
            }

            Instant now = clock.instant();
            appointment.transitionStatus(targetStatus, actorId, now);
            appointmentRepository.save(appointment);
            auditService.recordStatusChanged(appointment, previous, eventType, reason, actorId, actorType, now);

            return StatusTransitionResult.success(appointment);
        });
    }

    public record BookingAttemptCommand(
            UUID dealershipId,
            UUID customerId,
            UUID vehicleId,
            UUID serviceTypeId,
            String serviceName,
            String serviceDescription,
            int serviceDurationMinutes,
            UUID serviceBayId,
            UUID technicianId,
            Instant startTime,
            Instant endTime,
            UUID actorId,
            ActorType actorType) {}

    public record BookingAttemptResult(
            Outcome outcome,
            Appointment appointment,
            String technicianName,
            String serviceBayName) {
        public enum Outcome { SUCCESS, RESOURCE_UNAVAILABLE, VEHICLE_CONFLICT }

        static BookingAttemptResult success(Appointment appointment, String techName, String bayName) {
            return new BookingAttemptResult(Outcome.SUCCESS, appointment, techName, bayName);
        }

        static BookingAttemptResult resourceUnavailable() {
            return new BookingAttemptResult(Outcome.RESOURCE_UNAVAILABLE, null, null, null);
        }

        static BookingAttemptResult vehicleConflict() {
            return new BookingAttemptResult(Outcome.VEHICLE_CONFLICT, null, null, null);
        }
    }

    public record StatusTransitionResult(boolean retryNeeded, Appointment appointment) {
        static StatusTransitionResult ofRetryNeeded() {
            return new StatusTransitionResult(true, null);
        }

        static StatusTransitionResult success(Appointment appointment) {
            return new StatusTransitionResult(false, appointment);
        }
    }
}
