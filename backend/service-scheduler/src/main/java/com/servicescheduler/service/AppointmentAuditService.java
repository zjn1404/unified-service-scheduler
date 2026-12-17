package com.servicescheduler.service;

import com.servicescheduler.common.id.UuidGenerator;
import com.servicescheduler.entity.ActorType;
import com.servicescheduler.entity.Appointment;
import com.servicescheduler.entity.AppointmentAudit;
import com.servicescheduler.entity.AppointmentStatus;
import com.servicescheduler.entity.AuditEventType;
import com.servicescheduler.repository.AppointmentAuditRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AppointmentAuditService {

    private final AppointmentAuditRepository auditRepository;
    private final UuidGenerator uuidGenerator;

    public void recordCreated(Appointment appointment, UUID actorId, ActorType actorType, Instant occurredAt) {
        Map<String, Object> newValues = new LinkedHashMap<>();
        newValues.put("status", appointment.getStatus().name());
        newValues.put("technicianId", appointment.getTechnicianId().toString());
        newValues.put("serviceBayId", appointment.getServiceBayId().toString());
        newValues.put("serviceTypeId", appointment.getServiceTypeId().toString());
        newValues.put("startTime", appointment.getStartTime().toString());
        newValues.put("endTime", appointment.getEndTime().toString());

        auditRepository.save(AppointmentAudit.record(
                uuidGenerator.nextId(),
                appointment.getId(),
                AuditEventType.APPOINTMENT_CREATED,
                actorId,
                actorType,
                null,
                newValues,
                occurredAt
        ));
    }

    public void recordStatusChanged(
            Appointment appointment,
            AppointmentStatus previousStatus,
            AuditEventType eventType,
            String reason,
            UUID actorId,
            ActorType actorType,
            Instant occurredAt) {
        Map<String, Object> oldValues = Map.of("status", previousStatus.name());
        Map<String, Object> newValues = new LinkedHashMap<>();
        newValues.put("status", appointment.getStatus().name());
        if (reason != null && !reason.isBlank()) {
            newValues.put("reason", reason);
        }

        auditRepository.save(AppointmentAudit.record(
                uuidGenerator.nextId(),
                appointment.getId(),
                eventType,
                actorId,
                actorType,
                oldValues,
                newValues,
                occurredAt
        ));
    }
}
