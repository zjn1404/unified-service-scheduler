package com.servicescheduler.repository;

import com.servicescheduler.entity.AppointmentAudit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AppointmentAuditRepository extends JpaRepository<AppointmentAudit, UUID> {
    List<AppointmentAudit> findByAppointmentIdOrderByOccurredAtAscIdAsc(UUID appointmentId);
}
