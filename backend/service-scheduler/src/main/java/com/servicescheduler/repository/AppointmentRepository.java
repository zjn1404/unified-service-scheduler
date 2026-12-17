package com.servicescheduler.repository;

import com.servicescheduler.entity.Appointment;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppointmentRepository extends JpaRepository<Appointment, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Appointment a WHERE a.id = :id")
    Optional<Appointment> findByIdForUpdate(UUID id);

    @Query("""
            SELECT COUNT(a) > 0 FROM Appointment a
            WHERE a.serviceBayId = :serviceBayId
              AND a.status IN (com.servicescheduler.entity.AppointmentStatus.CONFIRMED,
                               com.servicescheduler.entity.AppointmentStatus.IN_PROGRESS)
              AND a.startTime < :requestedEnd
              AND a.endTime > :requestedStart
            """)
    boolean existsOverlappingForBay(UUID serviceBayId, Instant requestedStart, Instant requestedEnd);

    @Query("""
            SELECT COUNT(a) > 0 FROM Appointment a
            WHERE a.technicianId = :technicianId
              AND a.status IN (com.servicescheduler.entity.AppointmentStatus.CONFIRMED,
                               com.servicescheduler.entity.AppointmentStatus.IN_PROGRESS)
              AND a.startTime < :requestedEnd
              AND a.endTime > :requestedStart
            """)
    boolean existsOverlappingForTechnician(UUID technicianId, Instant requestedStart, Instant requestedEnd);

    @Query("""
            SELECT COUNT(a) > 0 FROM Appointment a
            WHERE a.vehicleId = :vehicleId
              AND a.status IN (com.servicescheduler.entity.AppointmentStatus.CONFIRMED,
                               com.servicescheduler.entity.AppointmentStatus.IN_PROGRESS)
              AND a.startTime < :requestedEnd
              AND a.endTime > :requestedStart
            """)
    boolean existsOverlappingForVehicle(UUID vehicleId, Instant requestedStart, Instant requestedEnd);

    @Query("""
            SELECT DISTINCT a.technicianId FROM Appointment a
            WHERE a.technicianId IN :technicianIds
              AND a.status IN (com.servicescheduler.entity.AppointmentStatus.CONFIRMED,
                               com.servicescheduler.entity.AppointmentStatus.IN_PROGRESS)
              AND a.startTime < :requestedEnd
              AND a.endTime > :requestedStart
            """)
    List<UUID> findBusyTechnicianIds(Collection<UUID> technicianIds, Instant requestedStart, Instant requestedEnd);

    @Query("""
            SELECT DISTINCT a.serviceBayId FROM Appointment a
            WHERE a.serviceBayId IN :bayIds
              AND a.status IN (com.servicescheduler.entity.AppointmentStatus.CONFIRMED,
                               com.servicescheduler.entity.AppointmentStatus.IN_PROGRESS)
              AND a.startTime < :requestedEnd
              AND a.endTime > :requestedStart
            """)
    List<UUID> findBusyBayIds(Collection<UUID> bayIds, Instant requestedStart, Instant requestedEnd);

    @Query("""
            SELECT a FROM Appointment a
            WHERE a.dealershipId = :dealershipId
              AND (:customerId IS NULL OR a.customerId = :customerId)
              AND (:from IS NULL OR a.startTime >= :from)
              AND (:to IS NULL OR a.startTime < :to)
            ORDER BY a.startTime DESC
            """)
    Page<Appointment> findByFilters(
            UUID dealershipId,
            UUID customerId,
            Instant from,
            Instant to,
            Pageable pageable);
}
