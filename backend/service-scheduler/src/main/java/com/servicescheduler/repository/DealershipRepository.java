package com.servicescheduler.repository;

import com.servicescheduler.entity.Dealership;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DealershipRepository extends JpaRepository<Dealership, UUID> {
    List<Dealership> findByActiveTrueOrderByNameAsc();
}
