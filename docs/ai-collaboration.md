# GenAI Engineering Collaboration Log

GenAI was used as an engineering collaborator throughout requirements analysis, architecture, implementation, and testing. Every AI-generated proposal and code artifact was reviewed, challenged, and verified against real MySQL 8 and Redis 7 containers.

---

## 1. Collaboration Matrix

| Stage | GenAI Contribution | Engineer Responsibility & Verification |
|---|---|---|
| **Requirements** | Extracted functional/non-functional requirements and surfaced ambiguities (e.g., customer-dealership scope, bay compatibility, `NO_SHOW` workflow). | Confirmed business rules, decided on `dealership_customers` registration, interchangeable bays, `08:00–20:00` hours, and MVP non-auth scope. |
| **System Design** | Proposed modular/layered architecture, identifier options (UUIDv7 vs. UUIDv4 vs. ULID), and ADRs. | Challenged package layout, standardized on conventional Spring layering (`controller -> service -> repository`), and owned final ADR tradeoffs. |
| **Database Design** | Drafted Flyway DDL, `BINARY(16)` UUIDv7 storage, and composite FK constraints. | Validated cross-entity integrity (`dealership_customers`, `vehicles`, `appointments` service snapshots) and `IF NOT EXISTS` migration safety. |
| **Concurrency** | Identified lock-order inversion and drafted `TransactionTemplate` + `FOR UPDATE` locking. | Challenged missing `Vehicle` lock, enforced `ServiceBay -> Technician -> Vehicle -> Appointment` global order, and verified under Testcontainers. |
| **Implementation** | Generated Spring Boot entities, repositories, services, controllers, React demo UI, and Docker Compose. | Reviewed layering boundaries, fixed Jackson 3 `ObjectMapper` injection, fixed frontend `Content-Type` header merge, and fixed JVM UTC timezone handling. |
| **Testing** | Drafted unit, Testcontainers integration, and `CountDownLatch` concurrency tests. | Audited coverage gaps, added missing same-bay, same-vehicle, and simultaneous-idempotency tests, and ran `./gradlew test` to verify all 23 tests pass. |

---

## 2. Concrete Examples of Critical Review & Course Correction

### Example 1 — Resolving Lock-Order Inversion Deadlock
- **Initial Design:** The original specification locked `ServiceBay -> Technician` during booking, but locked `Appointment -> ServiceBay -> Technician` during cancellation.
- **Risk Identified:** Concurrent booking and cancellation requests could acquire `ServiceBay` and `Appointment` in opposite orders, causing InnoDB deadlocks.
- **Action Taken:** Standardized all reservation-changing transactions (booking, cancellation, and manual status transitions) in `BookingAttemptTx` and `SchedulingService` on a single strict lock order starting with resources before `Appointment`, backed by `READ_COMMITTED` isolation and `TransactionTemplate` (`PROPAGATION_REQUIRES_NEW`).

### Example 2 — Closing the Same-Vehicle Concurrent Booking Race
- **Initial Implementation:** `BookingAttemptTx.tryBook()` locked `ServiceBay` and `Technician` before checking vehicle overlaps, without locking the `Vehicle` row itself.
- **Risk Identified:** Review caught that two simultaneous requests for the **same vehicle** could acquire **different** bays and technicians (`Bay 1 + Tech A` vs. `Bay 2 + Tech B`), both pass the uncommitted vehicle-overlap check, and double-book the same vehicle.
- **Action Taken:** Added `VehicleRepository.findByIdForUpdate(...)` (`SELECT ... FOR UPDATE`), updated the global lock order to **`ServiceBay -> Technician -> Vehicle -> Appointment`**, and added `test8_sameVehicleDifferentTechniciansAndBays_onlyOneSucceeds` in `AppointmentConcurrencyTest` to prove only one booking succeeds against real MySQL 8.

### Example 3 — Fixing Check-Then-Act Race in Redis Idempotency
- **Initial Implementation:** `IdempotencyService` performed a non-atomic `GET` followed by executing the booking and `SET`ting the response in Redis.
- **Risk Identified:** Two simultaneous requests with the same `Idempotency-Key` could both observe a cache miss and execute the booking twice.
- **Action Taken:** Replaced it with atomic Redis `SET NX` (`setIfAbsent`) using `IN_PROGRESS` / `COMPLETED` states and a SHA-256 payload hash, plus unit tests (`IdempotencyServiceTest`) and a concurrent Testcontainers test (`test9_simultaneousSameIdempotencyKey_executesOnceAndReturnsSameAppointment`).
