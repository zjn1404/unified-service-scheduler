package com.servicescheduler.controller;

import com.servicescheduler.dto.LookupDtos.CustomerDto;
import com.servicescheduler.dto.LookupDtos.DealershipDto;
import com.servicescheduler.dto.LookupDtos.ServiceBayDto;
import com.servicescheduler.dto.LookupDtos.ServiceTypeDto;
import com.servicescheduler.dto.LookupDtos.TechnicianDto;
import com.servicescheduler.dto.LookupDtos.VehicleDto;
import com.servicescheduler.service.LookupService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/dealerships")
@RequiredArgsConstructor
public class DealershipController {

    private final LookupService lookupService;

    @GetMapping
    public List<DealershipDto> listDealerships() {
        return lookupService.listActiveDealerships();
    }

    @GetMapping("/{id}/customers")
    public List<CustomerDto> listCustomers(@PathVariable UUID id) {
        return lookupService.listDealershipCustomers(id);
    }

    @GetMapping("/{id}/service-types")
    public List<ServiceTypeDto> listServiceTypes(@PathVariable UUID id) {
        return lookupService.listDealershipServiceTypes(id);
    }

    @GetMapping("/{id}/vehicles")
    public List<VehicleDto> listVehicles(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID customerId) {
        return lookupService.listDealershipVehicles(id, customerId);
    }

    @GetMapping("/{id}/technicians")
    public List<TechnicianDto> listTechnicians(@PathVariable UUID id) {
        return lookupService.listDealershipTechnicians(id);
    }

    @GetMapping("/{id}/service-bays")
    public List<ServiceBayDto> listServiceBays(@PathVariable UUID id) {
        return lookupService.listDealershipServiceBays(id);
    }
}
