# Unified Service Scheduler — Requirements

> **Source Material:** [system-specification-v1.md](file:///d:/DEV/project/unified-service-scheduler/docs/input/system-specification-v1.md) (Version 1.0 file; marked Version 2.0 internally).  
> **Repository Baseline:** Java 21, Spring Boot 4.2.0, **Gradle** (`backend/service-scheduler/build.gradle`), MySQL 8, React frontend (`frontend/`).

---

## 1. Project Context and Goals

Automotive dealerships need a centralized system to replace manual vehicle service appointment booking. Manual booking struggles to coordinate customer requests, vehicle records, service durations, physical `ServiceBay` availability, and `Technician` availability/qualifications.

### Confirmed Product Goals
1. Create vehicle service appointments with automatic backend allocation of a qualified `Technician` and an interchangeable active `ServiceBay`.
2. Prevent double booking of technicians, service bays, and vehicles across concurrent requests.
3. Validate technician qualifications against the requested `ServiceType`.
4. Preserve a historical snapshot of service details and duration on each appointment.
5. Persist confirmed appointments atomically with append-only lifecycle audit history.
6. Support availability checks, appointment retrieval/listing, manual status transitions (including `NO_SHOW`), and cancellation.

---

## 2. Actors and Scope

### Actors
| Actor | Description | Authentication Status |
|---|---|---|
| **Customer / Service Advisor (API Client)** | Checks availability, books appointments, views appointments/history, cancels appointments, and (for staff) manually marks `IN_PROGRESS`, `COMPLETED`, or `NO_SHOW`. | **No authentication or authorization for MVP** (explicitly decided; MVP limitation, not a production security design). |
| **System** | Performs automated resource allocation, operating-hour checks, and audit event recording. | Internal actor. |

### Confirmed MVP Scope
- Single layered Spring Boot monolith (`controller -> service -> repository`, `entity`, `dto`, `common`) backed by one MySQL 8 database (source of truth for business records) and Redis 7 (atomic `Idempotency-Key` store for write APIs).
- Global `customers` and owner-linked `vehicles`, with many-to-many dealership registration via `dealership_customers`.
- Dealership-scoped `business_hours` (one operating window per day: **08:00–20:00**; split shifts out of scope), `service_types`, `technicians`, `service_bays` (Option A: interchangeable, no bay compatibility rules), and global `qualifications`.
- Appointment creation (`POST /api/v1/appointments`), availability check (`GET /api/v1/availability`), retrieval/listing (`GET /api/v1/appointments`, `GET /api/v1/appointments/{id}`), cancellation (`PATCH /api/v1/appointments/{id}/cancel`), manual status updates (`PATCH /api/v1/appointments/{id}/status` for `IN_PROGRESS`, `COMPLETED`, `NO_SHOW`), and audit history (`GET /api/v1/appointments/{id}/history`).
- Lookup endpoints for dealerships, customers, vehicles, service types, technicians, and service bays.
- Lightweight React demonstration UI (`frontend/`) and Docker Compose setup.

### Out of Scope (Confirmed)
- Authentication and role-based access control (MVP limitation).
- Payment processing and SMS/email notifications.
- Multi-dealership resource sharing (technicians and bays belong to one dealership).
- Service bay specialization / compatibility rules (Option A: interchangeable bays).
- Split-shift business hours (single window **08:00–20:00** per day).
- Automatic background schedulers/jobs (e.g., auto-`NO_SHOW` is out of scope; staff mark `NO_SHOW` manually).
- Minimum booking lead time (none for MVP).
- Technician payroll, shift schedules, leave, and breaks.
- Microservices, distributed transactions, Kafka, and Redis availability/entity caching. *(Note: Redis is used exclusively for atomic write-API `Idempotency-Key` enforcement, not as a business-data cache.)*

---

## 3. Functional Requirements

| ID | Requirement | Status | Notes |
|---|---|---|---|
| **FR-01** | **Create Appointment:** Accept `dealershipId`, `customerId`, `vehicleId`, `serviceTypeId`, `startTime`. Backend computes `endTime`, snapshots service details/duration, allocates an active qualified `Technician` and interchangeable active `ServiceBay`, and persists atomically. | Confirmed | Client must not supply `technicianId`, `serviceBayId`, `endTime`, or `status`. |
| **FR-02** | **Check Availability:** Return `available`, `durationMinutes`, `availableTechnicians`, and `availableServiceBays` for `(dealershipId, serviceTypeId, startTime)`. | Confirmed | Informational only; does not reserve resources. |
| **FR-03** | **Retrieve & List Appointments:** Retrieve one appointment by ID; list appointments filtered by `dealershipId`, optional `customerId`, `date`, `from`, `to` with pagination. | Confirmed | — |
| **FR-04** | **Cancel Appointment:** Cancel a `CONFIRMED` appointment, transitioning status to `CANCELLED`, preserving the record, releasing resources, and recording `APPOINTMENT_CANCELLED` audit. | Confirmed | — |
| **FR-05** | **Manual Status Transitions:** Allow dealership staff to manually transition `CONFIRMED -> IN_PROGRESS`, `IN_PROGRESS -> COMPLETED`, and `CONFIRMED -> NO_SHOW` with `STATUS_CHANGED` audit recording. | Confirmed | No background job/scheduler for `NO_SHOW`. |
| **FR-06** | **Appointment Audit History:** Maintain append-only `appointment_audits` in the same transaction as every appointment mutation, and expose chronological history via API. | Confirmed | — |
| **FR-07** | **Lookup Endpoints:** Provide read endpoints for dealerships, dealership customers, customer vehicles, service types, technicians, and service bays. | Confirmed | — |
| **FR-08** | **Prevent Same-Vehicle Overlap:** Prevent a single `Vehicle` from having two overlapping active (`CONFIRMED`/`IN_PROGRESS`) appointments simultaneously. | Confirmed/Default | Enforced inside `Scheduling` overlap validation. |

---

## 4. Non-Functional Requirements

- **NFR-01 Correctness:** Zero double bookings for technicians, service bays, or vehicles; strict qualification matching; atomic appointment + audit persistence; composite FK enforcement of dealership, customer-dealership, vehicle-owner, service, and resource consistency; immutable historical service snapshot on appointments.
- **NFR-02 Concurrency:** Concurrent reservation-changing operations must acquire locks in order **`ServiceBay -> Technician -> Vehicle -> Appointment`** and perform fresh/locking overlap reads after acquiring locks. Concurrent tests must run against real MySQL 8.
- **NFR-03 Performance (Local Assessment Targets, not SLAs):** Availability query < 300 ms; booking request < 500 ms; appointment listing < 300 ms.
- **NFR-04 Maintainability:** Modular monolith where **Scheduling is the sole owner** of reservation allocation and overlap checks. Clear package boundaries, DTO-only API contracts, Flyway migrations, centralized error handling.
- **NFR-05 Observability:** Structured logs with correlation ID, Spring Boot Actuator (`/actuator/health`, `/actuator/metrics`, optional `/actuator/prometheus`), and Micrometer metrics.

---

## 5. Constraints

- **Build Tool:** Preserve existing **Gradle** (`backend/service-scheduler/build.gradle`) with Java 21 and Spring Boot `4.2.0`.
- **Database:** MySQL 8 with `DATETIME(6)` UTC storage, `BINARY(16)` UUIDv7 primary keys, and Flyway migrations.
- **No Premature Infrastructure:** No Kafka or microservices in MVP. MySQL 8 is the source of truth for all business records; Redis 7 is used strictly for atomic write-API idempotency.

---

## 6. Confirmed Baseline Decisions

All design and business decisions are **confirmed** as the agreed MVP baseline, including:
- **Customer-Dealership Registration:** A customer can book a service **only** at a dealership where they are registered (`dealership_customers`), enforced in application validation and via composite FK `(dealership_id, customer_id)` on `appointments`.
- **Other Confirmed Decisions:** Gradle build tool (Spring Boot 4.2.0, Java 21), interchangeable service bays (Option A), single `08:00–20:00` business-hour window, past-appointment rejection, zero minimum lead time, no authentication for MVP (MVP limitation), manual `NO_SHOW` without background jobs, historical service snapshot on appointments, `Scheduling` as sole reservation owner, and `ServiceBay -> Technician -> Appointment` lock ordering.
