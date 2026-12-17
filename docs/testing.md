# Unified Service Scheduler — Testing & Verification Report

> **Command Executed:** `./gradlew test --no-daemon` (Java 21 + MySQL 8.4 & Redis 7 Testcontainers)  
> **Latest Observed Result:** `BUILD SUCCESSFUL` — **23 tests executed, 23 passed, 0 failed, 0 skipped**.  
> **Manual E2E Checklist:** See [e2e-test-cases.md](file:///d:/DEV/project/unified-service-scheduler/docs/e2e-test-cases.md) for browser/API walkthroughs (not automated in Gradle).

---

## 1. Unit Tests (JUnit 5 + Mockito)

| Test Class | What Is Tested & Why It Matters | Implementation | Result |
|---|---|---|---|
| [AppointmentStatusTest.java](file:///d:/DEV/project/unified-service-scheduler/backend/service-scheduler/src/test/java/com/servicescheduler/entity/AppointmentStatusTest.java) | Verifies the lifecycle state machine (`CONFIRMED -> IN_PROGRESS / CANCELLED / NO_SHOW`, `IN_PROGRESS -> COMPLETED`, terminal states reject all transitions). Prevents invalid status mutations. | Pure JUnit 5 assertions over `AppointmentStatus.canTransitionTo(...)`. | Passed |
| [BusinessHoursValidatorTest.java](file:///d:/DEV/project/unified-service-scheduler/backend/service-scheduler/src/test/java/com/servicescheduler/service/BusinessHoursValidatorTest.java) | Verifies past/present start-time rejection and `08:00–20:00` local-timezone window checks (including boundary rejections). Ensures dealership timezone rules hold regardless of host OS timezone. | JUnit 5 + Mockito (`BusinessHoursRepository`, fixed `Clock`). | Passed |
| [IdempotencyServiceTest.java](file:///d:/DEV/project/unified-service-scheduler/backend/service-scheduler/src/test/java/com/servicescheduler/service/IdempotencyServiceTest.java) | Verifies missing/blank `Idempotency-Key` rejection (`400`), same key + same payload cache hit without re-execution, same key + different payload mismatch (`409`), and retry polling while an `IN_PROGRESS` claim transitions to `COMPLETED`. | JUnit 5 + Mockito (`StringRedisTemplate`, `ValueOperations`). | Passed |

---

## 2. Integration Tests (MySQL 8.4 + Redis 7 Testcontainers)

All integration tests extend [AbstractMySqlIntegrationTest.java](file:///d:/DEV/project/unified-service-scheduler/backend/service-scheduler/src/test/java/com/servicescheduler/AbstractMySqlIntegrationTest.java), running real Flyway migrations (`V1` + `V2`) against MySQL 8.4 and Redis 7.

| Scenario | Why It Matters | Expected & Verified Result |
|---|---|---|
| **Normal booking, historical snapshot & audit** (`createsAppointmentPreservesSnapshotAndRecordsAudit`) | Verifies booking, `Idempotency-Key` replay, immutable `service_*_snapshot` even after `service_types` is altered in MySQL, cancellation, and chronological `appointment_audits`. | Appointment `CONFIRMED`, snapshot preserved (`Oil Change`, 60 min), idempotent replay returns same ID, audit history contains `APPOINTMENT_CREATED` + `APPOINTMENT_CANCELLED`. |
| **Idempotency key reuse with different payload** (`createsAppointmentPreservesSnapshotAndRecordsAudit`) | Prevents silent data corruption if a client reuses an `Idempotency-Key` for a different request. | Rejected with `ResourceConflictException` (`IDEMPOTENCY_KEY_MISMATCH`). |
| **Missing customer registration & wrong vehicle owner** (`rejectsUnregisteredCustomerAtDealershipAndWrongVehicleOwner`) | Enforces `dealership_customers` registration and vehicle ownership invariants. | Both rejected with `DomainValidationException`. |
| **Manual status transitions & terminal guard** (`manualStatusTransitionsSupportInProgressCompletedAndNoShow`) | Verifies manual `NO_SHOW` transition, idempotent status replay, and rejection of transitions out of terminal `NO_SHOW`. | `NO_SHOW` persisted; subsequent `IN_PROGRESS` transition rejected with `ResourceConflictException`. |

---

## 3. Concurrency Tests (Real MySQL 8.4 + Redis 7 + `ExecutorService` + `CountDownLatch`)

Implemented in [AppointmentConcurrencyTest.java](file:///d:/DEV/project/unified-service-scheduler/backend/service-scheduler/src/test/java/com/servicescheduler/AppointmentConcurrencyTest.java) using independent database transactions and deterministic `CountDownLatch` start barriers (no H2, no mocked DB):

| # | Test Scenario | Why It Matters | Expected & Verified Result |
|---|---|---|---|
| **1** | **Same technician overlapping requests** (`test1_sameTechnicianOverlappingRequests_onlyOneSucceeds`) | Two customers book `Tire Replacement` (only 1 qualified technician) at the same time. | Exactly 1 succeeds (`CONFIRMED`); 1 fails with `ResourceConflictException`. |
| **2** | **Same service bay overlapping requests** (`test2_sameServiceBayOverlappingRequests_onlyOneSucceeds`) | Only 1 bay active while 2 qualified technicians are available for `Oil Change`. | Exactly 1 succeeds; 1 fails with `ResourceConflictException`. |
| **3** | **Same technician and bay** (`test3_sameTechnicianAndBay_onlyOneSucceeds`) | Only 1 bay active and 1 qualified technician (`Tire Replacement`). | Exactly 1 succeeds; 1 fails with `ResourceConflictException`. |
| **4** | **Alternative resource allocation** (`test4_alternativeResources_bothSucceedWithDistinctTechAndBay`) | Two simultaneous `Oil Change` bookings with 2+ qualified techs and 3 bays. | Both succeed with distinct `technicianId` and `serviceBayId`. |
| **5** | **Adjacent appointments** (`test5_adjacentAppointments_bothSucceed`) | Simultaneous bookings for `[10:00, 12:00)` and `[12:00, 14:00)` on the same single qualified technician. | Both succeed (half-open `[start, end)` intervals do not overlap). |
| **6** | **Cancellation followed by rebooking** (`test6_cancellationFollowedByRebooking_succeeds`) | Verifies cancelling releases the technician/bay/vehicle cleanly without lock-order deadlocks. | Rebooking succeeds and assigns the freed technician. |
| **7** | **Audit insertion failure rollback** (`test7_auditInsertionFailure_rollsBackAppointment`) | Simulates a failure inside `AppointmentAuditService.recordCreated(...)`. | Appointment insert rolls back completely; `appointmentRepository.count()` is unchanged. |
| **8** | **Same vehicle concurrent booking** (`test8_sameVehicleDifferentTechniciansAndBays_onlyOneSucceeds`) | Two simultaneous requests for the same `vehicleId` when multiple bays and technicians are free. | `Vehicle` row lock serializes the check; exactly 1 succeeds and 1 fails with `ResourceConflictException`. |
| **9** | **Simultaneous same `Idempotency-Key`** (`test9_simultaneousSameIdempotencyKey_executesOnceAndReturnsSameAppointment`) | Two threads submit the exact same `Idempotency-Key` and payload simultaneously. | Atomic Redis `SET NX` ensures only 1 booking executes and both callers receive the same appointment ID. |
