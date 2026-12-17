package com.servicescheduler.repository;

import com.servicescheduler.entity.BusinessHours;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface BusinessHoursRepository extends JpaRepository<BusinessHours, BusinessHours.BusinessHoursId> {
    Optional<BusinessHours> findByIdDealershipIdAndIdDayOfWeek(UUID dealershipId, Byte dayOfWeek);
}
