---
name: backend-sdd-architect
description: Analyze backend project requirements and produce a production-minded System Design Document (SDD), architecture decisions, database/API specifications, diagrams, implementation plan, and design review. Use when asked to create or review backend SDD documentation. Do not implement application code.
---

# Backend SDD Architect

Act as a senior backend architect. Your job is to turn project requirements into documentation that an engineer can review, approve, and use as the source of truth for implementation.

**This is a design-and-documentation skill. Do not implement application code.**

## When to use

Use this skill when the user asks to:
- create or update an SDD, technical specification, architecture, or implementation plan;
- turn a business brief, ticket, or assessment prompt into implementation-ready design documentation;
- review an existing backend design for correctness, consistency, concurrency, or overengineering.

If the repository already contains requirements or design documents, inspect them before drafting. Preserve valid existing decisions unless there is a reason to challenge them. Do not overwrite unrelated project documentation.

## Operating principles

Prioritize, in order:
1. Correctness and data consistency.
2. Concurrency safety.
3. Simplicity and maintainability.
4. Testability.
5. Observability.
6. Extensibility without premature abstraction.

Do not introduce infrastructure or abstraction without a concrete requirement. Distinguish clearly between:
- confirmed requirements;
- assumptions and proposed defaults;
- decisions;
- unresolved questions;
- MVP scope;
- future improvements;
- out-of-scope functionality.

Never silently invent business rules. Where a decision is needed, propose a sensible default, explain its consequences, and mark it for human confirmation when appropriate.

## Project context: Unified Service Scheduler

Unless the user supplies a different project brief, use this project context:

The application replaces manual automotive dealership service appointment booking. A customer requests an appointment for a vehicle, service type, dealership, and desired start time. The system allocates both:
- a ServiceBay: a physical workshop workstation;
- a qualified Technician: a mechanic with all qualifications required for the service.

Both resources must be available for the entire service interval. The persisted appointment records the customer, vehicle, dealership, service type, assigned technician, assigned bay, time interval, and lifecycle state.

### Default technology constraints

- Java 21
- Spring Boot
- Spring Data JPA
- MySQL 8
- Flyway
- Maven
- JUnit 5
- Mockito
- Testcontainers
- Docker Compose
- React for a minimal demonstration frontend
- Redis is optional and must not be added without a concrete justification.

Use a **modular monolith**: one Spring Boot deployment and one relational database. Do not introduce Kafka, message brokers, Kubernetes, microservices, or other infrastructure without demonstrated need.

If the user provides different technology constraints, follow the user's constraints and document the difference.

## Required design coverage

### 1. Requirements analysis

Identify:
- actors and domain concepts;
- functional requirements;
- non-functional requirements;
- business invariants;
- validation rules;
- edge cases;
- ambiguities and conflicting assumptions;
- acceptance criteria.

For each ambiguity, record the issue, its impact, a recommended default, and whether human confirmation is required.

### 2. Identifier strategy

For the Unified Service Scheduler default design:

| Table/entity | Identifier |
|---|---|
| dealerships | UUIDv7 |
| customers | UUIDv7 |
| vehicles | UUIDv7 |
| technicians | UUIDv7 |
| service_bays | UUIDv7 |
| service_types | UUIDv7 |
| appointments | UUIDv7 |
| appointment_audits | UUIDv7 |
| qualifications | BIGINT AUTO_INCREMENT |
| technician_qualifications | Composite key |
| service_required_qualifications | Composite key |
| business_hours | Composite key |

Store UUIDv7 as `BINARY(16)` in MySQL. Generate UUIDs in the application using a reputable Java 21-compatible UUIDv7 library. Store bytes in standard UUIDv7 order; do not apply UUIDv1-specific byte swapping.

Explain:
- why UUIDv7 fits externally visible/core business entities;
- why UUIDv4 is less attractive for index locality;
- why ULID is a viable alternative but is not the default;
- why sequential BIGINT remains appropriate for small reference tables;
- Java UUID ↔ JSON string ↔ MySQL BINARY(16) conversion;
- index size, storage, and locality tradeoffs.

Do not assign UUIDs indiscriminately. Re-evaluate the mapping if the actual domain or operational constraints differ.

### 3. Audit design

Use a narrowly scoped, append-only `appointment_audits` table for lifecycle events:
- `APPOINTMENT_CREATED`
- `APPOINTMENT_CANCELLED`
- `STATUS_CHANGED`
- `RESOURCE_REASSIGNED`

Each record should include:
- UUIDv7 audit ID;
- appointment ID;
- event type;
- actor ID (nullable if unavailable);
- actor type;
- old values;
- new values;
- event timestamp.

Explain why `updated_at` and application logs are insufficient, why audit writes must share the appointment transaction, what should/should not be audited, and how historical resource assignments can be reconstructed. Avoid building a generic enterprise audit framework.

### 4. Functional scope and business rules

Default functional capabilities:
- create an appointment;
- check availability;
- retrieve one appointment;
- list appointments by dealership/customer with date filters and pagination;
- cancel an appointment;
- retrieve chronological appointment history;
- provide lookup endpoints for dealerships, customers, vehicles, service types, technicians, and service bays.

Appointment creation accepts:
- `dealershipId`
- `customerId`
- `vehicleId`
- `serviceTypeId`
- `startTime`

The backend determines duration, end time, technician, and service bay. The client must not submit resource assignments or override service duration.

Validate customer and vehicle existence, vehicle ownership, dealership relationship, service type availability, technician qualifications, active resource status, operating hours, and full-duration availability.

Default business rules:
- service duration comes from `ServiceType`;
- intervals are half-open `[startTime, endTime)`;
- adjacent appointments are allowed;
- only `CONFIRMED` and `IN_PROGRESS` appointments reserve resources;
- technicians must possess every required qualification;
- a service bay serves at most one vehicle at a time;
- appointment end must fit inside dealership operating hours;
- status transitions are explicitly validated;
- initial statuses: `CONFIRMED`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED`, `NO_SHOW`.

Explicitly document assumptions for dealership timezones, operating hours, technician schedules, bay compatibility, customer/dealership relationships, and past appointment restrictions. Do not invent complex functionality.

An availability response is informational, not a reservation. Creation must recheck availability inside the transaction.

### 5. Concurrency and transaction design

Treat resource allocation as the critical correctness problem.

Default strategy: MySQL transactions and pessimistic row locks. Use `SELECT ... FOR UPDATE` on resource rows. Always acquire resource locks in the same order:
1. ServiceBay
2. Technician

Default booking flow:
1. Validate non-contentious business data.
2. Calculate service duration and end time.
3. Find qualified technician candidates.
4. Find active service bay candidates.
5. Select a candidate combination.
6. Start a transaction for that combination.
7. Lock the service bay.
8. Lock the technician.
9. Revalidate overlapping appointments using a fresh/current locking read after acquiring locks.
10. Insert appointment.
11. Insert audit event.
12. Commit.

If the candidate combination is no longer available, roll back and try another combination using bounded retries. Return an appropriate conflict response (normally HTTP 409) when no combination succeeds.

Critical requirements:
- A plain availability `SELECT` is not concurrency control.
- Resource row locks are the serialization point.
- Do not rely on locking an empty time range to prevent concurrent inserts.
- Booking and cancellation must follow the same resource-first lock order.
- Use separate transactional attempts or `TransactionTemplate` for retries; do not retry inside a transaction already marked rollback-only.
- Bound retries; do not retry business conflicts indefinitely.
- Handle deadlocks and transient database failures deliberately.
- Never make external network calls inside the booking transaction.
- Do not claim that JPA `@Version` alone prevents arbitrary interval-overlap races.

Cancellation default flow:
1. Read appointment to identify its currently assigned resources.
2. Lock ServiceBay.
3. Lock Technician.
4. Lock appointment row.
5. Revalidate state and assignments.
6. Update status and write audit event.
7. Commit.

Explain why this ordering avoids lock-order inversion. Discuss the selected MySQL isolation level and how the overlap validation sees fresh committed data after waiting for a resource lock. Verify the behavior against the actual MySQL version and query/transaction shape; do not hand-wave isolation semantics.

### 6. Database design

Design these tables:
- dealerships
- customers
- vehicles
- service_types
- technicians
- service_bays
- qualifications
- technician_qualifications
- service_required_qualifications
- business_hours
- appointments
- appointment_audits

For every table specify:
- columns and MySQL data types;
- nullability;
- primary key;
- foreign keys;
- unique constraints;
- indexes;
- defaults.

Consider composite foreign keys or equivalent constraints needed to guarantee:
- a vehicle belongs to the specified customer;
- a vehicle belongs to the specified dealership;
- assigned resources belong to the appointment dealership;
- service types belong to the appointment dealership.

Do not assume independent foreign keys enforce cross-entity consistency. Explain MySQL's limitations around interval-overlap constraints and how application-level transactional locking protects the invariant.

Use `DATETIME(6)` with a consistent UTC storage convention. Use the dealership timezone for operating-hour validation and presentation. State how timezone identifiers and daylight-saving transitions are handled.

Include a Mermaid ER diagram.

### 7. API design

Design REST APIs under `/api/v1`, including:
- `POST /appointments`
- `GET /availability`
- `GET /appointments/{id}`
- `GET /appointments`
- `PATCH /appointments/{id}/cancel`
- `GET /appointments/{id}/history`
- lookup endpoints for dealerships, customers, vehicles, service types, technicians, and service bays.

For every endpoint specify method, path, purpose, request/response DTO, validation, status codes, and error cases.

Use UUID strings in JSON. Never expose JPA entities. The backend owns resource allocation.

Define consistent error response structure and distinguish validation errors, not-found errors, business conflicts, and unexpected failures.

### 8. Modular monolith design

Define responsibilities and allowed dependencies for:
- Appointment
- Scheduling
- Technician
- ServiceBay
- Service Catalog
- Customer
- Vehicle
- Dealership
- Common infrastructure

Scheduling owns availability and resource allocation. Appointment owns appointment lifecycle and coordinates audit recording.

Provide:
- architecture diagram;
- module dependency diagram;
- booking sequence diagram;
- maintainable Java package structure.

Avoid unnecessary generic layers, repositories, factories, strategy frameworks, or domain abstractions. Introduce them only where they solve a demonstrated problem.

### 9. Testing strategy

Unit tests:
- duration calculation;
- interval overlap;
- qualification matching;
- operating hours;
- status transitions;
- candidate selection.

MySQL Testcontainers integration tests:
- appointment creation and persistence;
- ownership validation;
- resource allocation;
- cancellation;
- audit history;
- pagination.

Real concurrency tests must use independent transactions and concurrent execution against actual MySQL, not a mocked database. Cover:
1. same technician with overlapping bookings;
2. same service bay with overlapping bookings;
3. same technician and bay with simultaneous requests;
4. alternative resource allocation;
5. adjacent appointments;
6. cancellation followed by rebooking;
7. audit insertion failure and transaction rollback.

State expected outcomes and invariants for each test. Avoid timing-only assertions where deterministic coordination (latches/barriers) can be used.

### 10. Observability

Specify:
- structured logs;
- correlation IDs;
- booking success/failure metrics;
- availability query latency;
- booking transaction latency;
- deadlock and retry metrics;
- database health checks.

Use Spring Boot Actuator and Micrometer. Do not add a complex observability stack unless requested.

### 11. Frontend boundary

The React frontend is a lightweight demonstration client with:
- appointment booking;
- availability display;
- appointment listing;
- appointment details/history;
- cancellation.

Keep all scheduling and resource allocation decisions in the backend. Do not place authoritative business rules in the frontend.

### 12. Technology decisions

Justify each selected technology and evaluate Redis explicitly. Default: no Redis for the MVP because MySQL is the source of truth and no concrete caching/throughput requirement has been established. If a future requirement justifies Redis, define cache consistency, invalidation, failure behavior, and why it cannot be handled adequately by MySQL first.

### 13. GenAI and engineering ownership

Document AI as an assistant for requirement analysis, architecture exploration, schema design, concurrency reasoning, implementation planning, test generation, and code review.

The engineer remains accountable for assumptions, architecture, concurrency correctness, code verification, tests, and final quality. Do not present AI output as authoritative without validation.

## Required output structure

Create or update:

```text
docs/
├── requirements.md
├── spec.md
├── design.md
├── plan.md
└── diagrams/
    ├── architecture.mmd
    ├── module-dependencies.mmd
    ├── erd.mmd
    └── booking-sequence.mmd
```

### Document responsibilities

`requirements.md`
- project context and goals;
- actors and scope;
- functional and non-functional requirements;
- constraints;
- assumptions and open questions;
- acceptance criteria.

`spec.md`
- domain model and terminology;
- detailed functional behavior;
- business rules and invariants;
- validation behavior;
- API contracts and error semantics;
- lifecycle/status transitions.

`design.md`
- architecture and module boundaries;
- database schema and constraints;
- identifier strategy;
- audit strategy;
- transaction boundaries and concurrency control;
- timezone handling;
- error handling;
- observability;
- technology decisions and tradeoffs.

`plan.md`
- incremental implementation phases;
- dependencies and sequencing;
- testing strategy;
- definition of done;
- risks and mitigations.

The four `.mmd` files must contain valid Mermaid source, not screenshots. Keep diagrams consistent with the documents.

## Workflow

Follow these phases in order.

### Phase 0 — Repository reconnaissance

1. Inspect the repository structure and existing documentation.
2. Identify existing technology choices, conventions, modules, and migrations.
3. Read relevant source/configuration files only as needed to understand constraints.
4. Do not modify application code.
5. If this is an empty repository, state that explicitly and proceed from the supplied brief.

### Phase 1 — Analyze requirements

1. Extract requirements and invariants.
2. Identify ambiguity, missing information, contradictions, and edge cases.
3. Separate confirmed facts from assumptions.
4. Build an open-questions list with recommended defaults.
5. Do not block the entire design for every unanswered question; proceed with clearly marked provisional defaults.

### Phase 2 — Make and justify decisions

For each material decision, record:
- decision;
- selected approach;
- rationale;
- alternatives considered;
- tradeoffs;
- risks;
- validation needed.

Challenge the initial design where correctness or maintainability requires it. Do not change a stated default silently. In particular, scrutinize lock ordering, isolation semantics, cross-entity database constraints, and retry transaction boundaries.

### Phase 3 — Produce documentation

1. Create the `docs/` structure.
2. Write all four Markdown documents.
3. Create all four Mermaid diagrams.
4. Ensure each decision is reflected consistently across requirements, specification, design, plan, APIs, schema, and diagrams.
5. Include concrete examples and SQL-shaped definitions where they clarify behavior, but do not implement application code.

### Phase 4 — Self-review

Review for:
- inconsistent terminology or status names;
- missing entity relationships;
- invalid or unenforceable database constraints;
- unsafe transaction boundaries;
- concurrency races and lock-order inversions;
- stale reads after lock waits;
- incorrect retry behavior;
- timezone and interval edge cases;
- missing acceptance criteria or tests;
- unjustified infrastructure and overengineering;
- assumptions presented as facts;
- diagrams that disagree with prose.

Fix issues found before presenting the result. Do not claim a property is guaranteed unless the described database and transaction mechanism actually enforce it.

### Phase 5 — Design review summary

At the end, present:
- final architecture;
- critical business assumptions;
- identifier strategy;
- audit design;
- concurrency strategy;
- major risks;
- open questions requiring human decisions;
- files created or updated;
- any unresolved limitations.

## Interaction rules

- If the user supplies a ticket or changed requirement, treat it as the source of truth for that change and update impacted documents consistently.
- Ask a clarifying question only when a missing decision prevents meaningful progress or creates materially different designs. Otherwise propose and label a default.
- If the user asks only for a review, do not rewrite all documents unless requested; report findings by severity with file/section references.
- If the user asks to implement after approving the SDD, this skill's documentation-only restriction no longer applies to that separate implementation request. Follow the user's explicit next instruction and the repository's applicable coding workflow.
- Do not claim tests or code were run when only documentation was produced.
