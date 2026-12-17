# ADR-001: Single Monolith Architecture Over Microservices

**Status:** Accepted  
**Date:** 2026-12-17

## Context / Problem
The Unified Service Scheduler coordinates dealerships, customers, vehicles, service types, technicians, service bays, appointments, and audit history. The core invariant—atomic dual-resource allocation (`ServiceBay` + `Technician` + `Vehicle`) with zero double bookings—requires strong ACID consistency across multiple entities in a single operation.

## Options Considered
1. **Single Monolith (Spring Boot + MySQL 8):** One deployable application and one relational database. *(Current codebase uses a conventional layered package layout: `controller -> service -> repository`, `entity`, `dto`, `common`, with `SchedulingService` / `BookingAttemptTx` as the sole owner of reservation locking.)*
2. **Microservices (e.g., separate Appointment, Scheduling, Dealership, and Customer services):** Independent deployments and databases coordinated via Saga/2PC or distributed locks.

## Decision
Use a **single monolith** deployed as one Spring Boot application backed by one MySQL 8 database (plus Redis 7 solely for write-API idempotency).

## Consequences & Tradeoffs
- **Pros:**
  - Booking, resource locking (`ServiceBay -> Technician -> Vehicle -> Appointment`), and audit persistence happen inside a single local ACID database transaction.
  - Composite foreign keys in MySQL enforce cross-entity integrity (`dealership_customers`, vehicle ownership, dealership-scoped resources) without distributed consistency protocols.
  - Simple local deployment via Docker Compose and fast integration testing via Testcontainers.
- **Cons / Tradeoffs:**
  - All domains scale together as a single process.
  - Strict discipline is required so controllers and non-scheduling services do not bypass `SchedulingService` for reservation checks.
