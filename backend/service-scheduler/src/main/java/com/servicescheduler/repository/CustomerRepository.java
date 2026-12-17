package com.servicescheduler.repository;

import com.servicescheduler.entity.Customer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface CustomerRepository extends JpaRepository<Customer, UUID> {

    @Query("""
            SELECT c FROM Customer c
            JOIN DealershipCustomer dc ON dc.id.customerId = c.id
            WHERE dc.id.dealershipId = :dealershipId
            ORDER BY c.name ASC
            """)
    List<Customer> findRegisteredAtDealership(UUID dealershipId);
}
