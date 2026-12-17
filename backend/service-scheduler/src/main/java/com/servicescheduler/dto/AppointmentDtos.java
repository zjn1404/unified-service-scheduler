package com.servicescheduler.dto;

import com.servicescheduler.entity.ActorType;
import com.servicescheduler.entity.AppointmentStatus;
import com.servicescheduler.entity.AuditEventType;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AppointmentDtos {
    private AppointmentDtos() {}

    public record CreateAppointmentRequest(
            @NotNull UUID dealershipId,
            @NotNull UUID customerId,
            @NotNull UUID vehicleId,
            @NotNull UUID serviceTypeId,
            @NotNull Instant startTime) {}

    public record CancelRequest(String reason) {}

    public record StatusTransitionRequest(@NotNull AppointmentStatus status, String reason) {}

    public record ServiceSnapshotDto(String name, String description, int durationMinutes) {}

    public record ResourceSummaryDto(UUID id, String name) {}

    public record AppointmentResponse(
            UUID id,
            UUID dealershipId,
            UUID customerId,
            UUID vehicleId,
            UUID serviceTypeId,
            ServiceSnapshotDto serviceSnapshot,
            AppointmentStatus status,
            ResourceSummaryDto technician,
            ResourceSummaryDto serviceBay,
            Instant startTime,
            Instant endTime) {}

    public record AppointmentAuditResponse(
            UUID id,
            UUID appointmentId,
            AuditEventType eventType,
            UUID actorId,
            ActorType actorType,
            Map<String, Object> oldValues,
            Map<String, Object> newValues,
            Instant occurredAt) {}

    public record PagedResponse<T>(
            List<T> content,
            int page,
            int size,
            long totalElements,
            int totalPages) {}
}
