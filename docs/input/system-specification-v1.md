# Unified Service Scheduler
## System Specification & Solution Design

**Version:** 1.0  
**Architecture:** Modular Monolith  
**Backend:** Java 21 + Spring Boot  
**Database:** MySQL 8  
**Primary Identifier:** UUIDv7  
**Cache:** Redis (not required for MVP)  
**Frontend:** Simple React application  
**Deployment:** Docker Compose

---

# 1. Product Overview

## 1.1 Problem Statement

Automotive dealerships need a centralized system to coordinate vehicle service appointments.

Manual booking makes it difficult to coordinate:
- Customer requests.
- Vehicle information.
- Service types and duration.
- ServiceBay availability.
- Technician availability and qualifications.

The Unified Service Scheduler allows users to request appointments and automatically allocates a qualified technician and an available service bay.

Both resources must remain available throughout the entire service duration.

## 1.2 Product Goals

1. Create vehicle service appointments.
2. Prevent double booking.
3. Validate technician qualifications.
4. Allocate available service bays.
5. Persist confirmed appointments.
6. Support appointment retrieval and cancellation.
7. Maintain appointment lifecycle audit history.

## 1.3 Out of Scope

- Authentication and authorization (explicitly omitted for MVP; treated as an MVP limitation).
- Payment processing.
- SMS/email notifications.
- Multi-dealership resource sharing.
- Service bay compatibility or specialization rules (Option A: all active bays are interchangeable).
- Split-shift business hours (single `08:00–20:00` window per day).
- Automatic background schedulers/jobs (e.g., `NO_SHOW` is marked manually by staff).
- Minimum booking lead time.
- Technician payroll.
- Technician leave and break management.
- Dynamic service duration estimation.
- AI-based scheduling.
- Microservices.
- Distributed transactions.
- Advanced resource optimization.

---

# 2. Domain Model and Terminology

## 2.1 Dealership

A business location that offers vehicle maintenance services and owns its own service resources.

## 2.2 Customer

A person who owns one or more vehicles and can be associated with multiple dealerships via `dealership_customers`.

## 2.3 Vehicle

A vehicle registered under an owning customer.

## 2.4 ServiceType

A service offered by a dealership.

Examples:
- Oil Change.
- General Inspection.
- Tire Replacement.
- Engine Repair.

Each service defines a standard duration and required qualifications.

## 2.5 Technician

An employee responsible for performing vehicle maintenance.

A technician can hold multiple qualifications.

## 2.6 ServiceBay

A physical workshop station where a vehicle is serviced.

A service bay is an exclusive, interchangeable resource (Option A): it cannot accommodate multiple overlapping appointments, and any active bay at a dealership can handle any service offered by that dealership.

## 2.7 Qualification

A skill or certification required to perform a particular service.

A technician is eligible only if they possess all qualifications required by the requested service.

## 2.8 Appointment

A confirmed reservation associating:

- Dealership.
- Customer.
- Vehicle.
- Service type.
- Technician.
- Service bay.
- Start and end time.
- Appointment status.

---

# 3. Functional Requirements

## FR-01: Create Appointment

The system must allow users to request a vehicle service appointment.

Required input:
- Dealership ID.
- Customer ID.
- Vehicle ID.
- Service type ID.
- Requested start time.

The backend determines:
- Service duration.
- Appointment end time.
- Qualified technician.
- Available service bay.

Acceptance criteria:
- Dealership exists and is active.
- Customer exists and is registered with the dealership (`dealership_customers`).
- Vehicle exists and belongs to the customer.
- Service type belongs to the dealership and is active.
- Requested start time is in the future (past appointments are rejected; no minimum lead time for MVP).
- Appointment fits within dealership operating hours (`08:00–20:00`).
- Technician is active and qualified.
- Service bay is active (interchangeable).
- Both resources and the vehicle are free for the entire duration.
- Appointment persists a historical snapshot of service details and duration.
- Appointment is persisted only when resources are successfully reserved.
- No overlapping active appointment can reserve the same technician, service bay, or vehicle.

## FR-02: Check Availability

The system must return available technician and service bay counts for a requested time.

Availability must consider:
- Existing appointments.
- Resource active status.
- Technician qualifications.
- Service duration.
- Dealership operating hours.

Availability checking does not reserve resources.

Appointment creation must always perform a fresh transactional check.

## FR-03: Retrieve Appointment

Support:
- Appointment by ID.
- Appointments by dealership.
- Appointments by customer.
- Appointments by date.
- Paginated appointment listing.

## FR-04: Cancel Appointment

Users can cancel a confirmed appointment.

Cancellation must:
- Change appointment status to CANCELLED.
- Preserve the appointment record.
- Create an audit event.
- Release technician and service bay availability.

Only permitted status transitions are allowed.

## FR-05: Appointment Audit History

The system must maintain an append-only history of appointment lifecycle changes.

Audited events:
- APPOINTMENT_CREATED.
- APPOINTMENT_CANCELLED.
- STATUS_CHANGED.
- RESOURCE_REASSIGNED.

Each event must record the actor, timestamp, event type, and relevant old/new values.

Audit records must be persisted in the same transaction as the business operation.

---

# 4. Business Rules

## BR-01: Service Duration

Duration is configured by ServiceType.

Example:

| Service | Duration |
|---|---:|
| Oil Change | 60 minutes |
| General Inspection | 90 minutes |
| Tire Replacement | 120 minutes |
| Engine Repair | 240 minutes |

`endTime = startTime + serviceDuration`

The client cannot override the duration.

## BR-02: Time Interval

Use half-open intervals:

`[startTime, endTime)`

Adjacent appointments are permitted.

Overlap condition:

`existing.startTime < requested.endTime AND existing.endTime > requested.startTime`

Only CONFIRMED and IN_PROGRESS appointments reserve resources.

## BR-03: Resource Allocation

For the MVP:
- Find eligible active technicians.
- Find active service bays.
- Sort candidates deterministically by UUID.
- Try candidate combinations in a bounded sequence.
- Select the first combination that passes transactional availability checks.

## BR-04: Operating Hours

- Each dealership defines one operating window per weekday: **08:00–20:00** (split shifts are out of scope).
- An appointment must fit entirely within that single operating window.
- The dealership timezone determines business-hour validation.
- Technician-specific shifts and leave are out of scope.

## BR-05: Appointment Status

| Status | Reserves resources |
|---|---|
| CONFIRMED | Yes |
| IN_PROGRESS | Yes |
| COMPLETED | No |
| CANCELLED | No |
| NO_SHOW | No |

Permitted transitions must be enforced by the application:
- CONFIRMED → IN_PROGRESS (manual staff action).
- CONFIRMED → CANCELLED.
- CONFIRMED → NO_SHOW (manual staff action; no automatic scheduler/background job).
- IN_PROGRESS → COMPLETED (manual staff action).

---

# 5. Non-Functional Requirements

## NFR-01: Correctness

- No double booking.
- Valid technician qualification.
- Valid service bay assignment.
- Atomic appointment creation.
- Atomic appointment cancellation and audit recording.

## NFR-02: Concurrency

Concurrent booking requests must not reserve overlapping intervals for the same technician or service bay.

The database is the source of truth.

## NFR-03: Performance

Initial local assessment targets:
- Availability query: under 300 ms.
- Booking request: under 500 ms.
- Appointment listing: under 300 ms.

Measure actual performance rather than treating these targets as guaranteed SLAs.

## NFR-04: Maintainability

- Modular monolith.
- Clear package boundaries.
- DTO-based API contracts.
- Explicit transactional boundaries.
- Flyway schema migrations.
- Centralized exception handling.
- Unit and integration testing.

## NFR-05: Observability

- Structured logs.
- Correlation IDs.
- Booking success/failure metrics.
- Booking latency.
- Database health and connection pool metrics.
- Conflict and deadlock monitoring.

---

# 6. Architecture

## 6.1 Architecture Decision

Use a modular monolith.

Modules:
- Appointment.
- Scheduling.
- Technician.
- ServiceBay.
- Service Catalog.
- Customer.
- Vehicle.
- Dealership.

The application shares one MySQL database.

The Scheduling module is the **sole owner** of resource allocation, availability, and overlap checks. Other modules must not implement their own reservation logic.

The Appointment module owns appointment lifecycle and orchestration.

## 6.2 Architecture Diagram

```mermaid
flowchart TB
    Client[React / Swagger / API Client]
    API[Spring Boot REST API]

    subgraph App["Modular Monolith"]
        Appointment[Appointment Module]
        Scheduling[Scheduling Module]
        Technician[Technician Module]
        Bay[ServiceBay Module]
        Catalog[Service Catalog Module]
        Customer[Customer Module]
        Vehicle[Vehicle Module]
        Dealership[Dealership Module]
        Audit[Appointment Audit]
    end

    DB[(MySQL 8)]

    Client --> API
    API --> Appointment
    Appointment --> Scheduling
    Appointment --> Audit
    Scheduling --> Technician
    Scheduling --> Bay
    Scheduling --> Catalog
    Appointment --> Customer
    Appointment --> Vehicle
    Appointment --> Dealership

    Appointment --> DB
    Scheduling --> DB
    Audit --> DB
    Technician --> DB
    Bay --> DB
    Catalog --> DB
    Customer --> DB
    Vehicle --> DB
    Dealership --> DB
```

## 6.3 Module Responsibilities

### Appointment
- Create appointments.
- Retrieve appointments.
- Cancel appointments.
- Enforce lifecycle transitions.
- Coordinate audit events.

### Scheduling
- Calculate service duration.
- Validate business hours.
- Find qualified technicians.
- Find available service bays.
- Allocate resources.
- Coordinate concurrency control.

### Technician
- Manage technician information.
- Manage qualifications.
- Expose eligible technician queries.

### ServiceBay
- Manage service bay information.
- Maintain active/inactive state.

### Service Catalog
- Manage service types.
- Configure duration.
- Configure required qualifications.

### Audit
- Record appointment lifecycle events.
- Preserve historical resource assignments.
- Provide chronological history.

---

# 7. Identifier and Primary Key Strategy

## 7.1 Decision

Use UUIDv7 for core business entities.

Use BIGINT AUTO_INCREMENT for small reference data.

Use composite primary keys for junction and naturally composite tables.

UUIDv7 is selected because it provides:
- Application-side generation.
- Global uniqueness.
- Time-ordered identifiers.
- Better index insertion characteristics than random UUIDv4.
- Compatibility with distributed growth.

Java 21 requires an external UUIDv7 generator library.

## 7.2 Identifier Mapping

| Table | Primary key |
|---|---|
| dealerships | UUIDv7 |
| customers | UUIDv7 |
| dealership_customers | dealership_id + customer_id |
| vehicles | UUIDv7 |
| technicians | UUIDv7 |
| service_bays | UUIDv7 |
| service_types | UUIDv7 |
| appointments | UUIDv7 |
| appointment_audits | UUIDv7 |
| qualifications | BIGINT AUTO_INCREMENT |
| technician_qualifications | technician_id + qualification_id |
| service_required_qualifications | service_type_id + qualification_id |
| business_hours | dealership_id + day_of_week |

## 7.3 MySQL Storage

UUIDv7 uses:

`BINARY(16)`

Store UUID bytes in standard UUIDv7 byte order.

Do not apply UUIDv1-specific byte swapping.

Generate IDs in the application before persistence.

UUIDs are not authorization tokens. Access control must still validate entity ownership.

---

# 8. Database Design

## 8.1 Core Tables

### dealerships
- id BINARY(16) PK
- name
- timezone
- active
- created_at
- updated_at

### customers
- id BINARY(16) PK
- name
- email UNIQUE
- phone
- created_at
- updated_at

### dealership_customers
- dealership_id BINARY(16) FK
- customer_id BINARY(16) FK
- created_at
- PRIMARY KEY (dealership_id, customer_id)

### vehicles
- id BINARY(16) PK
- customer_id BINARY(16) FK
- registration_number UNIQUE
- vin
- make
- model
- created_at
- updated_at

### service_types
- id BINARY(16) PK
- dealership_id BINARY(16) FK
- name
- description
- duration_minutes
- active
- created_at
- updated_at

### technicians
- id BINARY(16) PK
- dealership_id BINARY(16) FK
- name
- active
- created_at
- updated_at

### service_bays
- id BINARY(16) PK
- dealership_id BINARY(16) FK
- name
- active
- created_at
- updated_at

### qualifications
- id BIGINT AUTO_INCREMENT PK
- name UNIQUE
- description

### technician_qualifications
- technician_id BINARY(16) FK
- qualification_id BIGINT FK
- PRIMARY KEY (technician_id, qualification_id)

### service_required_qualifications
- service_type_id BINARY(16) FK
- qualification_id BIGINT FK
- PRIMARY KEY (service_type_id, qualification_id)

### business_hours
- dealership_id BINARY(16) FK
- day_of_week
- open_time
- close_time
- closed
- PRIMARY KEY (dealership_id, day_of_week)

### appointments
- id BINARY(16) PK
- dealership_id BINARY(16) FK
- customer_id BINARY(16) FK
- vehicle_id BINARY(16) FK
- service_type_id BINARY(16) FK
- technician_id BINARY(16) FK
- service_bay_id BINARY(16) FK
- service_name_snapshot
- service_description_snapshot
- service_duration_minutes_snapshot
- start_time DATETIME(6)
- end_time DATETIME(6)
- status
- created_at
- updated_at
- created_by NULLABLE
- updated_by NULLABLE

Enforce composite foreign keys on `appointments` for `(dealership_id, customer_id) -> dealership_customers`, `(vehicle_id, customer_id) -> vehicles`, `(service_type_id, dealership_id) -> service_types`, `(technician_id, dealership_id) -> technicians`, and `(service_bay_id, dealership_id) -> service_bays`.

### appointment_audits
- id BINARY(16) PK
- appointment_id BINARY(16) FK
- event_type
- actor_id NULLABLE
- actor_type
- old_values JSON NULLABLE
- new_values JSON NULLABLE
- occurred_at DATETIME(6)

## 8.2 Audit Strategy

Audit only important appointment lifecycle changes.

Do not create audit events for ordinary reads.

Audit records are append-only from the application perspective.

For each appointment mutation:
1. Load the current appointment.
2. Validate the requested transition.
3. Apply the change.
4. Insert the audit event.
5. Commit both operations together.

If either operation fails, roll back both.

Avoid storing unnecessary personal information in audit JSON.

## 8.3 Database Indexes

Recommended indexes:

```sql
CREATE INDEX idx_appointment_technician_time
ON appointments (
    technician_id,
    status,
    start_time,
    end_time
);

CREATE INDEX idx_appointment_bay_time
ON appointments (
    service_bay_id,
    status,
    start_time,
    end_time
);

CREATE INDEX idx_appointment_vehicle_time
ON appointments (
    vehicle_id,
    status,
    start_time,
    end_time
);

CREATE INDEX idx_appointment_dealership_time
ON appointments (
    dealership_id,
    start_time
);

CREATE INDEX idx_appointment_customer_time
ON appointments (
    customer_id,
    start_time
);

CREATE INDEX idx_appointment_audit_history
ON appointment_audits (
    appointment_id,
    occurred_at
);
```

Add indexes to foreign keys and other frequently queried relationships.

Use EXPLAIN to validate actual query plans.

---

# 9. API Specification

Base path: `/api/v1`

## POST /appointments

Request:

```json
{
  "dealershipId": "019b0000-0000-7000-8000-000000000001",
  "customerId": "019b0000-0000-7000-8000-000000000002",
  "vehicleId": "019b0000-0000-7000-8000-000000000003",
  "serviceTypeId": "019b0000-0000-7000-8000-000000000004",
  "startTime": "2026-12-20T10:00:00+07:00"
}
```

The IDs above are illustrative UUIDv7-formatted examples.

The client must not provide:
- Technician ID.
- ServiceBay ID.
- End time.
- Appointment status.

Success: `201 Created`.

Response:

```json
{
  "id": "019b0000-0000-7000-8000-000000000005",
  "status": "CONFIRMED",
  "technician": {
    "id": "019b0000-0000-7000-8000-000000000006",
    "name": "John"
  },
  "serviceBay": {
    "id": "019b0000-0000-7000-8000-000000000007",
    "name": "Bay 2"
  },
  "startTime": "2026-12-20T10:00:00+07:00",
  "endTime": "2026-12-20T11:00:00+07:00"
}
```

Error responses:
- 400: Invalid request.
- 404: Resource not found.
- 409: No available resource combination.
- 500: Unexpected failure.

## GET /availability

Parameters:
- dealershipId.
- serviceTypeId.
- startTime.

Response:

```json
{
  "available": true,
  "durationMinutes": 60,
  "availableTechnicians": 2,
  "availableServiceBays": 3
}
```

Counts represent resources independently available for the requested interval. They do not imply a committed reservation.

## GET /appointments/{id}

Retrieve appointment details.

## GET /appointments

Parameters:
- dealershipId.
- customerId (optional).
- date (optional).
- from (optional).
- to (optional).
- page.
- size.

## PATCH /appointments/{id}/cancel

Cancel an appointment and create an audit event.

## PATCH /appointments/{id}/status

Manually transition an appointment status (`IN_PROGRESS`, `COMPLETED`, `NO_SHOW`) and create a `STATUS_CHANGED` audit event.

## GET /appointments/{id}/history

Retrieve chronological audit history.

## Supporting APIs

- GET /dealerships
- GET /dealerships/{id}/customers
- GET /dealerships/{id}/service-types
- GET /customers/{id}/vehicles
- GET /dealerships/{id}/vehicles
- GET /dealerships/{id}/technicians
- GET /dealerships/{id}/service-bays

---

# 10. Booking and Concurrency Design

## 10.1 Booking Workflow

1. Validate request.
2. Load dealership, customer, vehicle and service type.
3. Verify entity ownership and active status.
4. Calculate end time.
5. Validate dealership operating hours.
6. Find qualified active technicians.
7. Find active service bays.
8. Generate candidate combinations.
9. Start a transaction for one candidate combination.
10. Lock ServiceBay row.
11. Lock Technician row.
12. Recheck overlapping appointments.
13. Insert appointment.
14. Insert APPOINTMENT_CREATED audit event.
15. Commit.

If a resource conflict is found, roll back and try another candidate combination within a bounded retry limit.

If no combination succeeds, return 409 Conflict.

## 10.2 Availability Query

Overlap query:

```sql
SELECT id
FROM appointments
WHERE technician_id = :technicianId
  AND status IN ('CONFIRMED', 'IN_PROGRESS')
  AND start_time < :requestedEnd
  AND end_time > :requestedStart
FOR UPDATE;
```

Use equivalent logic for ServiceBay.

## 10.3 Pessimistic Locking

Use `SELECT ... FOR UPDATE` on resource rows.

Lock order:
1. ServiceBay.
2. Technician.

All booking and cancellation operations must follow the same resource-locking protocol.

The resource row lock acts as the serialization point for competing bookings.

Perform availability validation after acquiring locks using current/locking reads (`READ COMMITTED` or `REPEATABLE READ` with `FOR UPDATE`, verified against MySQL 8) so waiting transactions never rely on stale snapshots.

Do not depend on locking an empty interval range to protect against new appointments. The resource row lock and consistent application protocol provide that protection.

Use a separate transactional booking-attempt component or TransactionTemplate for bounded retries.

## 10.4 Cancellation and Status-Change Concurrency

Cancellation and other reservation-changing status updates must follow the exact same lock order:
1. Unlocked initial read to identify `serviceBayId` and `technicianId`.
2. Lock `ServiceBay`.
3. Lock `Technician`.
4. Lock `Appointment` (`FOR UPDATE`).
5. Revalidate current status and resource assignments.
6. Update appointment status.
7. Insert audit event.
8. Commit.

This coordinates resource release with concurrent booking attempts.

## 10.5 Deadlock Handling

- Use consistent lock order.
- Keep transactions short.
- Avoid network calls inside transactions.
- Use bounded retries for transient deadlocks.
- Restart the complete transaction for every retry.

---

# 11. Frontend Scope

A lightweight React application is sufficient.

Screens:

### Booking
- Select dealership.
- Select customer.
- Select vehicle.
- Select service.
- Select date and time.
- Submit booking.

### Availability
- Available technicians.
- Available service bays.
- Service duration.

### Appointments
- Appointment listing.
- Customer and vehicle details.
- Assigned technician and bay.
- Appointment status.
- Cancellation action.
- Appointment history.

Frontend must not make resource allocation decisions. The backend owns all scheduling logic.

---

# 12. Testing Strategy

## Unit Tests

- Duration calculation.
- Interval overlap.
- Qualification matching.
- Business-hour validation.
- Status transitions.
- Candidate selection.

## Integration Tests

Use Testcontainers with actual MySQL.

- Appointment creation.
- Database persistence.
- Invalid customer/vehicle relationship.
- Qualification validation.
- Resource availability.
- Cancellation.
- Audit persistence.
- Appointment history.
- Pagination.

## Concurrency Tests

Use real concurrent requests and independent database transactions.

### Test 1: Same technician

Two overlapping requests compete for one technician.

Expected: The technician is assigned to at most one overlapping appointment.

### Test 2: Same service bay

Two requests compete for one service bay.

Expected: The bay is assigned to at most one overlapping appointment.

### Test 3: Same technician and bay

Expected: Exactly one booking succeeds if there is only one valid resource combination.

### Test 4: Alternative resources

Expected: The second request can succeed using a different qualified technician and available bay.

### Test 5: Adjacent appointments

10:00–11:00 and 11:00–12:00.

Expected: Both succeed.

### Test 6: Cancellation and rebooking

Expected: A cancelled appointment no longer reserves resources, and the resource can be booked again.

### Test 7: Audit atomicity

Simulate an audit insertion failure.

Expected: Appointment mutation is rolled back.

---

# 13. Observability

## Logging

Use structured logs with:
- Correlation ID.
- Appointment ID.
- Dealership ID.
- Booking result.
- Conflict reason.
- Transaction duration.

Avoid logging sensitive customer data.

## Metrics

Track:
- Booking successes.
- Booking conflicts.
- Booking failures.
- Booking latency.
- Availability query latency.
- Database connection pool usage.
- Deadlock and retry counts.

Use Micrometer and Spring Boot Actuator.

## Health Checks

- `/actuator/health`
- `/actuator/metrics`
- `/actuator/prometheus` (if Prometheus is enabled).

---

# 14. Technology Decisions

| Technology | Justification |
|---|---|
| Java 21 | Backend language and mature ecosystem |
| Spring Boot | REST API and transaction management |
| MySQL 8 | ACID transactions and relational integrity |
| UUIDv7 | Time-ordered application-generated identifiers |
| BIGINT | Simple reference table identifiers |
| Spring Data JPA | Persistence abstraction |
| Flyway | Versioned database migrations |
| JUnit 5 | Testing |
| Mockito | Unit testing |
| Testcontainers | Real database integration testing |
| Docker Compose | Reproducible environment |
| React | Minimal demonstration frontend |
| Redis | Deferred until a measurable need exists |

## Why no Redis initially?

Availability is highly dynamic.

Caching it can introduce stale results, and Redis does not replace database transactions or resource locking.

MySQL remains the source of truth.

---

# 15. GenAI Collaboration Strategy

GenAI is an engineering collaborator, not the owner of architectural decisions.

## Design Phase

Use AI to:
- Analyze requirements.
- Identify ambiguities.
- Explore database design alternatives.
- Evaluate UUIDv7 versus ULID.
- Challenge concurrency strategies.
- Review transaction boundaries.
- Identify missing edge cases.

The developer owns the final decisions.

## Implementation Phase

Use AI to:
- Generate boilerplate.
- Implement modules incrementally.
- Generate DTOs and validation.
- Generate Flyway migrations.
- Draft unit and integration tests.
- Refactor repetitive code.

## Verification Phase

Independently:
- Review all generated code.
- Run the test suite.
- Inspect SQL queries and indexes.
- Test concurrent bookings.
- Verify database constraints.
- Review transaction boundaries.
- Challenge generated assumptions.
- Fix and retest defects.

All architectural decisions and implementation details must be explainable by the developer.

---

# 16. Definition of Done

- [ ] UUIDv7 identifiers are generated correctly.
- [ ] MySQL schema and Flyway migrations work.
- [ ] Dealership and resource seed data is available.
- [ ] Customer can request an appointment.
- [ ] Backend calculates service duration.
- [ ] Technician qualification is validated.
- [ ] ServiceBay availability is validated.
- [ ] Both resources are allocated atomically.
- [ ] Overlapping bookings are prevented.
- [ ] Appointment records persist.
- [ ] Appointment audit events persist.
- [ ] Cancellation releases resources.
- [ ] Appointment history is retrievable.
- [ ] Integration tests pass.
- [ ] Concurrency tests pass.
- [ ] OpenAPI documentation is available.
- [ ] Docker Compose starts the application and database.
- [ ] README includes setup, testing and AI Collaboration Narrative.
- [ ] SDD and architecture diagrams are complete.

**Core design principle:** MySQL is the source of truth. The Scheduling module owns resource allocation. The Appointment module owns appointment lifecycle. Every booking and cancellation operation must be transactional, concurrency-safe, and auditable.