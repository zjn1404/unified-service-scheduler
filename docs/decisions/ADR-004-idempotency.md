# ADR-004: Redis-Backed Atomic Write-API Idempotency

**Status:** Accepted  
**Date:** 2026-12-17

## Context / Problem
Network retries or duplicate UI clicks on write endpoints (`POST /api/v1/appointments`, `PATCH /api/v1/appointments/{id}/cancel`, `PATCH /api/v1/appointments/{id}/status`) can cause duplicate bookings or conflicting errors. A naive `GET` then `SET` check in Redis introduces a check-then-act race when two identical requests arrive simultaneously.

## Options Considered
1. **Redis Atomic `SET NX` (`IN_PROGRESS` / `COMPLETED` + Payload Hash):** Require `Idempotency-Key` header on all write endpoints; claim atomically with `SET NX` (30s TTL for `IN_PROGRESS`, 24h TTL for `COMPLETED`) before executing business logic.
2. **MySQL `idempotency_keys` Table:** Persist keys in MySQL within the booking transaction.
3. **Optional / No Idempotency:** Rely only on client behavior.

## Decision
Require `Idempotency-Key` on all write endpoints, enforced before business processing via **Redis 7** (`IdempotencyService`) using atomic `SET NX` with `IN_PROGRESS` / `COMPLETED` states and a SHA-256 request payload hash.

## Consequences & Tradeoffs
- **Pros:**
  - Duplicate requests with the same key and payload return the original cached response without re-executing database transactions.
  - Concurrent requests with the same key are serialized via `IN_PROGRESS` polling instead of racing through a check-then-act gap.
  - Reusing a key with a different payload is rejected deterministically with `409 Conflict` (`IDEMPOTENCY_KEY_MISMATCH`).
  - Failed executions delete the `IN_PROGRESS` key so transient failures can be retried.
  - Keeps MySQL 8 focused strictly on business records and resource locks.
- **Cons / Tradeoffs:**
  - Adds Redis 7 as a runtime dependency for write APIs.
  - Cached responses expire after 24 hours (`COMPLETED_TTL`).
