package com.servicescheduler.service;

import com.servicescheduler.common.exception.DomainValidationException;
import com.servicescheduler.entity.BusinessHours;
import com.servicescheduler.repository.BusinessHoursRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BusinessHoursValidatorTest {

    @Mock
    private BusinessHoursRepository businessHoursRepository;

    private BusinessHoursValidator validator;
    private final Instant fixedNow = Instant.parse("2026-12-18T00:00:00Z");

    @BeforeEach
    void setUp() {
        validator = new BusinessHoursValidator(businessHoursRepository, Clock.fixed(fixedNow, ZoneOffset.UTC));
    }

    @Test
    void rejectsPastOrPresentStartTime() {
        assertThatThrownBy(() -> validator.validateFutureStart(fixedNow))
                .isInstanceOf(DomainValidationException.class)
                .hasMessageContaining("future");
        assertThatThrownBy(() -> validator.validateFutureStart(fixedNow.minusSeconds(60)))
                .isInstanceOf(DomainValidationException.class);
    }

    @Test
    void acceptsWindowWithin0800To2000InDealershipTimezone() {
        UUID dealershipId = UUID.randomUUID();
        BusinessHours hours = mock(BusinessHours.class);
        when(hours.isClosed()).thenReturn(false);
        when(hours.getOpenTime()).thenReturn(LocalTime.of(8, 0));
        when(hours.getCloseTime()).thenReturn(LocalTime.of(20, 0));
        when(businessHoursRepository.findById(new BusinessHours.BusinessHoursId(dealershipId, (byte) 1)))
                .thenReturn(Optional.of(hours));

        Instant start = Instant.parse("2026-12-21T12:00:00Z");
        Instant end = Instant.parse("2026-12-21T13:00:00Z");
        assertThat(validator.isWithinBusinessHours(dealershipId, "Asia/Ho_Chi_Minh", start, end)).isTrue();
    }

    @Test
    void rejectsWindowExtendingPastCloseTime() {
        UUID dealershipId = UUID.randomUUID();
        BusinessHours hours = mock(BusinessHours.class);
        when(hours.isClosed()).thenReturn(false);
        when(hours.getOpenTime()).thenReturn(LocalTime.of(8, 0));
        when(hours.getCloseTime()).thenReturn(LocalTime.of(20, 0));
        when(businessHoursRepository.findById(new BusinessHours.BusinessHoursId(dealershipId, (byte) 1)))
                .thenReturn(Optional.of(hours));

        Instant start = Instant.parse("2026-12-21T12:30:00Z");
        Instant end = Instant.parse("2026-12-21T13:30:00Z");
        assertThat(validator.isWithinBusinessHours(dealershipId, "Asia/Ho_Chi_Minh", start, end)).isFalse();
    }
}
