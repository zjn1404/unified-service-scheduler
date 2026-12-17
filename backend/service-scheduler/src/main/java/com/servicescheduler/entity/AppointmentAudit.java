package com.servicescheduler.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "appointment_audits")
@Getter
@NoArgsConstructor
public class AppointmentAudit {

    @Id
    @Column(columnDefinition = "BINARY(16)")
    private UUID id;

    @Column(name = "appointment_id", nullable = false, columnDefinition = "BINARY(16)")
    private UUID appointmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 32)
    private AuditEventType eventType;

    @Column(name = "actor_id", columnDefinition = "BINARY(16)")
    private UUID actorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "actor_type", nullable = false, length = 32)
    private ActorType actorType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "old_values", columnDefinition = "JSON")
    private Map<String, Object> oldValues;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "new_values", columnDefinition = "JSON")
    private Map<String, Object> newValues;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    public static AppointmentAudit record(
            UUID id,
            UUID appointmentId,
            AuditEventType eventType,
            UUID actorId,
            ActorType actorType,
            Map<String, Object> oldValues,
            Map<String, Object> newValues,
            Instant occurredAt) {
        AppointmentAudit audit = new AppointmentAudit();
        audit.id = id;
        audit.appointmentId = appointmentId;
        audit.eventType = eventType;
        audit.actorId = actorId;
        audit.actorType = actorType;
        audit.oldValues = oldValues;
        audit.newValues = newValues;
        audit.occurredAt = occurredAt;
        return audit;
    }
}
