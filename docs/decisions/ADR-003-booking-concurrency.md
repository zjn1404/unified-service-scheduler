# ADR-003: Pessimistic Locking and Consistent Global Lock Order

**Status:** Accepted  
**Date:** 2026-12-17

## Context / Problem
MySQL 8 has no exclusion constraints (unlike PostgreSQL's `EXCLUDE USING gist`) to enforce non-overlapping `[start_time, end_time)` intervals per technician, bay, or vehicle. Furthermore:
- Plain `SELECT` availability checks are vulnerable to TOCTOU races.
- Optimistic `@Version` only protects updates to existing rows, not concurrent `INSERT`s of overlapping appointments.
- The initial specification locked `ServiceBay -> Technician` for booking but `Appointment -> ServiceBay -> Technician` for cancellation (lock-order inversion deadlock).
- Locking only `ServiceBay` and `Technician` still allows two concurrent requests for the same `Vehicle` to succeed on different bays and technicians.

## Options Considered
1. **Pessimistic Row Locks (`SELECT ... FOR UPDATE`) in Global Lock Order + `READ_COMMITTED`:** Lock `ServiceBay -> Technician -> Vehicle -> Appointment` inside `TransactionTemplate` (`PROPAGATION_REQUIRES_NEW`, `ISOLATION_READ_COMMITTED`).
2. **`SERIALIZABLE` Isolation Level:** Let MySQL serialize all transactions automatically.
3. **Optimistic Locking (`@Version`) Only:** Retry on version conflicts.

## Decision
Use **pessimistic row locking (`SELECT ... FOR UPDATE`)** in strict global order **`ServiceBay -> Technician -> Vehicle -> Appointment`** under **`READ_COMMITTED`** isolation, with bounded retries in a non-transactional orchestrator (`SchedulingService`).

## Consequences & Tradeoffs
- **Pros:**
  - Eliminates lock-order inversion deadlocks between booking, cancellation, and status transitions.
  - Prevents same-vehicle double booking even when competing requests select different bays and technicians.
  - `READ_COMMITTED` ensures overlap queries after acquiring locks always see the latest committed rows without InnoDB `REPEATABLE READ` gap-lock deadlocks on empty ranges.
  - `TransactionTemplate` (`REQUIRES_NEW`) avoids Spring's `UnexpectedRollbackException` when retrying candidate combinations.
- **Cons / Tradeoffs:**
  - Concurrent bookings for the same bay, technician, or vehicle serialize briefly on row locks; bounded retries (`MAX_CANDIDATE_ATTEMPTS = 10`, `MAX_DEADLOCK_RETRIES = 3`) prevent unbounded waiting.
