package com.servicescheduler.repository;

import com.servicescheduler.entity.Technician;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TechnicianRepository extends JpaRepository<Technician, UUID> {

    List<Technician> findByDealershipIdAndActiveTrueOrderByIdAsc(UUID dealershipId);

    @Query("""
            SELECT t FROM Technician t
            WHERE t.dealershipId = :dealershipId
              AND t.active = true
              AND :requiredCount = (
                  SELECT COUNT(DISTINCT tq.id.qualificationId)
                  FROM TechnicianQualification tq
                  WHERE tq.id.technicianId = t.id
                    AND tq.id.qualificationId IN :requiredQualificationIds
              )
            ORDER BY t.id ASC
            """)
    List<Technician> findQualifiedActiveTechnicians(
            UUID dealershipId,
            Collection<Long> requiredQualificationIds,
            long requiredCount);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Technician t WHERE t.id = :id")
    Optional<Technician> findByIdForUpdate(UUID id);
}
