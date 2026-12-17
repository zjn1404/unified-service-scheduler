package com.servicescheduler.common.id;

import com.github.f4b6a3.uuid.UuidCreator;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Generates RFC 9562 time-ordered UUIDv7 identifiers for core domain entities.
 */
@Component
public class UuidGenerator {

    public UUID nextId() {
        return UuidCreator.getTimeOrderedEpoch();
    }
}
