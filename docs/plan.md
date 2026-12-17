# Unified Service Scheduler — Implementation Plan

> **Companion Documents:** [requirements.md](file:///d:/DEV/project/unified-service-scheduler/docs/requirements.md) | [spec.md](file:///d:/DEV/project/unified-service-scheduler/docs/spec.md) | [design.md](file:///d:/DEV/project/unified-service-scheduler/docs/design.md)

---

## 1. Incremental Implementation Phases

### Phase 1: Project Foundation, Schema & Seed Data
- Update `backend/service-scheduler/build.gradle` with `spring-boot-starter-flyway`, `flyway-mysql`, `spring-boot-starter-actuator`, `spring-boot-starter-validation`, `com.github.f4b6a3:uuid-creator`, `springdoc-openapi-starter-webmvc-ui`, and Testcontainers (`mysql`, `junit-jupiter`).
- Configure `docker-compose.yml` (MySQL 8 UTC + backend service).
- Write Flyway `V1__init_schema.sql` implementing all 13 tables (`dealership_customers`, `appointments` service snapshot columns, `BINARY(16)` PKs, composite FKs, `CHECK` constraints, and indexes).
- Write Flyway `V2__seed_demo_data.sql` with sample dealerships (`08:00–20:00` business hours), customers, `dealership_customers` registrations, vehicles, qualifications, technicians, interchangeable service bays, and service types.
- Implement `common` module (UUIDv7 generator, `CorrelationIdFilter`, `ProblemDetail` exception handler).

### Phase 2: Domain & Lookup Modules
- Implement `dealership` (including `dealership_customers`), `customer`, `vehicle`, `catalog`, `technician`, and `servicebay` entities, repositories, and lookup REST endpoints.
- Add unit tests for `08:00–20:00` business-hour validation and qualification matching.

### Phase 3: Scheduling, Lifecycle & Audit
- Implement `scheduling` as the **sole owner** of availability, candidate selection, and reservation locking:
  - `GET /api/v1/availability`
  - `BookingAttemptTx` via `TransactionTemplate` (`READ_COMMITTED`, `PROPAGATION_REQUIRES_NEW`) with **`ServiceBay -> Technician -> Vehicle -> Appointment`** lock order and bounded retries.
  - Service snapshot capture (`service_name_snapshot`, `service_description_snapshot`, `service_duration_minutes_snapshot`) on appointment creation.
- Implement `appointment` module:
  - `POST /api/v1/appointments`
  - `GET /api/v1/appointments/{id}` and paginated `GET /api/v1/appointments`
  - `PATCH /api/v1/appointments/{id}/cancel`
  - `PATCH /api/v1/appointments/{id}/status` (manual staff transitions: `IN_PROGRESS`, `COMPLETED`, `NO_SHOW`)
  - `GET /api/v1/appointments/{id}/history`

### Phase 4: Verification, Observability & Demo Frontend
- Add Micrometer metrics and Actuator health checks.
- Implement full MySQL 8 Testcontainers integration and concurrency test suite.
- Connect React demo UI (`frontend/`) to `/api/v1` endpoints.
- Finalize `README.md` with setup, test commands, and GenAI Collaboration Narrative.

---

## 2. Testing Strategy

### Unit Tests (JUnit 5 + Mockito)
- Service duration, `endTime`, and service snapshot creation.
- Half-open interval overlap logic (`[start, end)` and adjacent slots).
- Qualification matching (0, 1, and multiple required qualifications).
- `08:00–20:00` business-hour validation in dealership timezone (including closed days, past-time rejection, and DST boundaries).
- Status transition matrix (`CONFIRMED -> CANCELLED`, `CONFIRMED -> IN_PROGRESS`, `CONFIRMED -> NO_SHOW`, `IN_PROGRESS -> COMPLETED`).

### MySQL 8 Testcontainers Integration Tests
- Flyway `V1` and `V2` execution on real MySQL 8.
- UUIDv7 `BINARY(16)` round-trip persistence.
- Multi-dealership customer registration (`dealership_customers`) and composite FK enforcement.
- Historical service snapshot immutability: updating a `ServiceType`'s name or duration does not alter existing appointments.
- Manual `NO_SHOW`, `IN_PROGRESS`, `COMPLETED`, and `CANCELLED` transitions + chronological audit history.

### Real Concurrency Tests (Testcontainers MySQL 8 + Redis 7 + `ExecutorService` + `CountDownLatch`)
All concurrency tests run against **real MySQL 8 and Redis 7** with independent transactions and deterministic barriers (no H2, no mocks):
1. **Same Technician Overlap:** Two concurrent requests compete for 1 qualified technician -> 1 succeeds (`201`), 1 fails (`409`).
2. **Same ServiceBay Overlap:** Two concurrent requests compete for 1 active bay -> 1 succeeds (`201`), 1 fails (`409`).
3. **Same Technician & Bay:** Two concurrent requests with 1 tech and 1 bay -> 1 succeeds (`201`), 1 fails (`409`).
4. **Alternative Resource Allocation:** Two concurrent requests with 2 qualified technicians and 2+ bays -> both succeed (`201`) with distinct resources.
5. **Adjacent Appointments:** `[10:00, 11:00)` and `[11:00, 12:00)` on 1 tech and 1 bay -> both succeed (`201`).
6. **Cancellation + Rebooking:** Concurrent or immediate post-cancel booking for the freed slot -> cancellation succeeds (`200`), slot becomes bookable again (`201`), zero deadlocks under `ServiceBay -> Technician -> Vehicle -> Appointment` lock order.
7. **Audit Atomicity Rollback:** Simulated `appointment_audits` failure rolls back appointment insert/update completely.
8. **Same Vehicle Race (Different Technicians & Bays):** Two concurrent requests for the same vehicle when multiple techs and bays are available -> `Vehicle` row lock serializes the check so exactly 1 succeeds (`201`) and 1 fails (`409` `VEHICLE_CONFLICT`).
9. **Simultaneous Same Idempotency-Key:** Two concurrent requests with the same `Idempotency-Key` and payload -> Redis `SET NX` ensures the operation executes once and both receive the same appointment ID.

---

## 3. Definition of Done

- [ ] All Flyway migrations and seed data run cleanly on MySQL 8.
- [ ] All REST endpoints match `docs/spec.md` and OpenAPI docs are served.
- [ ] All unit, Testcontainers integration, and 7 MySQL 8 concurrency tests pass.
- [ ] Historical service snapshots remain immutable when `ServiceType` changes.
- [ ] Actuator health & Micrometer metrics are exposed.
- [ ] Docker Compose and React demo UI work end-to-end.
- [ ] `README.md` documents setup, testing, MVP limitations (no auth), and GenAI engineering ownership.
