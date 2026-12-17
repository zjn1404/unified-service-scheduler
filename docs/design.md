# Unified Service Scheduler
## System Design Document

**Project:** Unified Service Scheduler  
**Architecture:** Layered Monolith  
**Backend:** Java 21, Spring Boot 4.2  
**Database:** MySQL 8.4  
**Cache / Idempotency:** Redis 7  
**Frontend:** React 19, Vite

---

## 1. Overview

Unified Service Scheduler is a backend system for managing vehicle service appointments across automotive dealerships.

Customers can request an appointment by selecting a dealership, vehicle, service type, and preferred time. The system automatically allocates:

- An active technician qualified to perform the requested service.
- An available service bay at the selected dealership.

The system calculates the appointment duration, validates dealership operating hours, and persists the appointment together with its assigned resources and audit history.

The primary engineering challenge is ensuring that concurrent booking requests cannot reserve the same technician, service bay, or vehicle for overlapping time periods.

### 1.1 Objectives

- Provide REST APIs for appointment booking, availability checks, retrieval, cancellation, and status management.
- Automatically allocate qualified technicians and available service bays.
- Prevent overlapping active appointments across technicians, service bays, and vehicles.
- Maintain historical service snapshots and an auditable appointment lifecycle.
- Support safe retries of write requests through idempotency.
- Provide application observability through correlation IDs, structured logs, metrics, and health checks.

### 1.2 Scope

The solution is implemented as a single Spring Boot application with a relational database and Redis.

A lightweight React frontend demonstrates the primary booking and appointment-management workflows.

Authentication, authorization, payment processing, notifications, and external dealership integrations are outside the current MVP scope.

---

## 2. System Architecture

The application follows a layered monolithic architecture. Responsibilities are separated into controller, service, repository, entity, DTO, and common packages.

This approach keeps deployment and transaction management straightforward while maintaining clear ownership of business logic.

### 2.1 High-Level Architecture

```mermaid
flowchart TB
    Client["React Demo UI / API Client"]
    Filter["CorrelationIdFilter"]
    
    subgraph App["Spring Boot Application - Java 21"]
        Controller["Controller Layer<br/>REST Endpoints"]
        Service["Service Layer<br/>AppointmentService<br/>SchedulingService<br/>AvailabilityService<br/>IdempotencyService"]
        Tx["BookingAttemptTx<br/>TransactionTemplate"]
        Repository["Repository Layer<br/>Spring Data JPA"]
    end

    MySQL[("MySQL 8.4<br/>Business Data & Transactions")]
    Redis[("Redis 7<br/>Idempotency State")]
    Monitoring["Actuator / Micrometer<br/>Structured Logging"]

    Client --> Filter --> Controller
    Controller --> Service
    Service --> Tx
    Tx --> Repository
    Repository --> MySQL
    Service <--> Redis
    Service --> Monitoring
    Controller --> Monitoring
```

### 2.2 Component Responsibilities

| Component | Responsibility |
|---|---|
| Controller Layer | Exposes REST endpoints, validates HTTP input, and delegates to application services. |
| AppointmentService | Coordinates appointment creation, retrieval, cancellation, status transitions, and history. |
| SchedulingService | Owns resource allocation, candidate selection, overlap validation orchestration, and bounded retries. |
| BookingAttemptTx | Executes individual booking and status-transition operations in isolated database transactions. |
| AvailabilityService | Calculates the number of eligible technicians and available service bays for a requested time slot. |
| IdempotencyService | Coordinates write-request deduplication using Redis atomic claims and cached responses. |
| Repository Layer | Encapsulates database queries, overlap checks, and pessimistic row locking. |
| MySQL | Stores authoritative business data, appointments, resource assignments, and audit records. |
| Redis | Stores idempotency request states and completed responses. |
| Observability | Provides request correlation, application metrics, health information, and structured logging. |

---

## 3. Technology Choices

| Technology | Purpose | Reason |
|---|---|---|
| Java 21 | Backend language | Strong typing and mature ecosystem. |
| Spring Boot 4.2 | Application framework | REST APIs, dependency injection, validation, and transaction management. |
| Spring Data JPA | Persistence | Repository abstraction and database interaction. |
| MySQL 8.4 / InnoDB | Primary database | ACID transactions, relational integrity, and row-level locking. |
| Redis 7 | Idempotency | Atomic request claiming and fast response lookup. |
| Flyway | Database migrations | Version-controlled schema evolution. |
| JUnit 5 / Mockito | Unit testing | Verification of business logic and application behavior. |
| Testcontainers | Integration testing | Tests against real MySQL and Redis instances. |
| React 19 / Vite | Demo frontend | Lightweight interface for exercising backend APIs. |
| Micrometer / Actuator | Observability | Application metrics and health endpoints. |
| Docker Compose | Local environment | Consistent local infrastructure setup. |

**Data ownership:** MySQL is the source of truth for all business records. Redis is used exclusively for write-request idempotency, not as a replacement for persistent business data.

---

## 4. Core Data Model

The relational model represents dealerships, customers, vehicles, services, technicians, service bays, appointments, and appointment history.

| Entity | Responsibility |
|---|---|
| Dealership | Represents a service location and its operating hours. |
| Customer | Represents a customer requesting vehicle services. |
| DealershipCustomer | Associates customers with dealerships where they are registered. |
| Vehicle | Represents a vehicle owned by a customer. |
| ServiceType | Defines a service and its estimated duration. |
| Qualification | Defines the qualifications required for specific services. |
| Technician | Represents a mechanic who performs services. |
| TechnicianQualification | Associates technicians with their qualifications. |
| ServiceBay | Represents a physical workshop station. |
| Appointment | Stores the booking, assigned resources, time range, and status. |
| AppointmentAudit | Stores the historical record of appointment changes. |

The schema also includes supporting business-hours and service-qualification relationship tables.

### Important data-design decisions

- UUIDv7 identifiers are stored as `BINARY(16)` for primary entities.
- Appointment records contain snapshots of service name, description, and duration.
- Composite foreign keys enforce important relationships, including vehicle ownership and customer-dealership registration.
- Appointment audit records are append-only and persisted in the same transaction as the corresponding appointment mutation.

---

## 5. Appointment Booking Workflow

The booking workflow is coordinated by `AppointmentService` and `SchedulingService`.

### 5.1 Booking Steps

1. Receive the booking request and validate the `Idempotency-Key`.
2. Atomically claim the idempotency key in Redis.
3. Validate the dealership, customer, dealership registration, vehicle ownership, and service type.
4. Calculate the appointment end time using the service duration.
5. Validate the requested interval against dealership operating hours and future-time requirements.
6. Find active technicians with the required qualifications.
7. Find active service bays belonging to the dealership.
8. Generate deterministic technician and service-bay candidate combinations.
9. Attempt each candidate inside an isolated database transaction.
10. Lock the selected resources and check for overlapping active appointments.
11. Insert the appointment and its initial audit record in the same transaction.
12. Store the completed response in Redis and return the appointment.

The scheduler supports up to 10 candidate combinations and up to 3 deadlock retries per candidate attempt.

### 5.2 Booking Sequence

```mermaid
sequenceDiagram
    autonumber
    actor Client
    participant API as AppointmentController
    participant App as AppointmentService
    participant Redis as IdempotencyService
    participant Scheduler as SchedulingService
    participant Tx as BookingAttemptTx
    participant DB as MySQL

    Client->>API: POST /appointments + Idempotency-Key
    API->>App: createAppointment()
    App->>Redis: Atomic SET NX (IN_PROGRESS)

    alt Existing completed request
        Redis-->>App: Cached response
        App-->>API: Original response
    else New request claimed
        Redis-->>App: Claim successful
        App->>App: Validate request and entities
        App->>Scheduler: Allocate and book
        Scheduler->>DB: Find eligible technicians and bays

        loop Bounded candidate attempts
            Scheduler->>Tx: Try booking
            Tx->>DB: Begin READ_COMMITTED transaction
            Tx->>DB: Lock ServiceBay
            Tx->>DB: Lock Technician
            Tx->>DB: Lock Vehicle
            Tx->>DB: Check overlapping appointments

            alt All resources available
                Tx->>DB: Insert appointment
                Tx->>DB: Insert audit record
                Tx->>DB: Commit
                Tx-->>Scheduler: Booking successful
            else Conflict
                Tx->>DB: Rollback
                Tx-->>Scheduler: Candidate unavailable
            end
        end

        Scheduler-->>App: Booking result
        App->>Redis: Store COMPLETED response
        App-->>API: Appointment response
    end

    API-->>Client: HTTP response
```

---

## 6. Concurrency and Transaction Design

Preventing double bookings is the most important consistency requirement.

A simple availability query is insufficient because two requests may both observe the same resources as available before either request commits.

The system therefore uses pessimistic row-level locking with a consistent global lock order.

### 6.1 Overlap Detection

Only appointments with status `CONFIRMED` or `IN_PROGRESS` reserve resources.

Appointment intervals use half-open notation:

`[startTime, endTime)`

Two appointments overlap when:

```sql
existing.start_time < requested.end_time
AND existing.end_time > requested.start_time
```

This allows adjacent appointments. For example, an appointment ending at 10:00 does not conflict with another starting at 10:00.

### 6.2 Global Lock Order

All reservation-changing operations acquire locks in this order:

1. `ServiceBay`
2. `Technician`
3. `Vehicle`
4. `Appointment`

The booking transaction uses `SELECT ... FOR UPDATE` to lock the selected resource rows before checking appointment overlaps.

The vehicle lock is particularly important: two concurrent requests for the same vehicle may otherwise select different technicians and service bays and both pass their overlap checks.

By locking the vehicle row, competing transactions for that vehicle are serialized.

Status transitions and cancellations follow the same global ordering. They first read the appointment's resource identifiers, lock those resources, then lock the appointment and revalidate that its resource assignments have not changed. If the snapshot is stale, the operation retries.

### 6.3 Transaction Isolation and Deadlock Handling

Each booking attempt uses `TransactionTemplate` with:

- `READ_COMMITTED` isolation.
- `PROPAGATION_REQUIRES_NEW`.
- Pessimistic resource locks.
- Fresh overlap checks after acquiring the locks.

A failed candidate attempt is rolled back independently. Retryable locking failures restart in a new transaction.

This prevents a failed transaction from being reused for another candidate and helps avoid lock-order inversion between booking and appointment lifecycle operations.

### 6.4 Availability Semantics

The availability endpoint provides an informational snapshot. It counts eligible technicians and available bays independently.

It does not reserve resources or guarantee that a subsequent booking will succeed. The booking transaction is always the final authority.

---

## 7. API Design

The backend exposes versioned REST endpoints under `/api/v1`.

### 7.1 Appointment Endpoints

| Method | Endpoint | Description |
|---|---|---|
| POST | `/appointments` | Create an appointment. Requires `Idempotency-Key`. |
| GET | `/appointments/{id}` | Retrieve an appointment. |
| GET | `/appointments` | List appointments with filtering and pagination. |
| PATCH | `/appointments/{id}/cancel` | Cancel an appointment. Requires `Idempotency-Key`. |
| PATCH | `/appointments/{id}/status` | Update appointment status. Requires `Idempotency-Key`. |
| GET | `/appointments/{id}/history` | Retrieve chronological audit history. |

### 7.2 Supporting Endpoints

| Method | Endpoint | Description |
|---|---|---|
| GET | `/availability` | Check resource availability. |
| GET | `/dealerships` | List dealerships. |
| GET | `/dealerships/{id}/customers` | List registered customers. |
| GET | `/customers/{id}/vehicles` | List customer vehicles. |
| GET | `/dealerships/{id}/vehicles` | List dealership vehicles, optionally filtered by customer. |
| GET | `/dealerships/{id}/service-types` | List available service types. |
| GET | `/dealerships/{id}/technicians` | List technicians. |
| GET | `/dealerships/{id}/service-bays` | List service bays. |

The API uses DTOs rather than exposing JPA entities. Validation and business-rule failures are returned through a centralized RFC 9457-style error response containing a correlation ID.

---

## 8. Idempotency Design

All write endpoints require an `Idempotency-Key` header.

The `IdempotencyService` uses Redis 7 and an atomic `SET NX` operation to claim a key before executing the business operation.

### 8.1 Request Lifecycle

Each idempotency record contains:

- Request state: `IN_PROGRESS` or `COMPLETED`.
- SHA-256 hash of the request payload.
- Serialized response when completed.

The configured expiration periods are:

| State | TTL |
|---|---|
| IN_PROGRESS | 30 seconds |
| COMPLETED | 24 hours |

### 8.2 Request Behavior

| Situation | Expected Behavior |
|---|---|
| New key | Atomically claim the key and execute the operation. |
| Same key and same payload, completed | Return the previously cached response. |
| Same key and same payload, in progress | Poll briefly for completion; otherwise return `409 IDEMPOTENCY_IN_PROGRESS`. |
| Same key with different payload | Return `409 IDEMPOTENCY_KEY_MISMATCH`. |
| Business operation fails | Remove the in-progress key so the request can be retried. |

Atomic claiming prevents two ordinary simultaneous requests using the same new key from both immediately entering the business workflow.

**Reliability consideration:** Redis and MySQL do not share a transaction. The 30-second in-progress TTL and the separate completion write mean that Redis expiration, process failure after a database commit, or a failed completion write can still create recovery edge cases. The current design provides atomic request claiming, but does not claim distributed exactly-once execution. Persisting idempotency state in MySQL within the business transaction would provide stronger recovery guarantees.

---

## 9. Observability and Error Handling

The system includes the following observability mechanisms:

- **Correlation IDs:** `CorrelationIdFilter` reads `X-Correlation-Id` or generates a UUID when it is missing or blank. The value is returned in the response and placed in MDC for request-level log correlation.
- **Structured logging:** Booking attempts, successful allocations, and retryable locking failures include relevant context.
- **Micrometer metrics:** Tracks booking outcomes, booking duration, availability duration, and locking retries.
- **Spring Boot Actuator:** Exposes application health and metrics.
- **Appointment audit history:** Records lifecycle changes, actor information, and old/new values.

Appointment creation and its initial audit record are persisted in the same database transaction. If audit insertion fails, the appointment transaction rolls back.

---

## 10. Testing Strategy

The project combines unit tests, integration tests, and real database concurrency tests.

### 10.1 Test Technologies

- JUnit 5 and Mockito for unit tests.
- Testcontainers for MySQL 8.4 and Redis 7.
- `ExecutorService` and `CountDownLatch` for concurrent request execution.
- Flyway migrations executed against the integration-test database.

### 10.2 Concurrency Scenarios

The repository includes nine concurrency scenarios:

| # | Scenario | Expected Result |
|---|---|---|
| 1 | Two requests compete for the same technician. | Only one succeeds. |
| 2 | Two requests compete for the same service bay. | Only one succeeds. |
| 3 | Two requests compete for the same technician and bay. | Only one succeeds. |
| 4 | Alternative technicians and bays are available. | Both succeed with distinct resources. |
| 5 | Two appointments are adjacent but do not overlap. | Both succeed. |
| 6 | Cancel an appointment and book the released slot. | Rebooking succeeds. |
| 7 | Appointment audit insertion fails. | Appointment transaction rolls back. |
| 8 | Two requests book the same vehicle using different resources. | Only one succeeds. |
| 9 | Two simultaneous requests use the same idempotency key and payload. | Both receive the same appointment ID; the booking executes once under the tested scenario. |

### 10.3 Reported Test Results

The repository's testing report records the latest run as:

**23 tests executed, 23 passed, 0 failed, 0 skipped.**

The report includes unit tests, MySQL/Redis integration tests, and the nine concurrency scenarios.

---

## 11. AI-Assisted Engineering

AI tools were used as development collaborators throughout requirements analysis, architecture exploration, implementation, and code review.

The workflow included:

1. Providing the original requirements and relevant technical context.
2. Exploring implementation alternatives and identifying potential edge cases.
3. Challenging architectural assumptions, especially around transaction boundaries, lock ordering, and idempotency.
4. Reviewing suggested changes against actual application behavior and database semantics.
5. Implementing selected changes and validating them through code review and automated tests.

AI-generated suggestions were treated as proposals, not authoritative solutions. Final technical decisions, implementation changes, and verification remained the developer's responsibility.

---

## 12. MVP Limitations and Future Improvements

### Current MVP Limitations

- Authentication and role-based authorization are not implemented.
- `X-Actor-Id` is optional and used for audit attribution, not identity verification.
- All active service bays are interchangeable; service-specific bay compatibility is not modeled.
- Dealership operating hours use a single daily operating window.
- `NO_SHOW` is marked manually; no background scheduler is included.
- Notifications, payments, and external dealership integrations are outside the current scope.
- Redis-based idempotency does not provide a distributed transaction with MySQL.

### Potential Improvements

- Persist idempotency records transactionally in MySQL for stronger crash recovery.
- Introduce authentication and role-based access control.
- Add technician shifts, breaks, leave, and service-bay compatibility rules.
- Add asynchronous appointment notifications.
- Expand production monitoring with distributed tracing and operational dashboards.
- Consider service decomposition only when actual scaling or organizational requirements justify it.

---

## 13. Conclusion

Unified Service Scheduler is designed around transactional resource allocation rather than simple appointment CRUD operations.

Its architecture combines a layered Spring Boot application, MySQL transactional consistency, pessimistic locking, a global resource-locking order, bounded deadlock retries, and Redis-backed idempotency.

The implementation also includes audit history, structured observability, and real-database concurrency testing.

The result is a maintainable backend foundation that addresses the central scheduling challenge: allocating multiple shared resources safely under concurrent booking requests.
