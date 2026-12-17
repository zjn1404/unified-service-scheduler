package com.servicescheduler.repository;

import com.servicescheduler.entity.ServiceType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface ServiceTypeRepository extends JpaRepository<ServiceType, UUID> {

    List<ServiceType> findByDealershipIdAndActiveTrueOrderByNameAsc(UUID dealershipId);

    @Query("""
            SELECT srq.id.qualificationId FROM ServiceRequiredQualification srq
            WHERE srq.id.serviceTypeId = :serviceTypeId
            """)
    List<Long> findRequiredQualificationIds(UUID serviceTypeId);
}
