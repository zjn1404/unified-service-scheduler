# ADR-002: UUIDv7 (`BINARY(16)`) for Core Entity Identifiers

**Status:** Accepted  
**Date:** 2026-12-17

## Context / Problem
Core business entities (`dealerships`, `customers`, `vehicles`, `service_types`, `technicians`, `service_bays`, `appointments`, `appointment_audits`) require globally unique, application-generated identifiers suitable for external REST APIs and concurrent MySQL 8 InnoDB inserts.

## Options Considered
1. **UUIDv7 (`BINARY(16)`, standard big-endian byte order):** RFC 9562 time-ordered 128-bit UUID generated in Java 21 via `uuid-creator`.
2. **UUIDv4 (random):** 128-bit random UUID.
3. **ULID:** 128-bit time-ordered identifier with Crockford Base32 string encoding.
4. **`BIGINT AUTO_INCREMENT`:** 64-bit sequential database-generated integer (retained for small internal reference table `qualifications`).

## Decision
Use **UUIDv7** stored as `BINARY(16)` in standard big-endian byte order (without UUIDv1 byte swapping) for core entities, and `BIGINT AUTO_INCREMENT` for `qualifications`.

## Consequences & Tradeoffs
- **Pros:**
  - Time-ordered 48-bit millisecond prefix preserves append-mostly InnoDB clustered index locality, avoiding the B+Tree page splits and random I/O caused by UUIDv4.
  - Standardized in RFC 9562 and natively compatible with `java.util.UUID` and standard `8-4-4-4-12` JSON strings (unlike ULID, which requires custom serialization).
  - `BINARY(16)` halves primary-key footprint in InnoDB secondary indexes compared to `CHAR(36)`.
- **Cons / Tradeoffs:**
  - Requires an external Java 21 library (`com.github.f4b6a3:uuid-creator`).
  - Exposes creation-millisecond ordering in IDs (acceptable for this domain; UUIDs are never treated as authorization tokens).
