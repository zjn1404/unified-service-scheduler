package com.servicescheduler.service;

import com.servicescheduler.common.exception.DomainValidationException;
import com.servicescheduler.entity.BusinessHours;
import com.servicescheduler.repository.BusinessHoursRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class BusinessHoursValidator {

    private final BusinessHoursRepository businessHoursRepository;
    private final Clock clock;

    public void validateFutureStart(Instant startTime) {
        if (!startTime.isAfter(clock.instant())) {
            throw new DomainValidationException(
                    "PAST_APPOINTMENT_TIME",
                    "Appointment startTime must be in the future.");
        }
    }

    public boolean isWithinBusinessHours(UUID dealershipId, String timezone, Instant startTime, Instant endTime) {
        ZoneId zoneId = ZoneId.of(timezone);
        ZonedDateTime localStart = startTime.atZone(zoneId);
        ZonedDateTime localEnd = endTime.atZone(zoneId);

        if (!localStart.toLocalDate().equals(localEnd.toLocalDate())) {
            return false;
        }

        byte dayOfWeek = (byte) localStart.getDayOfWeek().getValue();
        BusinessHours hours = businessHoursRepository
                .findById(new BusinessHours.BusinessHoursId(dealershipId, dayOfWeek))
                .orElse(null);

        if (hours == null || hours.isClosed() || hours.getOpenTime() == null || hours.getCloseTime() == null) {
            return false;
        }

        return !localStart.toLocalTime().isBefore(hours.getOpenTime())
                && !localEnd.toLocalTime().isAfter(hours.getCloseTime());
    }
}
