# sync-admin Specification

## Purpose

Defines the unified scrape-import-enrich cycle triggered via HTTP admin endpoints. Covers the sync lifecycle, persistence model, concurrent-run guard, and enrichment integration.

---

## Requirements

### Requirement: Trigger Async Sync

The system MUST expose `POST /api/admin/sync` that triggers the full scrape-import-enrich cycle asynchronously and returns `202 Accepted` with the generated `runId` immediately, without waiting for the cycle to complete.

The system MUST reject any concurrent sync attempt while a run is in `running` status, returning `409 Conflict`.

#### Scenario: Trigger sync on idle system

- GIVEN no sync run is currently in `running` status
- WHEN `POST /api/admin/sync` is called
- THEN the response is `202 Accepted`
- AND the response body contains a `runId`
- AND a new row is inserted into `sync_runs` with `status = running`

#### Scenario: Concurrent sync attempt

- GIVEN a sync run is currently in `running` status
- WHEN `POST /api/admin/sync` is called
- THEN the response is `409 Conflict`
- AND no new sync run is started

---

### Requirement: Query Latest Sync Result

The system MUST expose `GET /api/admin/sync/latest` that returns the most recent sync run record.

The system MUST expose `GET /api/admin/sync/{runId}` that returns the sync run record for the given ID.

Both endpoints MUST return `404 Not Found` when no matching record exists.

#### Scenario: Retrieve latest run after completion

- GIVEN at least one sync run has been executed
- WHEN `GET /api/admin/sync/latest` is called
- THEN the response is `200 OK`
- AND the body contains `runId`, `status`, `startedAt`, `completedAt`, and `stats`

#### Scenario: Retrieve specific run by ID

- GIVEN a sync run exists with a known `runId`
- WHEN `GET /api/admin/sync/{runId}` is called
- THEN the response is `200 OK`
- AND the body matches the stored record for that `runId`

#### Scenario: No runs exist

- GIVEN no sync runs have ever been executed
- WHEN `GET /api/admin/sync/latest` is called
- THEN the response is `404 Not Found`

---

### Requirement: Sync Runs Persistence

The system MUST persist each sync run in a `sync_runs` table with the following fields:

| Column | Type | Notes |
|---|---|---|
| `id` | TEXT / UUID | Primary key, generated per run |
| `status` | TEXT | `running`, `completed`, or `failed` |
| `started_at` | DATETIME | Set when run is created |
| `completed_at` | DATETIME | Set when run finishes (nullable) |
| `stats` | TEXT (JSON) | Counts: concerts, salas, artists, errors, discrepancies |
| `error_message` | TEXT | Populated on `failed` status (nullable) |

On successful completion the system MUST update `status` to `completed` and set `completed_at`.
On failure the system MUST update `status` to `failed`, set `completed_at`, and populate `error_message`.

#### Scenario: Successful run recorded

- GIVEN a sync run completes without error
- WHEN the run finishes
- THEN the `sync_runs` row for that `runId` has `status = completed`
- AND `completed_at` is set
- AND `stats` contains non-null counts for concerts, salas, and artists

#### Scenario: Failed run recorded

- GIVEN a scraper error occurs mid-run
- WHEN the error propagates to SyncUseCase
- THEN the `sync_runs` row has `status = failed`
- AND `error_message` contains a non-empty description of the failure
- AND any partial DB upserts already committed remain in the database

---

### Requirement: Unified Sync Flow

The system MUST execute the sync cycle in the following order:

1. Query DB for existing concert and sala IDs
2. Scrape only new concerts and salas (skip known IDs)
3. Upsert in FK-safe order: salas → artists → concerts
4. Delete concerts whose event date is in the past
5. Bump `sync_metadata` timestamp
6. Detect quality issues (discrepancy reporter)
7. Trigger Tavily enrichment for artists without description

The system MUST NOT require or produce any staging files during this flow.

#### Scenario: First run (empty DB)

- GIVEN the database has no existing concerts, salas, or artists
- WHEN `POST /api/admin/sync` triggers the cycle
- THEN all scraped concerts, salas, and artists are upserted
- AND `sync_runs.stats` reflects the full count of inserted records

#### Scenario: Recurring run (incremental)

- GIVEN the database already contains concerts and salas from a prior run
- WHEN `POST /api/admin/sync` triggers the cycle
- THEN only concerts and salas not present in the DB are scraped and upserted
- AND artists without a description are re-enriched via Tavily

#### Scenario: Tavily enrichment applied

- GIVEN the sync upsert phase completes
- WHEN Tavily enrichment runs
- THEN artists without a description receive enriched data persisted to the DB
- AND enrichment errors do not abort the sync run

---

### Requirement: Scraper Module as Library

The `scraper` module MUST NOT contain a Spring Boot application entry point, Boot plugin, `bootJar` task, or `@Profile` annotations on its service beans.

The `scraper` module MUST be buildable as a plain `java-library` and consumable as a compile dependency by the `api` module.

All scraper configuration properties MUST be defined in `api/application.properties`.

#### Scenario: Scraper consumed as library

- GIVEN the `api` module declares `implementation project(':scraper')` in its build
- WHEN the `api` module compiles
- THEN all scraper parsers, use cases, and domain objects are available without a `main` class
- AND no `bootJar` artifact is produced for the `scraper` module

---

### Requirement: Staging Layer Elimination

The system MUST NOT contain any staging writer ports, staging file adapters, staging DTOs, or an `ImportUseCase`.

All logic previously in `ImportUseCase` MUST be consolidated into `SyncUseCase`.

#### Scenario: No staging files produced

- GIVEN a sync run is triggered
- WHEN the cycle completes
- THEN no files are created under `data/staging/` or any equivalent path
- AND no staging-related classes are referenced at runtime

---

## Out of Scope

- `markDeleted` / `deletedIds` (no-op, unchanged)
- Scheduled or cron-based sync execution
- Concert cancellation detection
- Frontend UI for sync status
