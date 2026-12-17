package com.servicescheduler.repository;

import com.servicescheduler.entity.ServiceBay;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ServiceBayRepository extends JpaRepository<ServiceBay, UUID> {

    List<ServiceBay> findByDealershipIdAndActiveTrueOrderByIdAsc(UUID dealershipId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM ServiceBay b WHERE b.id = :id")
    Optional<ServiceBay> findByIdForUpdate(UUID id);
}
