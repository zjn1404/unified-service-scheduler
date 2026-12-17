# Unified Service Scheduler

A layered Spring Boot monolith automotive dealership service appointment scheduler built with **Java 21**, **Spring Boot 4.2**, **Gradle**, **MySQL 8**, **Redis 7**, **Flyway**, and a minimal **React** demonstration frontend.

## Architecture & Documentation
- [Requirements](docs/requirements.md)
- [Functional & API Specification](docs/spec.md)
- [Technical Design](docs/design.md)
- [Implementation Plan](docs/plan.md)
- Diagrams under `docs/diagrams/` (`architecture.mmd`, `module-dependencies.mmd`, `erd.mmd`, `booking-sequence.mmd`)

## Key Design Highlights
- **Sole Reservation Owner:** `SchedulingService` and `BookingAttemptTx` own availability checks, candidate selection, and pessimistic row locking.
- **Deadlock-Free Global Lock Order:** All reservation-changing operations (booking, cancellation, manual status transitions) lock in strict order: `ServiceBay -> Technician -> Vehicle -> Appointment` under `READ_COMMITTED` isolation via `TransactionTemplate` (`PROPAGATION_REQUIRES_NEW`).
- **Atomic Redis Idempotency:** All write endpoints require an `Idempotency-Key` header enforced via atomic Redis `SET NX` (`IN_PROGRESS` / `COMPLETED` states + payload SHA-256 hash) before processing, while MySQL 8 remains the source of truth for all business records.
- **Database Integrity:** Composite foreign keys enforce dealership-customer registration (`dealership_customers`), vehicle ownership, and dealership-scoped resources.
- **Historical Accuracy:** Appointments persist a snapshot of `service_name_snapshot`, `service_description_snapshot`, and `service_duration_minutes_snapshot` at booking time.
- **Auditability:** Append-only `appointment_audits` are persisted in the same transaction as every appointment mutation.
- **MVP Limitation:** Authentication and authorization are intentionally omitted for MVP.

## Running Locally

### 1. Start MySQL 8 and Backend via Docker Compose
```bash
docker compose up --build
```
- Backend API: `http://localhost:8080/api/v1`
- Swagger / OpenAPI UI: `http://localhost:8080/swagger-ui.html`
- Actuator Health: `http://localhost:8080/actuator/health`

### 2. Run Backend Tests
Requires **Java 21** and a running **Docker** daemon (for MySQL 8 + Redis 7 Testcontainers integration and concurrency tests):
```bash
cd backend/service-scheduler
./gradlew test
```

### 3. Run React Demo Frontend
```bash
cd frontend
npm install
npm run dev
```

## GenAI Collaboration Narrative
GenAI was used as an engineering collaborator during requirements analysis, SDD authoring, schema/concurrency review, and boilerplate generation. Key architectural decisions—such as resolving the booking vs. cancellation lock-order inversion, enforcing `dealership_customers` composite foreign keys, isolating retry transactions with `TransactionTemplate`, and preserving service snapshots—were explicitly reviewed, challenged, and owned by the engineering team.
