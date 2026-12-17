# Unified Service Scheduler

A production-minded automotive dealership service appointment scheduler built with **Java 21**, **Spring Boot 4.2**, **MySQL 8**, **Redis 7**, **Flyway**, and a **React** demonstration UI. It replaces manual booking with automated, concurrency-safe allocation of a qualified `Technician` and an interchangeable `ServiceBay`.

> **Quick Documentation Links:** [System Design Document (`design.md`)](docs/design.md) • [API & Functional Spec (`spec.md`)](docs/spec.md) • [Requirements (`requirements.md`)](docs/requirements.md) • [Testing Report (`testing.md`)](docs/testing.md) • [AI Collaboration (`ai-collaboration.md`)](docs/ai-collaboration.md) • [ADRs (`docs/decisions/`)](docs/decisions/ADR-001-modular-monolith.md)

---

## 1. Key Features
- **Automated Dual-Resource Allocation:** Backend computes service duration/end time and assigns an active, qualified `Technician` and active `ServiceBay`.
- **Deadlock-Free Pessimistic Locking:** All reservation-changing operations acquire locks in strict global order **`ServiceBay -> Technician -> Vehicle -> Appointment`** under `READ_COMMITTED` isolation via `TransactionTemplate` (`PROPAGATION_REQUIRES_NEW`).
- **Required Atomic Idempotency:** All write endpoints require an `Idempotency-Key` header enforced via atomic Redis `SET NX` (`IN_PROGRESS` / `COMPLETED` + SHA-256 payload hash).
- **Relational Integrity & Historical Snapshots:** Composite foreign keys enforce `dealership_customers` registration and ownership; appointments snapshot service name, description, and duration at booking time.
- **Transactional Audit Trail:** Append-only `appointment_audits` are persisted in the same transaction as every appointment mutation.
- **Observability:** Correlation IDs (`X-Correlation-Id`), structured logs, Spring Boot Actuator health checks, and Micrometer booking/retry metrics.

---

## 2. Architecture

```mermaid
flowchart TB
    Client["React Demo UI / Swagger / API Client"]
    Filter["CorrelationIdFilter & GlobalExceptionHandler"]

    subgraph App["Spring Boot Application (Java 21 / Layered Monolith)"]
        Controller["controller/ (Thin REST Endpoints)"]
        Service["service/ (AppointmentService, SchedulingService, BookingAttemptTx, AvailabilityService, IdempotencyService, LookupService)"]
        Repository["repository/ (Spring Data JPA)"]
    end

    DB[("MySQL 8 (Source of Truth & Row Locks)")]
    Redis[("Redis 7 (Idempotency-Key Store)")]

    Client --> Filter --> Controller --> Service
    Service --> Repository --> DB
    Service --> Redis
```

See [architecture.mmd](docs/diagrams/architecture.mmd), [erd.mmd](docs/diagrams/erd.mmd), [booking-sequence.mmd](docs/diagrams/booking-sequence.mmd), and [deployment.mmd](docs/diagrams/deployment.mmd) for full diagrams.

---

## 3. Technology Stack
- **Backend:** Java 21, Spring Boot 4.2.0, Spring Data JPA, Spring Validation, SpringDoc OpenAPI, Actuator & Micrometer, Gradle
- **Database & Cache:** MySQL 8.4 (source of truth, `BINARY(16)` UUIDv7 keys, Flyway migrations), Redis 7 (atomic `Idempotency-Key` store)
- **Testing:** JUnit 5, Mockito, Testcontainers (MySQL 8.4 + Redis 7)
- **Frontend & Runtime:** React 19 + Vite, Docker Compose

---

## 4. Prerequisites
- **Docker Desktop** (running Linux containers)
- **Java 21** (for running Gradle tests locally)
- **Node.js 20+** (for running the React demo frontend)

---

## 5. How to Run (Docker Compose + Frontend)

### Start Backend, MySQL 8, and Redis 7
```powershell
docker compose up --build
```
*(To reset and re-seed the database volume from scratch: `docker compose down -v && docker compose up --build`)*

- **Backend API:** `http://localhost:8080/api/v1`
- **Swagger / OpenAPI UI:** `http://localhost:8080/swagger-ui.html`
- **Actuator Health:** `http://localhost:8080/actuator/health`

### Start React Demo Frontend
```powershell
cd frontend
npm install
npm run dev
```
Open `http://localhost:5173`.

---

## 6. How to Run Tests
With **Docker Desktop running** (required for MySQL 8.4 and Redis 7 Testcontainers):
```powershell
cd backend/service-scheduler
./gradlew test --no-daemon
```
Latest verified run: **23 tests executed, 23 passed, 0 failed, 0 skipped** (unit, integration, and 9 concurrency tests). See [docs/testing.md](docs/testing.md).

---

## 7. API Documentation & Example Requests

Interactive Swagger UI is served at `http://localhost:8080/swagger-ui.html`.

### Check Availability
```bash
curl "http://localhost:8080/api/v1/availability?dealershipId=019b0000-0001-7000-8000-000000000001&serviceTypeId=019b0000-0004-7000-8000-000000000001&startTime=2027-01-20T02:00:00Z"
```

### Book Appointment (`Idempotency-Key` required)
```bash
curl -X POST http://localhost:8080/api/v1/appointments \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: demo-book-001" \
  -d '{
    "dealershipId": "019b0000-0001-7000-8000-000000000001",
    "customerId": "019b0000-0002-7000-8000-000000000001",
    "vehicleId": "019b0000-0003-7000-8000-000000000001",
    "serviceTypeId": "019b0000-0004-7000-8000-000000000001",
    "startTime": "2027-01-20T02:00:00Z"
  }'
```

### Cancel Appointment (`Idempotency-Key` required)
```bash
curl -X PATCH http://localhost:8080/api/v1/appointments/{id}/cancel \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: demo-cancel-001" \
  -d '{"reason": "Customer rescheduled"}'
```

---

## 8. Demo
Run Docker Compose + the React frontend (`http://localhost:5173`) to test dealership selection, availability checks, slot booking, manual status transitions (`Start`, `No-Show`, `Complete`, `Cancel`), and live audit history inspection. See [docs/e2e-test-cases.md](docs/e2e-test-cases.md) for a guided 16-step walkthrough.

---

## 9. Known MVP Limitations
- **No Authentication / Authorization:** Omitted by design for the MVP; `X-Actor-Id` is accepted as an optional header for audit attribution.
- **Interchangeable Bays & Single Operating Window:** All active bays at a dealership can handle any service; business hours are fixed to one daily `08:00–20:00` window (no split shifts).
- **Manual `NO_SHOW`:** Staff mark `NO_SHOW` manually; no background scheduler job is included.

---

## 10. Documentation Index
- [Requirements](docs/requirements.md) — Business goals, scope, NFRs, and confirmed decisions
- [Functional & API Specification](docs/spec.md) — Domain model, rules, endpoints, and error codes
- [Technical Design](docs/design.md) — Schema, UUIDv7, locking, transactions, Redis idempotency, and observability
- [Implementation Plan](docs/plan.md) — Phased delivery and definition of done
- [Testing Report](docs/testing.md) — Unit, Testcontainers integration, and concurrency test results
- [E2E Test Cases](docs/e2e-test-cases.md) — Manual UI/API walkthrough scenarios
- [GenAI Collaboration Log](docs/ai-collaboration.md) — How GenAI was used, challenged, and verified
- **Architecture Decision Records (`docs/decisions/`):**
  - [ADR-001: Single Monolith Over Microservices](docs/decisions/ADR-001-modular-monolith.md)
  - [ADR-002: UUIDv7 (`BINARY(16)`) Identifiers](docs/decisions/ADR-002-uuidv7.md)
  - [ADR-003: Pessimistic Locking & Global Lock Order](docs/decisions/ADR-003-booking-concurrency.md)
  - [ADR-004: Redis-Backed Atomic Write Idempotency](docs/decisions/ADR-004-idempotency.md)
