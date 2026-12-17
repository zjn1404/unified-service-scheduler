package com.servicescheduler.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "appointments")
@Getter
@NoArgsConstructor
public class Appointment {

    @Id
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(name = "dealership_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID dealershipId;

    @Column(name = "customer_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID customerId;

    @Column(name = "vehicle_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID vehicleId;

    @Column(name = "service_type_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID serviceTypeId;

    @Column(name = "technician_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID technicianId;

    @Column(name = "service_bay_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID serviceBayId;

    @Column(name = "service_name_snapshot", nullable = false, length = 120)
    private String serviceNameSnapshot;

    @Column(name = "service_description_snapshot", length = 500)
    private String serviceDescriptionSnapshot;

    @Column(name = "service_duration_minutes_snapshot", nullable = false)
    private int serviceDurationMinutesSnapshot;

    @Column(name = "start_time", nullable = false)
    private Instant startTime;

    @Column(name = "end_time", nullable = false)
    private Instant endTime;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private AppointmentStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "created_by", columnDefinition = "BINARY(16)")
    private UUID createdBy;

    @Column(name = "updated_by", columnDefinition = "BINARY(16)")
    private UUID updatedBy;

    public static Appointment createConfirmed(
            UUID id,
            UUID dealershipId,
            UUID customerId,
            UUID vehicleId,
            UUID serviceTypeId,
            UUID technicianId,
            UUID serviceBayId,
            String serviceNameSnapshot,
            String serviceDescriptionSnapshot,
            int serviceDurationMinutesSnapshot,
            Instant startTime,
            Instant endTime,
            UUID actorId,
            Instant now) {
        Appointment a = new Appointment();
        a.id = id;
        a.dealershipId = dealershipId;
        a.customerId = customerId;
        a.vehicleId = vehicleId;
        a.serviceTypeId = serviceTypeId;
        a.technicianId = technicianId;
        a.serviceBayId = serviceBayId;
        a.serviceNameSnapshot = serviceNameSnapshot;
        a.serviceDescriptionSnapshot = serviceDescriptionSnapshot;
        a.serviceDurationMinutesSnapshot = serviceDurationMinutesSnapshot;
        a.startTime = startTime;
        a.endTime = endTime;
        a.status = AppointmentStatus.CONFIRMED;
        a.createdAt = now;
        a.updatedAt = now;
        a.createdBy = actorId;
        a.updatedBy = actorId;
        return a;
    }

    public void transitionStatus(AppointmentStatus nextStatus, UUID actorId, Instant now) {
        this.status = nextStatus;
        this.updatedAt = now;
        this.updatedBy = actorId;
    }
}
