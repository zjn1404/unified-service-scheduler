package com.servicescheduler.dto;

import java.util.UUID;

public final class LookupDtos {
    private LookupDtos() {}

    public record DealershipDto(UUID id, String name, String timezone, boolean active) {}
    public record CustomerDto(UUID id, String name, String email, String phone) {}
    public record ServiceTypeDto(UUID id, String name, String description, int durationMinutes, boolean active) {}
    public record VehicleDto(UUID id, UUID customerId, String registrationNumber, String vin, String make, String model) {}
    public record TechnicianDto(UUID id, String name, boolean active) {}
    public record ServiceBayDto(UUID id, String name, boolean active) {}
}
