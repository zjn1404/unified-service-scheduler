# Unified Service Scheduler — E2E Test Cases

> **Environment:** `docker compose up --build` (MySQL 8 + Redis 7 + Spring Boot) + React UI (`cd frontend && npm run dev` at `http://localhost:5173`).  
> **Seeded Dealerships:**
> - **Downtown Auto Service** (`019b0000-0001-7000-8000-000000000001`, `Asia/Ho_Chi_Minh`)
> - **Westside Motors Center** (`019b0000-0001-7000-8000-000000000002`, `America/New_York`)
> - **Northgate EV & Service Hub** (`019b0000-0001-7000-8000-000000000003`, `Asia/Ho_Chi_Minh`)

---

## 1. Happy-Path Booking & Availability (UI + API)

| ID | Scenario | Steps | Expected Result |
|---|---|---|---|
| **E2E-01** | **Initial Load & Seeded Data** | Open `http://localhost:5173`. | Dealership dropdown loads 3 dealerships; Downtown Auto Service shows 2 pre-seeded appointments (`CONFIRMED` and `IN_PROGRESS`). |
| **E2E-02** | **Check Availability (Available)** | Select Downtown Auto Service → Alice Nguyen → Toyota Camry → Oil Change → `2027-01-20T09:00` → Click **Check Availability**. | Availability card shows `Available: Yes`, `Duration: 60 min`, `Technicians: 2`, `Bays: 3`, `Within 08:00–20:00`. |
| **E2E-03** | **Book Appointment** | With the same inputs, click **Book Slot**. | Green banner confirms booking with assigned technician & bay; new `CONFIRMED` row appears in the Appointments table. |
| **E2E-04** | **Adjacent Slot Booking** | Book Bob Tran (Honda Civic) for Oil Change at `2027-01-20T10:00` (immediately after Alice's `09:00–10:00` slot). | Booking succeeds (`201 Created`); half-open `[09:00, 10:00)` and `[10:00, 11:00)` do not conflict. |

---

## 2. Lifecycle Transitions & Audit History

| ID | Scenario | Steps | Expected Result |
|---|---|---|---|
| **E2E-05** | **Start & Complete Service** | On a `CONFIRMED` appointment, click **Start** → then click **Complete**. | Status transitions `CONFIRMED → IN_PROGRESS → COMPLETED`; action buttons update accordingly. |
| **E2E-06** | **Mark No-Show** | On a `CONFIRMED` appointment, click **No-Show**. | Status becomes `NO_SHOW` and releases the technician, bay, and vehicle for that time slot. |
| **E2E-07** | **Cancel & Rebook Freed Slot** | Click **Cancel** on a `CONFIRMED` appointment, then book the same time/service for another customer. | Cancellation succeeds (`CANCELLED`), and the freed slot can be booked again. |
| **E2E-08** | **Audit History Inspection** | Click **History** on any appointment. | Audit panel displays chronological `APPOINTMENT_CREATED`, `STATUS_CHANGED`, and/or `APPOINTMENT_CANCELLED` events. |

---

## 3. Validation & Business Rule Enforcement

| ID | Scenario | Steps | Expected Result |
|---|---|---|---|
| **E2E-09** | **Past Appointment Rejected** | Select a past date/time (e.g., `2020-01-01T10:00`) and click **Book Slot**. | Error banner displays `Appointment startTime must be in the future.` (`400 Bad Request`). |
| **E2E-10** | **Outside Operating Hours / Closed Day** | Select Sunday (e.g., `2027-01-17T10:00`) or `2027-01-20T19:30` for a 60-min service. | Availability returns `Available: No` (`Outside hours`); booking returns `400 Bad Request` (`OUTSIDE_BUSINESS_HOURS`). |
| **E2E-11** | **Unregistered Customer at Dealership** | `POST /api/v1/appointments` with Westside (`...0002`) and Bob Tran (`...0002`, registered only at Downtown). | Returns `400 Bad Request` (`CUSTOMER_NOT_REGISTERED_AT_DEALERSHIP`). |
| **E2E-12** | **Wrong Vehicle Owner** | `POST /api/v1/appointments` with Alice (`...0001`) and Bob's vehicle (`...0002`). | Returns `400 Bad Request` (`VEHICLE_OWNERSHIP_MISMATCH`). |

---

## 4. Concurrency & Idempotency (API / `curl` / Testcontainers)

| ID | Scenario | Steps | Expected Result |
|---|---|---|---|
| **E2E-13** | **Missing `Idempotency-Key` Header** | `POST /api/v1/appointments` without `Idempotency-Key`. | Returns `400 Bad Request` (`INVALID_REQUEST`). |
| **E2E-14** | **Same `Idempotency-Key` + Same Payload** | Send the exact same `POST /api/v1/appointments` request twice with `Idempotency-Key: e2e-key-1`. | Both return `201 Created` with the **exact same appointment `id`**; only 1 row created in MySQL. |
| **E2E-15** | **Same `Idempotency-Key` + Different Payload** | Send `POST /api/v1/appointments` with `Idempotency-Key: e2e-key-1` and a different `startTime`. | Returns `409 Conflict` (`IDEMPOTENCY_KEY_MISMATCH`). |
| **E2E-16** | **Same Vehicle Double-Booking** | Book Alice's Toyota Camry (`...0001`) at `2027-01-15T02:00:00Z` (already booked in seed data). | Returns `409 Conflict` (`VEHICLE_CONFLICT`), even though another technician and bay are free. |
