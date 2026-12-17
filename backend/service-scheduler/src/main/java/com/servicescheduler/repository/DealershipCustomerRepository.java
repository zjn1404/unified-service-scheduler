package com.servicescheduler.repository;

import com.servicescheduler.entity.DealershipCustomer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DealershipCustomerRepository extends JpaRepository<DealershipCustomer, DealershipCustomer.DealershipCustomerId> {
    boolean existsByIdDealershipIdAndIdCustomerId(UUID dealershipId, UUID customerId);
}
