package com.servicescheduler.repository;

import com.servicescheduler.entity.BusinessHours;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface BusinessHoursRepository extends JpaRepository<BusinessHours, BusinessHours.BusinessHoursId> {

    @Query("SELECT bh FROM BusinessHours bh WHERE bh.id.dealershipId = :dealershipId AND bh.id.dayOfWeek = :dayOfWeek")
    Optional<BusinessHours> findByIdDealershipIdAndIdDayOfWeek(UUID dealershipId, Byte dayOfWeek);
}
