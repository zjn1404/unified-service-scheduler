package com.servicescheduler.controller;

import com.servicescheduler.dto.LookupDtos.VehicleDto;
import com.servicescheduler.service.LookupService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customers")
@RequiredArgsConstructor
public class CustomerController {

    private final LookupService lookupService;

    @GetMapping("/{id}/vehicles")
    public List<VehicleDto> listCustomerVehicles(@PathVariable UUID id) {
        return lookupService.listCustomerVehicles(id);
    }
}
