package com.servicescheduler.dto;

public record AvailabilityResponse(
        boolean available,
        int durationMinutes,
        int availableTechnicians,
        int availableServiceBays,
        boolean withinBusinessHours) {}
