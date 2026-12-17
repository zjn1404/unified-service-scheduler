package com.servicescheduler.service;

import com.servicescheduler.common.exception.ResourceNotFoundException;
import com.servicescheduler.dto.LookupDtos.CustomerDto;
import com.servicescheduler.dto.LookupDtos.DealershipDto;
import com.servicescheduler.dto.LookupDtos.ServiceBayDto;
import com.servicescheduler.dto.LookupDtos.ServiceTypeDto;
import com.servicescheduler.dto.LookupDtos.TechnicianDto;
import com.servicescheduler.dto.LookupDtos.VehicleDto;
import com.servicescheduler.repository.CustomerRepository;
import com.servicescheduler.repository.DealershipRepository;
import com.servicescheduler.repository.ServiceBayRepository;
import com.servicescheduler.repository.ServiceTypeRepository;
import com.servicescheduler.repository.TechnicianRepository;
import com.servicescheduler.repository.VehicleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LookupService {

    private final DealershipRepository dealershipRepository;
    private final CustomerRepository customerRepository;
    private final ServiceTypeRepository serviceTypeRepository;
    private final VehicleRepository vehicleRepository;
    private final TechnicianRepository technicianRepository;
    private final ServiceBayRepository serviceBayRepository;

    public List<DealershipDto> listActiveDealerships() {
        return dealershipRepository.findByActiveTrueOrderByNameAsc().stream()
                .map(d -> new DealershipDto(d.getId(), d.getName(), d.getTimezone(), d.isActive()))
                .toList();
    }

    public List<CustomerDto> listDealershipCustomers(UUID dealershipId) {
        ensureDealershipExists(dealershipId);
        return customerRepository.findRegisteredAtDealership(dealershipId).stream()
                .map(c -> new CustomerDto(c.getId(), c.getName(), c.getEmail(), c.getPhone()))
                .toList();
    }

    public List<ServiceTypeDto> listDealershipServiceTypes(UUID dealershipId) {
        ensureDealershipExists(dealershipId);
        return serviceTypeRepository.findByDealershipIdAndActiveTrueOrderByNameAsc(dealershipId).stream()
                .map(st -> new ServiceTypeDto(
                        st.getId(), st.getName(), st.getDescription(), st.getDurationMinutes(), st.isActive()))
                .toList();
    }

    public List<VehicleDto> listDealershipVehicles(UUID dealershipId, UUID customerId) {
        ensureDealershipExists(dealershipId);
        return vehicleRepository.findByDealershipAndOptionalCustomer(dealershipId, customerId).stream()
                .map(v -> new VehicleDto(
                        v.getId(), v.getCustomerId(), v.getRegistrationNumber(), v.getVin(), v.getMake(), v.getModel()))
                .toList();
    }

    public List<TechnicianDto> listDealershipTechnicians(UUID dealershipId) {
        ensureDealershipExists(dealershipId);
        return technicianRepository.findByDealershipIdAndActiveTrueOrderByIdAsc(dealershipId).stream()
                .map(t -> new TechnicianDto(t.getId(), t.getName(), t.isActive()))
                .toList();
    }

    public List<ServiceBayDto> listDealershipServiceBays(UUID dealershipId) {
        ensureDealershipExists(dealershipId);
        return serviceBayRepository.findByDealershipIdAndActiveTrueOrderByIdAsc(dealershipId).stream()
                .map(b -> new ServiceBayDto(b.getId(), b.getName(), b.isActive()))
                .toList();
    }

    public List<VehicleDto> listCustomerVehicles(UUID customerId) {
        if (!customerRepository.existsById(customerId)) {
            throw new ResourceNotFoundException("CUSTOMER_NOT_FOUND", "Customer not found: " + customerId);
        }
        return vehicleRepository.findByCustomerIdOrderByRegistrationNumberAsc(customerId).stream()
                .map(v -> new VehicleDto(
                        v.getId(), v.getCustomerId(), v.getRegistrationNumber(), v.getVin(), v.getMake(), v.getModel()))
                .toList();
    }

    private void ensureDealershipExists(UUID dealershipId) {
        if (!dealershipRepository.existsById(dealershipId)) {
            throw new ResourceNotFoundException("DEALERSHIP_NOT_FOUND", "Dealership not found: " + dealershipId);
        }
    }
}
