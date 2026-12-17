package com.servicescheduler.repository;

import com.servicescheduler.entity.Vehicle;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VehicleRepository extends JpaRepository<Vehicle, UUID> {

    List<Vehicle> findByCustomerIdOrderByRegistrationNumberAsc(UUID customerId);

    @Query("""
            SELECT v FROM Vehicle v
            JOIN DealershipCustomer dc ON dc.id.customerId = v.customerId
            WHERE dc.id.dealershipId = :dealershipId
              AND (:customerId IS NULL OR v.customerId = :customerId)
            ORDER BY v.registrationNumber ASC
            """)
    List<Vehicle> findByDealershipAndOptionalCustomer(UUID dealershipId, UUID customerId);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Vehicle v WHERE v.id = :id")
    Optional<Vehicle> findByIdForUpdate(UUID id);
}
