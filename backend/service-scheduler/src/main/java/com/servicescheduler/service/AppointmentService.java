package com.servicescheduler.service;

import com.servicescheduler.common.exception.DomainValidationException;
import com.servicescheduler.common.exception.ResourceNotFoundException;
import com.servicescheduler.dto.AppointmentDtos.AppointmentAuditResponse;
import com.servicescheduler.dto.AppointmentDtos.AppointmentResponse;
import com.servicescheduler.dto.AppointmentDtos.CreateAppointmentRequest;
import com.servicescheduler.dto.AppointmentDtos.PagedResponse;
import com.servicescheduler.dto.AppointmentDtos.ResourceSummaryDto;
import com.servicescheduler.dto.AppointmentDtos.ServiceSnapshotDto;
import com.servicescheduler.entity.ActorType;
import com.servicescheduler.entity.Appointment;
import com.servicescheduler.entity.AppointmentStatus;
import com.servicescheduler.entity.AuditEventType;
import com.servicescheduler.entity.Dealership;
import com.servicescheduler.entity.ServiceBay;
import com.servicescheduler.entity.ServiceType;
import com.servicescheduler.entity.Technician;
import com.servicescheduler.entity.Vehicle;
import com.servicescheduler.repository.AppointmentAuditRepository;
import com.servicescheduler.repository.AppointmentRepository;
import com.servicescheduler.repository.CustomerRepository;
import com.servicescheduler.repository.DealershipCustomerRepository;
import com.servicescheduler.repository.DealershipRepository;
import com.servicescheduler.repository.ServiceBayRepository;
import com.servicescheduler.repository.ServiceTypeRepository;
import com.servicescheduler.repository.TechnicianRepository;
import com.servicescheduler.repository.VehicleRepository;
import com.servicescheduler.service.SchedulingService.BookingResult;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AppointmentService {

    private final DealershipRepository dealershipRepository;
    private final CustomerRepository customerRepository;
    private final DealershipCustomerRepository dealershipCustomerRepository;
    private final VehicleRepository vehicleRepository;
    private final ServiceTypeRepository serviceTypeRepository;
    private final TechnicianRepository technicianRepository;
    private final ServiceBayRepository serviceBayRepository;
    private final AppointmentRepository appointmentRepository;
    private final AppointmentAuditRepository auditRepository;
    private final SchedulingService schedulingService;
    private final IdempotencyService idempotencyService;

    /**
     * Intentionally non-transactional: checks Redis idempotency first, validates non-contentious data,
     * then delegates to SchedulingService which manages isolated locking transactions and bounded retries.
     */
    public AppointmentResponse createAppointment(CreateAppointmentRequest req, UUID actorId, String idempotencyKey) {
        return idempotencyService.executeIdempotent(
                "create_appointment",
                idempotencyKey,
                req,
                AppointmentResponse.class,
                () -> doCreateAppointment(req, actorId)
        );
    }

    private AppointmentResponse doCreateAppointment(CreateAppointmentRequest req, UUID actorId) {
        Dealership dealership = dealershipRepository.findById(req.dealershipId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "DEALERSHIP_NOT_FOUND", "Dealership not found: " + req.dealershipId()));
        if (!dealership.isActive()) {
            throw new DomainValidationException("DEALERSHIP_INACTIVE", "Dealership is not active.");
        }

        if (!customerRepository.existsById(req.customerId())) {
            throw new ResourceNotFoundException("CUSTOMER_NOT_FOUND", "Customer not found: " + req.customerId());
        }
        if (!dealershipCustomerRepository.existsByIdDealershipIdAndIdCustomerId(req.dealershipId(), req.customerId())) {
            throw new DomainValidationException(
                    "CUSTOMER_NOT_REGISTERED_AT_DEALERSHIP",
                    "Customer must be registered with the dealership before booking.");
        }

        Vehicle vehicle = vehicleRepository.findById(req.vehicleId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "VEHICLE_NOT_FOUND", "Vehicle not found: " + req.vehicleId()));
        if (!vehicle.getCustomerId().equals(req.customerId())) {
            throw new DomainValidationException(
                    "VEHICLE_OWNERSHIP_MISMATCH", "Vehicle does not belong to the specified customer.");
        }

        ServiceType serviceType = serviceTypeRepository.findById(req.serviceTypeId())
                .orElseThrow(() -> new ResourceNotFoundException(
                        "SERVICE_TYPE_NOT_FOUND", "ServiceType not found: " + req.serviceTypeId()));
        if (!serviceType.getDealershipId().equals(req.dealershipId())) {
            throw new DomainValidationException(
                    "SERVICE_TYPE_DEALERSHIP_MISMATCH", "ServiceType does not belong to the specified dealership.");
        }
        if (!serviceType.isActive()) {
            throw new DomainValidationException("SERVICE_TYPE_INACTIVE", "ServiceType is not active.");
        }

        UUID effectiveActorId = actorId != null ? actorId : req.customerId();
        ActorType actorType = actorId != null ? ActorType.STAFF : ActorType.CUSTOMER;

        BookingResult booking = schedulingService.allocateAndBook(
                dealership,
                req.customerId(),
                req.vehicleId(),
                serviceType,
                req.startTime(),
                effectiveActorId,
                actorType
        );
        return toResponse(booking.appointment(), booking.technicianName(), booking.serviceBayName());
    }

    @Transactional(readOnly = true)
    public AppointmentResponse getAppointment(UUID id) {
        Appointment appointment = appointmentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "APPOINTMENT_NOT_FOUND", "Appointment not found: " + id));
        return toResponseWithLookup(appointment);
    }

    @Transactional(readOnly = true)
    public PagedResponse<AppointmentResponse> listAppointments(
            UUID dealershipId,
            UUID customerId,
            LocalDate date,
            Instant from,
            Instant to,
            int page,
            int size) {
        Dealership dealership = dealershipRepository.findById(dealershipId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "DEALERSHIP_NOT_FOUND", "Dealership not found: " + dealershipId));

        Instant effectiveFrom = from;
        Instant effectiveTo = to;
        if (date != null) {
            ZoneId zone = ZoneId.of(dealership.getTimezone());
            effectiveFrom = date.atStartOfDay(zone).toInstant();
            effectiveTo = date.plusDays(1).atStartOfDay(zone).toInstant();
        }

        int boundedSize = Math.min(Math.max(size, 1), 100);
        int boundedPage = Math.max(page, 0);

        Page<Appointment> result = appointmentRepository.findByFilters(
                dealershipId, customerId, effectiveFrom, effectiveTo, PageRequest.of(boundedPage, boundedSize));

        List<AppointmentResponse> content = result.getContent().stream()
                .map(this::toResponseWithLookup)
                .toList();

        return new PagedResponse<>(
                content,
                result.getNumber(),
                result.getSize(),
                result.getTotalElements(),
                result.getTotalPages()
        );
    }

    public AppointmentResponse cancelAppointment(UUID id, String reason, UUID actorId, String idempotencyKey) {
        return idempotencyService.executeIdempotent(
                "cancel_appointment",
                idempotencyKey,
                new CancelIdempotencyPayload(id, reason),
                AppointmentResponse.class,
                () -> {
                    ActorType actorType = actorId != null ? ActorType.STAFF : ActorType.SYSTEM;
                    Appointment updated = schedulingService.transitionStatus(
                            id,
                            AppointmentStatus.CANCELLED,
                            AuditEventType.APPOINTMENT_CANCELLED,
                            reason,
                            actorId,
                            actorType
                    );
                    return toResponseWithLookup(updated);
                }
        );
    }

    public AppointmentResponse transitionStatus(
            UUID id,
            AppointmentStatus targetStatus,
            String reason,
            UUID actorId,
            String idempotencyKey) {
        return idempotencyService.executeIdempotent(
                "transition_status",
                idempotencyKey,
                new StatusIdempotencyPayload(id, targetStatus, reason),
                AppointmentResponse.class,
                () -> {
                    if (targetStatus != AppointmentStatus.IN_PROGRESS
                            && targetStatus != AppointmentStatus.COMPLETED
                            && targetStatus != AppointmentStatus.NO_SHOW) {
                        throw new DomainValidationException(
                                "UNSUPPORTED_STATUS_TARGET",
                                "Manual status transition only supports IN_PROGRESS, COMPLETED, or NO_SHOW.");
                    }
                    ActorType actorType = actorId != null ? ActorType.STAFF : ActorType.SYSTEM;
                    Appointment updated = schedulingService.transitionStatus(
                            id,
                            targetStatus,
                            AuditEventType.STATUS_CHANGED,
                            reason,
                            actorId,
                            actorType
                    );
                    return toResponseWithLookup(updated);
                }
        );
    }

    private record CancelIdempotencyPayload(UUID appointmentId, String reason) {}
    private record StatusIdempotencyPayload(UUID appointmentId, AppointmentStatus status, String reason) {}

    @Transactional(readOnly = true)
    public List<AppointmentAuditResponse> getHistory(UUID appointmentId) {
        if (!appointmentRepository.existsById(appointmentId)) {
            throw new ResourceNotFoundException(
                    "APPOINTMENT_NOT_FOUND", "Appointment not found: " + appointmentId);
        }
        return auditRepository.findByAppointmentIdOrderByOccurredAtAscIdAsc(appointmentId).stream()
                .map(a -> new AppointmentAuditResponse(
                        a.getId(),
                        a.getAppointmentId(),
                        a.getEventType(),
                        a.getActorId(),
                        a.getActorType(),
                        a.getOldValues(),
                        a.getNewValues(),
                        a.getOccurredAt()
                ))
                .toList();
    }

    private AppointmentResponse toResponseWithLookup(Appointment a) {
        String techName = technicianRepository.findById(a.getTechnicianId())
                .map(Technician::getName)
                .orElse("Unknown");
        String bayName = serviceBayRepository.findById(a.getServiceBayId())
                .map(ServiceBay::getName)
                .orElse("Unknown");
        return toResponse(a, techName, bayName);
    }

    private AppointmentResponse toResponse(Appointment a, String techName, String bayName) {
        return new AppointmentResponse(
                a.getId(),
                a.getDealershipId(),
                a.getCustomerId(),
                a.getVehicleId(),
                a.getServiceTypeId(),
                new ServiceSnapshotDto(
                        a.getServiceNameSnapshot(),
                        a.getServiceDescriptionSnapshot(),
                        a.getServiceDurationMinutesSnapshot()
                ),
                a.getStatus(),
                new ResourceSummaryDto(a.getTechnicianId(), techName),
                new ResourceSummaryDto(a.getServiceBayId(), bayName),
                a.getStartTime(),
                a.getEndTime()
        );
    }
}
