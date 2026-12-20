package com.servicescheduler.service;

import com.servicescheduler.common.exception.DomainValidationException;
import com.servicescheduler.common.exception.ResourceNotFoundException;
import com.servicescheduler.dto.AvailabilityResponse;
import com.servicescheduler.entity.Dealership;
import com.servicescheduler.entity.ServiceBay;
import com.servicescheduler.entity.ServiceType;
import com.servicescheduler.entity.Technician;
import com.servicescheduler.repository.AppointmentRepository;
import com.servicescheduler.repository.DealershipRepository;
import com.servicescheduler.repository.ServiceBayRepository;
import com.servicescheduler.repository.ServiceTypeRepository;
import com.servicescheduler.repository.TechnicianRepository;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AvailabilityService {

    private final DealershipRepository dealershipRepository;
    private final ServiceTypeRepository serviceTypeRepository;
    private final TechnicianRepository technicianRepository;
    private final ServiceBayRepository serviceBayRepository;
    private final AppointmentRepository appointmentRepository;
    private final BusinessHoursValidator businessHoursValidator;
    private final MeterRegistry meterRegistry;

    @Transactional(readOnly = true)
    public AvailabilityResponse checkAvailability(UUID dealershipId, UUID serviceTypeId, Instant startTime) {
        Timer.Sample sample = Timer.start(meterRegistry);
        try {
            Dealership dealership = dealershipRepository.findById(dealershipId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "DEALERSHIP_NOT_FOUND", "Dealership not found: " + dealershipId));

            ServiceType serviceType = serviceTypeRepository.findById(serviceTypeId)
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "SERVICE_TYPE_NOT_FOUND", "ServiceType not found: " + serviceTypeId));

            if (!serviceType.getDealershipId().equals(dealershipId)) {
                throw new DomainValidationException(
                        "SERVICE_TYPE_DEALERSHIP_MISMATCH",
                        "ServiceType does not belong to dealership: " + dealershipId);
            }

            businessHoursValidator.validateFutureStart(startTime);

            int durationMinutes = serviceType.getDurationMinutes();
            if (!dealership.isActive() || !serviceType.isActive()) {
                return new AvailabilityResponse(false, durationMinutes, 0, 0, false);
            }

            Instant endTime = startTime.plusSeconds(durationMinutes * 60L);
            boolean withinHours = businessHoursValidator.isWithinBusinessHours(
                    dealershipId, dealership.getTimezone(), startTime, endTime);

            if (!withinHours) {
                return new AvailabilityResponse(false, durationMinutes, 0, 0, false);
            }

            List<Long> requiredQualIds = serviceTypeRepository.findRequiredQualificationIds(serviceTypeId);
            List<Technician> eligibleTechs = requiredQualIds.isEmpty()
                    ? technicianRepository.findByDealershipIdAndActiveTrueOrderByIdAsc(dealershipId)
                    : technicianRepository.findQualifiedActiveTechnicians(
                            dealershipId, requiredQualIds, requiredQualIds.size());

            List<ServiceBay> activeBays = serviceBayRepository.findByDealershipIdAndActiveTrueOrderByIdAsc(dealershipId);

            int availableTechCount = countAvailableTechs(eligibleTechs, startTime, endTime);
            int availableBayCount = countAvailableBays(activeBays, startTime, endTime);
            boolean available = availableTechCount > 0 && availableBayCount > 0;

            return new AvailabilityResponse(available, durationMinutes, availableTechCount, availableBayCount, true);
        } finally {
            sample.stop(meterRegistry.timer("appointments.availability.duration"));
        }
    }

    private int countAvailableTechs(List<Technician> techs, Instant startTime, Instant endTime) {
        if (techs.isEmpty()) {
            return 0;
        }
        List<UUID> techIds = techs.stream().map(Technician::getId).toList();
        Set<UUID> busyIds = new HashSet<>(appointmentRepository.findBusyTechnicianIds(techIds, startTime, endTime));
        return (int) techIds.stream().filter(id -> !busyIds.contains(id)).count();
    }

    private int countAvailableBays(List<ServiceBay> bays, Instant startTime, Instant endTime) {
        if (bays.isEmpty()) {
            return 0;
        }
        List<UUID> bayIds = bays.stream().map(ServiceBay::getId).toList();
        Set<UUID> busyIds = new HashSet<>(appointmentRepository.findBusyBayIds(bayIds, startTime, endTime));
        return (int) bayIds.stream().filter(id -> !busyIds.contains(id)).count();
    }
}
