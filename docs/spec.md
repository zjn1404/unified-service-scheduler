# Unified Service Scheduler — Functional & API Specification

> **Source Material:** [system-specification-v1.md](file:///d:/DEV/project/unified-service-scheduler/docs/input/system-specification-v1.md)  
> **Companion Documents:** [requirements.md](file:///d:/DEV/project/unified-service-scheduler/docs/requirements.md) | [design.md](file:///d:/DEV/project/unified-service-scheduler/docs/design.md) | [plan.md](file:///d:/DEV/project/unified-service-scheduler/docs/plan.md)

---

## 1. Domain Model and Terminology

- **Dealership:** A physical service location with an IANA `timezone` (e.g., `Asia/Ho_Chi_Minh`), `active` flag, and per-weekday `BusinessHours`.
- **Customer:** A vehicle owner who can be associated with **multiple dealerships** via `dealership_customers`.
- **Vehicle:** A physical vehicle linked to its owning `Customer` (`customer_id`).
- **ServiceType:** A dealership-specific service offering with `name`, `description`, `duration_minutes > 0`, `active` flag, and required `Qualification`s.
- **Qualification:** A global reference certification/skill.
- **Technician:** A dealership employee with `active` flag and zero or more `Qualification`s.
- **ServiceBay:** An exclusive, **interchangeable** physical workstation at a `Dealership` with `active` flag (Option A: any active bay can handle any service).
- **Appointment:** A persisted reservation binding `(Dealership, Customer, Vehicle, ServiceType, Technician, ServiceBay)` over `[start_time, end_time)` in UTC, storing a **snapshot** of service name, description, and duration at booking time.
- **AppointmentAudit:** An append-only record of a lifecycle mutation on an `Appointment`.

---

## 2. Business Rules and Invariants

| Rule ID | Rule | Status |
|---|---|---|
| **BR-01** | **Duration & Snapshot:** `endTime = startTime.plusMinutes(serviceType.durationMinutes)`. Client cannot override duration or `endTime`. Appointments persist `service_name_snapshot`, `service_description_snapshot`, and `service_duration_minutes_snapshot` so later `ServiceType` edits never alter existing appointments. | Confirmed |
| **BR-02** | **Half-Open Intervals:** Appointments occupy `[startTime, endTime)`. Adjacent intervals (`A.endTime == B.startTime`) do **not** overlap. Overlap predicate: `existing.startTime < requested.endTime AND existing.endTime > requested.startTime`. | Confirmed |
| **BR-03** | **Resource-Reserving Statuses:** Only `CONFIRMED` and `IN_PROGRESS` appointments reserve a `Technician`, `ServiceBay`, and `Vehicle`. `COMPLETED`, `CANCELLED`, and `NO_SHOW` do not. | Confirmed |
| **BR-04** | **Qualification & Bay Matching:** A `Technician` is eligible iff `active == true` and they hold **every** `Qualification` required by `ServiceType`. All active `ServiceBay`s at the dealership are eligible (interchangeable). | Confirmed |
| **BR-05** | **Exclusive Resources:** At any instant `t`, a `ServiceBay`, `Technician`, or `Vehicle` can belong to at most one resource-reserving appointment. | Confirmed |
| **BR-06** | **Operating Hours:** One operating window per weekday: **08:00–20:00** in the dealership's IANA `timezone` (split shifts out of scope). Both `localStart` and `localEnd` must fall within `[open_time, close_time]` on the same open day (`closed = false`). | Confirmed |
| **BR-07** | **Past-Time & Lead Time:** Reject appointments with `startTime <= Instant.now()`. No minimum booking lead time for MVP. | Confirmed |
| **BR-08** | **Deterministic Candidate Selection:** Eligible active technicians and active service bays are sorted by UUID ascending and tried in deterministic order up to a bounded retry limit. | Confirmed |
| **BR-09** | **Informational Availability:** `GET /availability` never reserves resources; `POST /appointments` always revalidates inside a locking transaction owned by `Scheduling`. | Confirmed |
| **BR-10** | **Customer-Dealership Registration:** Customer must be registered with the target dealership in `dealership_customers` before booking there. | Confirmed |

---

## 3. Lifecycle and Status Transitions

### Allowed Statuses
`CONFIRMED`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED`, `NO_SHOW`

### State Transition Matrix
| From | To | Trigger / Endpoint | Releases Resources? | Audit Event |
|---|---|---|---|---|
| *(new)* | `CONFIRMED` | `POST /api/v1/appointments` | No (reserves) | `APPOINTMENT_CREATED` |
| `CONFIRMED` | `CANCELLED` | `PATCH /api/v1/appointments/{id}/cancel` | Yes | `APPOINTMENT_CANCELLED` |
| `CONFIRMED` | `IN_PROGRESS` | `PATCH /api/v1/appointments/{id}/status` (manual staff action) | No | `STATUS_CHANGED` |
| `CONFIRMED` | `NO_SHOW` | `PATCH /api/v1/appointments/{id}/status` (manual staff action; no background job) | Yes | `STATUS_CHANGED` |
| `IN_PROGRESS` | `COMPLETED` | `PATCH /api/v1/appointments/{id}/status` (manual staff action) | Yes | `STATUS_CHANGED` |

- Any transition not listed above MUST be rejected with `409 Conflict` (`INVALID_STATUS_TRANSITION`).

---

## 4. Validation Behavior

Before acquiring resource locks, `POST /api/v1/appointments` validates:
1. **Request schema:** All 5 fields present, valid UUID format, valid ISO-8601 timestamp (`400 Bad Request`).
2. **Entity existence:** Dealership, customer, vehicle, and service type exist (`404 Not Found`).
3. **Active flags:** Dealership is active and service type is active (`400 Bad Request` / `409 Conflict`).
4. **Cross-entity consistency:**
   - Customer is registered at the dealership in `dealership_customers` (`400 Bad Request` / `CUSTOMER_NOT_REGISTERED_AT_DEALERSHIP`).
   - `vehicle.customerId == customerId` (`400 Bad Request` / `VEHICLE_OWNERSHIP_MISMATCH`).
   - `serviceType.dealershipId == dealershipId` (`400 Bad Request` / `SERVICE_TYPE_DEALERSHIP_MISMATCH`).
5. **Time & operating hours:** `startTime > now`, and `[localStart, localEnd)` fits within the dealership's `08:00–20:00` window (`400 Bad Request` / `PAST_APPOINTMENT_TIME` or `OUTSIDE_BUSINESS_HOURS`).
6. **Eligible resources exist:** At least one active qualified technician and one active bay exist at the dealership (`409 Conflict` if none).

---

## 5. REST API Contracts (`/api/v1`)

All IDs in JSON are lowercase hyphenated UUID strings. Timestamps are ISO-8601 UTC (`Z`) or offset-aware. Never expose JPA entities.

### 5.1 `POST /api/v1/appointments`
Requires `Idempotency-Key` header (backed by Redis, checked before processing; missing header returns `400 Bad Request`). Repeating the same key with the same payload returns the cached response from the previous request; reusing the same key with a different payload returns `409 Conflict` (`IDEMPOTENCY_KEY_MISMATCH`).
**Request Body:**
```json
{
  "dealershipId": "019b0000-0000-7000-8000-000000000001",
  "customerId": "019b0000-0000-7000-8000-000000000002",
  "vehicleId": "019b0000-0000-7000-8000-000000000003",
  "serviceTypeId": "019b0000-0000-7000-8000-000000000004",
  "startTime": "2026-12-20T10:00:00+07:00"
}
```
**Success (`201 Created`):**
```json
{
  "id": "019b0000-0000-7000-8000-000000000005",
  "dealershipId": "019b0000-0000-7000-8000-000000000001",
  "customerId": "019b0000-0000-7000-8000-000000000002",
  "vehicleId": "019b0000-0000-7000-8000-000000000003",
  "serviceTypeId": "019b0000-0000-7000-8000-000000000004",
  "serviceSnapshot": {
    "name": "Oil Change",
    "description": "Standard synthetic oil and filter replacement",
    "durationMinutes": 60
  },
  "status": "CONFIRMED",
  "technician": { "id": "019b0000-0000-7000-8000-000000000006", "name": "John" },
  "serviceBay": { "id": "019b0000-0000-7000-8000-000000000007", "name": "Bay 2" },
  "startTime": "2026-12-20T03:00:00Z",
  "endTime": "2026-12-20T04:00:00Z"
}
```
**Errors:** `400`, `404`, `409`, `500`.

### 5.2 `GET /api/v1/availability`
**Query Params:** `dealershipId`, `serviceTypeId`, `startTime`.  
**Response (`200 OK`):** `{ "available": true, "durationMinutes": 60, "availableTechnicians": 2, "availableServiceBays": 3, "withinBusinessHours": true }`.

### 5.3 `GET /api/v1/appointments/{id}` & `GET /api/v1/appointments`
- `GET /appointments/{id}` returns `AppointmentResponse` (`200`) or `404`.
- `GET /appointments` accepts `dealershipId` (required), `customerId` (optional), `date` (optional), `from` (optional), `to` (optional), `page`, `size`.

### 5.4 `PATCH /api/v1/appointments/{id}/cancel`
Requires `Idempotency-Key` header (backed by Redis). Idempotently transitions `CONFIRMED -> CANCELLED`, releases resources, and records `APPOINTMENT_CANCELLED`. Returns `200`, `400`, `404`, or `409`.

### 5.5 `PATCH /api/v1/appointments/{id}/status`
Requires `Idempotency-Key` header (backed by Redis). Idempotent manual staff status transition endpoint for `IN_PROGRESS`, `COMPLETED`, and `NO_SHOW`.  
**Request Body:** `{ "status": "NO_SHOW" }` (with optional `"reason"`).  
**Responses:** `200 OK`, `400 Bad Request` (invalid status value or `CANCELLED` — use `/cancel`), `404 Not Found`, `409 Conflict` (disallowed transition).

### 5.6 `GET /api/v1/appointments/{id}/history`
Returns chronological `AppointmentAuditResponse` list (`ORDER BY occurred_at ASC, id ASC`).

### 5.7 Supporting Lookup Endpoints
- `GET /api/v1/dealerships`
- `GET /api/v1/dealerships/{id}/customers`
- `GET /api/v1/customers/{id}/vehicles` (and `GET /api/v1/dealerships/{id}/vehicles` filtered by `customerId`)
- `GET /api/v1/dealerships/{id}/service-types`
- `GET /api/v1/dealerships/{id}/technicians`
- `GET /api/v1/dealerships/{id}/service-bays`

---

## 6. Standard Error Response Format

RFC 9457 `ProblemDetail` / `ErrorResponse` with `timestamp`, `status`, `error`, `code`, `message`, `path`, `correlationId`, and optional `fieldErrors` for `400` validation errors.
