# Unified Service Scheduler — Technical Design Document

> **Source Material:** [system-specification-v1.md](file:///d:/DEV/project/unified-service-scheduler/docs/input/system-specification-v1.md)  
> **Diagrams:** [architecture.mmd](file:///d:/DEV/project/unified-service-scheduler/docs/diagrams/architecture.mmd) | [module-dependencies.mmd](file:///d:/DEV/project/unified-service-scheduler/docs/diagrams/module-dependencies.mmd) | [erd.mmd](file:///d:/DEV/project/unified-service-scheduler/docs/diagrams/erd.mmd) | [booking-sequence.mmd](file:///d:/DEV/project/unified-service-scheduler/docs/diagrams/booking-sequence.mmd)

---

## 1. Architecture & Modular Monolith Boundaries

The system is a single Spring Boot 4.2.0 (Java 21, Gradle) **layered monolith** (`controller -> service -> repository`, `entity`, `dto`, `common`) backed by **MySQL 8** (source of truth for business records) and **Redis 7** (atomic `Idempotency-Key` store).

### Java Package Structure
```text
com.servicescheduler
├── controller/       # Thin REST controllers (/api/v1/**), zero business logic
├── service/          # Business logic, validation, SchedulingService (sole reservation owner), BookingAttemptTx, LookupService
├── repository/       # Pure Spring Data JPA repositories (DB interaction only)
├── entity/           # JPA entities and domain enums (AppointmentStatus, AuditEventType, ActorType)
├── dto/              # Request/Response DTO records (never expose JPA entities)
└── common/           # UUIDv7 generator, Clock config, CORS config, CorrelationIdFilter, ProblemDetail handler
```

### Layer & Ownership Rules
- **Strict Layering (`controller -> service -> repository`):** Controllers only bind/validate HTTP inputs and delegate to `service/`; `repository/` only interacts with MySQL.
- **`SchedulingService` & `BookingAttemptTx` are the sole owners** of reservation allocation, pessimistic resource locking, and interval-overlap checks.
- All API controllers return DTOs from `dto/`; JPA entities in `entity/` never cross the controller boundary.

---

## 2. Identifier Strategy

| Table | Primary Key | Storage | Generation |
|---|---|---|---|
| `dealerships`, `customers`, `vehicles`, `technicians`, `service_bays`, `service_types`, `appointments`, `appointment_audits` | **UUIDv7** | `BINARY(16)` | Application-side (`com.github.f4b6a3:uuid-creator` `UuidCreator.getTimeOrderedEpoch()`) |
| `qualifications` | `BIGINT AUTO_INCREMENT` | 8-byte integer | MySQL `AUTO_INCREMENT` |
| `dealership_customers`, `technician_qualifications`, `service_required_qualifications`, `business_hours` | Composite PK | Natural FKs/keys | Application-supplied |

- **UUIDv7 vs. UUIDv4 / ULID:** UUIDv7 provides RFC 9562 standard `java.util.UUID` compatibility and time-ordered B+Tree append locality (avoiding UUIDv4 page splits).
- **Standard Byte Order:** Store `BINARY(16)` in standard big-endian UUIDv7 byte order (do **not** apply UUIDv1 byte swapping).

---

## 3. Database Schema (MySQL 8)

All timestamps are `DATETIME(6)` stored in **UTC**. Engine: `InnoDB`, charset `utf8mb4`.

### Cross-Entity Integrity via Composite Foreign Keys
To guarantee dealership, customer, vehicle, service, and resource consistency in the database:
- `customers` is global (a customer can associate with multiple dealerships via `dealership_customers`).
- `vehicles` belongs to a `customer_id` (`UNIQUE KEY (id, customer_id)`).
- `service_types`, `technicians`, and `service_bays` each carry `UNIQUE KEY (id, dealership_id)`.
- `appointments` enforces composite FKs for `(vehicle_id, customer_id)`, `(service_type_id, dealership_id)`, `(technician_id, dealership_id)`, `(service_bay_id, dealership_id)`, and `(dealership_id, customer_id) -> dealership_customers(dealership_id, customer_id)`.

### Table Definitions (13 Tables)

1. **`dealerships`**: `id BINARY(16) PK`, `name VARCHAR(150) NOT NULL`, `timezone VARCHAR(64) NOT NULL`, `active BOOLEAN NOT NULL DEFAULT TRUE`, `created_at DATETIME(6) NOT NULL`, `updated_at DATETIME(6) NOT NULL`.
2. **`business_hours`**: `dealership_id BINARY(16) NOT NULL`, `day_of_week TINYINT NOT NULL` (`1`..`7`), `open_time TIME NULL` (default `08:00:00`), `close_time TIME NULL` (default `20:00:00`), `closed BOOLEAN NOT NULL DEFAULT FALSE`, `PRIMARY KEY (dealership_id, day_of_week)`, `FK (dealership_id) -> dealerships(id)`, `CHECK (closed = TRUE OR (open_time IS NOT NULL AND close_time IS NOT NULL AND open_time < close_time))`.
3. **`customers`**: `id BINARY(16) PK`, `name VARCHAR(150) NOT NULL`, `email VARCHAR(255) NOT NULL UNIQUE`, `phone VARCHAR(40) NULL`, `created_at DATETIME(6) NOT NULL`, `updated_at DATETIME(6) NOT NULL`.
4. **`dealership_customers`**: `dealership_id BINARY(16) NOT NULL`, `customer_id BINARY(16) NOT NULL`, `created_at DATETIME(6) NOT NULL`, `PRIMARY KEY (dealership_id, customer_id)`, `FK (dealership_id) -> dealerships(id)`, `FK (customer_id) -> customers(id)`, `INDEX idx_dc_customer (customer_id)`.
5. **`vehicles`**: `id BINARY(16) PK`, `customer_id BINARY(16) NOT NULL`, `registration_number VARCHAR(32) NOT NULL UNIQUE`, `vin VARCHAR(32) NULL`, `make VARCHAR(80) NOT NULL`, `model VARCHAR(80) NOT NULL`, `created_at DATETIME(6) NOT NULL`, `updated_at DATETIME(6) NOT NULL`, `UNIQUE KEY uk_vehicle_id_customer (id, customer_id)`, `FK (customer_id) -> customers(id)`.
6. **`service_types`**: `id BINARY(16) PK`, `dealership_id BINARY(16) NOT NULL`, `name VARCHAR(120) NOT NULL`, `description VARCHAR(500) NULL`, `duration_minutes INT NOT NULL`, `active BOOLEAN NOT NULL DEFAULT TRUE`, `created_at DATETIME(6) NOT NULL`, `updated_at DATETIME(6) NOT NULL`, `UNIQUE KEY uk_service_type_id_dealership (id, dealership_id)`, `UNIQUE KEY uk_service_type_dealership_name (dealership_id, name)`, `CHECK (duration_minutes > 0)`, `FK (dealership_id) -> dealerships(id)`.
7. **`technicians`**: `id BINARY(16) PK`, `dealership_id BINARY(16) NOT NULL`, `name VARCHAR(150) NOT NULL`, `active BOOLEAN NOT NULL DEFAULT TRUE`, `created_at DATETIME(6) NOT NULL`, `updated_at DATETIME(6) NOT NULL`, `UNIQUE KEY uk_technician_id_dealership (id, dealership_id)`, `FK (dealership_id) -> dealerships(id)`.
8. **`service_bays`**: `id BINARY(16) PK`, `dealership_id BINARY(16) NOT NULL`, `name VARCHAR(100) NOT NULL`, `active BOOLEAN NOT NULL DEFAULT TRUE`, `created_at DATETIME(6) NOT NULL`, `updated_at DATETIME(6) NOT NULL`, `UNIQUE KEY uk_bay_id_dealership (id, dealership_id)`, `UNIQUE KEY uk_bay_dealership_name (dealership_id, name)`, `FK (dealership_id) -> dealerships(id)`.
9. **`qualifications`**: `id BIGINT AUTO_INCREMENT PK`, `name VARCHAR(100) NOT NULL UNIQUE`, `description VARCHAR(255) NULL`.
10. **`technician_qualifications`**: `technician_id BINARY(16) NOT NULL`, `qualification_id BIGINT NOT NULL`, `PRIMARY KEY (technician_id, qualification_id)`, FKs to `technicians(id)` and `qualifications(id)`.
11. **`service_required_qualifications`**: `service_type_id BINARY(16) NOT NULL`, `qualification_id BIGINT NOT NULL`, `PRIMARY KEY (service_type_id, qualification_id)`, FKs to `service_types(id)` and `qualifications(id)`.
12. **`appointments`**:
    - `id BINARY(16) PK`, `dealership_id BINARY(16) NOT NULL`, `customer_id BINARY(16) NOT NULL`, `vehicle_id BINARY(16) NOT NULL`, `service_type_id BINARY(16) NOT NULL`, `technician_id BINARY(16) NOT NULL`, `service_bay_id BINARY(16) NOT NULL`.
    - Historical snapshot columns: `service_name_snapshot VARCHAR(120) NOT NULL`, `service_description_snapshot VARCHAR(500) NULL`, `service_duration_minutes_snapshot INT NOT NULL`.
    - Scheduling & lifecycle: `start_time DATETIME(6) NOT NULL`, `end_time DATETIME(6) NOT NULL`, `status VARCHAR(24) NOT NULL`, `created_at DATETIME(6) NOT NULL`, `updated_at DATETIME(6) NOT NULL`, `created_by BINARY(16) NULL`, `updated_by BINARY(16) NULL`.
    - `CHECK (start_time < end_time)` and `CHECK (service_duration_minutes_snapshot > 0)`.
    - Composite FKs:
      - `(dealership_id, customer_id) -> dealership_customers(dealership_id, customer_id)`
      - `(vehicle_id, customer_id) -> vehicles(id, customer_id)`
      - `(service_type_id, dealership_id) -> service_types(id, dealership_id)`
      - `(technician_id, dealership_id) -> technicians(id, dealership_id)`
      - `(service_bay_id, dealership_id) -> service_bays(id, dealership_id)`
    - Indexes:
      - `idx_appointment_technician_time (technician_id, status, start_time, end_time)`
      - `idx_appointment_bay_time (service_bay_id, status, start_time, end_time)`
      - `idx_appointment_vehicle_time (vehicle_id, status, start_time, end_time)`
      - `idx_appointment_dealership_time (dealership_id, start_time)`
      - `idx_appointment_customer_time (customer_id, start_time)`
13. **`appointment_audits`**:
    - `id BINARY(16) PK`, `appointment_id BINARY(16) NOT NULL`, `event_type VARCHAR(32) NOT NULL`, `actor_id BINARY(16) NULL`, `actor_type VARCHAR(32) NOT NULL`, `old_values JSON NULL`, `new_values JSON NULL`, `occurred_at DATETIME(6) NOT NULL`.
    - `FK (appointment_id) -> appointments(id)`, `idx_appointment_audit_history (appointment_id, occurred_at, id)`.

---

## 4. Audit Design

- **Narrow Scope:** Only `APPOINTMENT_CREATED`, `APPOINTMENT_CANCELLED`, `STATUS_CHANGED`, and `RESOURCE_REASSIGNED` are recorded in `appointment_audits`.
- **Transactional Atomicity:** Audit inserts execute in the **exact same database transaction** as the appointment mutation.
- **PII Minimization:** Store IDs, statuses, timestamps, and optional reason in JSON; avoid customer email/phone.

---

## 5. Concurrency Control & Transaction Boundaries

### Standardized Global Lock Order
All reservation-changing operations (Booking, Cancellation, and manual Status transitions) MUST acquire locks in one strict order:
1. **Lock `ServiceBay`** (`SELECT id FROM service_bays WHERE id = :bayId FOR UPDATE`)
2. **Lock `Technician`** (`SELECT id FROM technicians WHERE id = :techId FOR UPDATE`)
3. **Lock `Vehicle`** (`SELECT id FROM vehicles WHERE id = :vehicleId FOR UPDATE`)
4. **Lock `Appointment`** (for existing appointment mutations: `SELECT ... FROM appointments WHERE id = :id FOR UPDATE`)

### Fresh Reads & Isolation Level
- **Recommended Isolation Level:** **`READ COMMITTED`** for booking/cancellation/status transactions via `TransactionTemplate` (`PROPAGATION_REQUIRES_NEW`).
  - Locking `ServiceBay` and `Technician` serializes competing transactions for those resources. Under `READ COMMITTED`, the subsequent overlap `SELECT`s on `appointments` (for bay, technician, and vehicle) always read the **latest committed data** without InnoDB `REPEATABLE READ` gap-lock deadlocks on empty ranges.
  - If `REPEATABLE READ` is used instead, overlap `SELECT`s MUST use `FOR UPDATE` so InnoDB performs a locking read rather than reading a stale initial snapshot; behavior must be verified against the target MySQL 8 version in Testcontainers.

### Booking & Retry Flow
- Outer orchestrator in `Scheduling` is **non-transactional**.
- Each candidate `(ServiceBay, Technician)` attempt runs in its own `TransactionTemplate` (`REQUIRES_NEW`) transaction so a rollback never taints an outer transaction (`UnexpectedRollbackException`).
- Bounded retries for candidate exhaustion and transient deadlocks; no network calls inside transactions.

### Cancellation & Manual Status Transition Flow
1. Unlocked initial read of `appointments` by `id` to discover `serviceBayId`, `technicianId`, and `vehicleId` (`404` if missing).
2. Inside `TransactionTemplate`:
   - Lock `ServiceBay` -> Lock `Technician` -> Lock `Vehicle` -> Lock `Appointment` (`FOR UPDATE`).
   - Revalidate `appointment.status` transition and confirm `serviceBayId`/`technicianId`/`vehicleId` still match the locked resources.
   - Update `status`, `updated_at`, and insert `APPOINTMENT_CANCELLED` / `STATUS_CHANGED` audit record atomically.

---

## 6. Timezone, Observability & Technology Decisions

- **Timezones:** Store UTC `DATETIME(6)`. Validate `08:00–20:00` operating window in `dealership.timezone` (`ZoneId`) using `Instant` arithmetic (`startInstant.plusMinutes(duration)`).
- **Authentication:** Explicitly omitted for MVP (treated as an MVP limitation, not a production security design).
- **Observability:** `CorrelationIdFilter` (MDC `correlationId`), structured logs (no PII), Spring Boot Actuator, and Micrometer counters/timers.
- **Redis (Idempotency Only):** Redis 7 (`StringRedisTemplate`) is used exclusively to enforce required `Idempotency-Key` headers on write endpoints via atomic `SET NX` (`IN_PROGRESS` / `COMPLETED` states + SHA-256 payload hash, 24h TTL). MySQL 8 remains the sole source of truth for all business records and availability; Redis is not used to cache availability or entity reads.
- **Build Tool:** Preserve **Gradle** (`build.gradle`) and add Flyway (`flyway-mysql`), Validation, Actuator, `uuid-creator`, SpringDoc OpenAPI, and Testcontainers.
