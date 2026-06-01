# Tasks: Tavily Hybrid Autofill by Severity

## Review Workload Forecast

| Field | Value |
|-------|-------|
| Estimated changed lines | ~550–650 (prod ~280, tests ~300) |
| 400-line budget risk | High |
| Chained PRs recommended | Yes |
| Suggested split | PR 1: Foundation + auto_approved threading → PR 2: Hybrid fill logic + applyResolution → PR 3: Batch endpoint + list/filter + field fix |
| Delivery strategy | ask-on-risk |
| Chain strategy | pending — decision needed before apply |

Decision needed before apply: Yes
Chained PRs recommended: Yes
Chain strategy: pending
400-line budget risk: High

### Suggested Work Units

| Unit | Goal | Likely PR | Notes |
|------|------|-----------|-------|
| 1 | Schema migration + domain record + DTO + port signatures + auto_approved threading (VALID_STATUSES, W-01, guardNotTerminal) | PR 1 | Base: main; self-contained — existing tests still pass after |
| 2 | Hybrid fill logic + applyResolution extraction + enrichable-field fix + @Value threshold config | PR 2 | Base: PR 1 branch |
| 3 | Batch approve endpoint + list minScore/sort filter | PR 3 | Base: PR 2 branch |

---

## Phase 1 — Foundation: schema, domain, ports, auto_approved threading

> All RED→GREEN pairs. Build stays green after each GREEN step.

- [x] 1.1 **RED** — `SqliteSchemaMigrationsTest`: add test `ensureScoreColumn_isIdempotentOnLegacyTable` — verify `score REAL` column added when absent, no-op on re-run.  
  File: `api/src/test/java/.../adapters/out/sqlite/DataQualitySqliteAdapterTest.java` (or dedicated `SqliteSchemaMigrationsTest.java`)

- [x] 1.2 **GREEN** — `SqliteSchemaMigrations.java`: add `ensureScoreColumn(Connection)` mirroring `ensureSeverityColumn` — PRAGMA guard + `ALTER TABLE data_quality ADD COLUMN score REAL`.  
  File: `api/src/main/java/.../adapters/out/sqlite/SqliteSchemaMigrations.java`

- [x] 1.3 **GREEN** — `SqliteConfig.java`: call `ensureScoreColumn(connection)` in the `migrationPopulator` lambda alongside `ensureSeverityColumn`.  
  File: `api/src/main/java/.../adapters/out/sqlite/SqliteConfig.java`

- [x] 1.4 **GREEN** — `schema.sql`: add `score REAL` to the `data_quality` CREATE TABLE definition (new DBs get it from DDL; legacy DBs get it from migration).  
  File: `api/src/main/resources/schema.sql`

- [x] 1.5 **RED** — `DataQualityTest`: add test asserting the record can hold a non-null `score` and a null `score`.  
  File: `shared/src/test/java/.../domain/DataQualityTest.java`

- [x] 1.6 **GREEN** — `DataQuality.java`: add `Double score` field (nullable, position after `source`).  
  File: `shared/src/main/java/.../domain/DataQuality.java`

- [x] 1.7 **RED** — `DataQualityIssueDtoTest`: add test asserting `DataQualityIssueDto.from()` maps `score` correctly (non-null and null cases).  
  File: `api/src/test/java/.../adapters/in/dto/DataQualityIssueDtoTest.java`

- [x] 1.8 **GREEN** — `DataQualityIssueDto.java`: add `Double score` field; update `from(DataQuality)` to map `dq.score()`.  
  File: `api/src/main/java/.../adapters/in/dto/DataQualityIssueDto.java`

- [x] 1.9 **GREEN** — `DataQualityWritePort.java`: change `updateSuggestion` signature to include `Double score` before `Instant updatedAt`. Old: `(Long, String, String, String, Instant)` → New: `(Long, String, String, String, Double, Instant)`.  
  File: `api/src/main/java/.../application/ports/out/DataQualityWritePort.java`

- [x] 1.10 **GREEN** — `DataQualityRepositoryPort.java`: add `List<DataQuality> findByStatusAndScore(String status, double minScore, String severityFilter)` (`severityFilter` nullable).  
  File: `api/src/main/java/.../application/ports/out/DataQualityRepositoryPort.java`

- [x] 1.11 **GREEN** — `DataQualityInputPort.java`: add `int approveAll(double minScore, String severityFilter)`.  
  File: `api/src/main/java/.../application/ports/in/DataQualityInputPort.java`

- [x] 1.12 **RED** — `DataQualityUseCaseApproveRejectTest`: add tests:
  - `guardNotTerminal_rejectsAutoApproved_with409`
  - `listIssues_acceptsAutoApprovedStatus` (no exception thrown)
  - Verify `VALID_STATUSES` now includes `auto_approved` (via `listIssues(null)` calling findByStatus 5 times).  
  File: `api/src/test/java/.../application/DataQualityUseCaseApproveRejectTest.java`

- [x] 1.13 **GREEN** — `DataQualityUseCase.java` — **auto_approved thread point A**: add `"auto_approved"` to `VALID_STATUSES` list.  
  File: `api/src/main/java/.../application/DataQualityUseCase.java`

- [x] 1.14 **GREEN** — `DataQualityUseCase.java` — **auto_approved thread point B**: extend `guardNotTerminal()` to reject `"auto_approved"` with HTTP 409.  
  File: `api/src/main/java/.../application/DataQualityUseCase.java`

- [x] 1.15 **RED** — `DataQualitySqliteAdapterTest`: add tests:
  - `saveAll_preservesAutoApprovedOnReImport` (W-01 guard)
  - `rowMapper_readsScore_nonNull`
  - `rowMapper_readsScore_null`
  - `updateSuggestion_persistsScore`  
  File: `api/src/test/java/.../adapters/out/sqlite/DataQualitySqliteAdapterTest.java`

- [x] 1.16 **GREEN** — `DataQualitySqliteAdapter.java` — **auto_approved thread point C**: add `"auto_approved"` to every `IN ('auto_found','approved','rejected')` guard in `saveAll` (W-01 upsert preserve-guard). Update `ROW_MAPPER` to read `score` (null-safe). Update `updateSuggestion` to `SET score = ?` and match new port signature. Add `findByStatusAndScore` query with `WHERE status=? AND score>=?` and optional severity filter.  
  File: `api/src/main/java/.../adapters/out/sqlite/DataQualitySqliteAdapter.java`

- [x] 1.17 **GREEN** — Fix compile break: update existing `DataQualityUseCase.java` call site of `writer.updateSuggestion(...)` (in `onDataQualityCheck`) to pass a placeholder `null` score — will be replaced in Phase 2.  
  File: `api/src/main/java/.../application/DataQualityUseCase.java`

---

## Phase 2 — Hybrid fill logic, applyResolution, enrichable-field fix, config

- [x] 2.1 **RED** — `DataQualityUseCaseTest`: add tests for hybrid branch behavior:
  - `onDataQualityCheck_nonSevereAboveThreshold_autoFills_and_setsAutoApproved` (score=0.90, non_severe sala description → entity written + status=auto_approved, score persisted)
  - `onDataQualityCheck_severeAboveThreshold_setsAutoFound` (score=0.95, artist genre → no entity write, status=auto_found)
  - `onDataQualityCheck_nonSevereBelowAutoFillThreshold_setsAutoFound` (score=0.75, non_severe → auto_found, not auto_filled)
  - `onDataQualityCheck_belowRecordFloor_writesNothing` (score=0.65 → no updateSuggestion call)
  - `onDataQualityCheck_autoFillThresholdIsConfigurable` (threshold=0.9, score=0.85 non_severe → auto_found)  
  File: `api/src/test/java/.../application/DataQualityUseCaseTest.java`

- [x] 2.2 **RED** — `DataQualityUseCaseTest`: add test `autoFill_usesApplyResolutionWritePath` — verify `applyResolution` calls `updateField` on entity write port AND `syncMetadataWritePort.updateLastModified` (same as manual approve).  
  File: `api/src/test/java/.../application/DataQualityUseCaseTest.java`

- [x] 2.3 **GREEN** — `DataQualityUseCase.java`:
  - Add `@Value("${app.tavily.auto-fill-threshold:0.8}") double autoFillThreshold` field via constructor injection.
  - Extract `applyResolution(String entityType, String entityId, String field, String value, Instant now)` private method (calls `updateField` + `syncMetadataWritePort.updateLastModified`; mirrors body of `approve()`).
  - Refactor `approve()` to delegate entity write to `applyResolution`.
  - Replace `onDataQualityCheck` Tavily result handling with two-gate logic: discard if `score < 0.7`; auto-fill (applyResolution + status=`auto_approved`) if `non_severe && score >= autoFillThreshold`; else `updateSuggestion(..., "auto_found", ..., score, now)`.  
  File: `api/src/main/java/.../application/DataQualityUseCase.java`

- [x] 2.4 **RED** — `DataQualityUseCaseTest`: add tests for corrected enrichable sets:
  - `onDataQualityCheck_ghostField_phone_isSkipped` (sala phone → no Tavily call)
  - `onDataQualityCheck_ghostField_salaWebsite_isSkipped` (sala website → no Tavily call)
  - `onDataQualityCheck_concertField_isNeverEnriched`  
  File: `api/src/test/java/.../application/DataQualityUseCaseTest.java`

- [x] 2.5 **GREEN** — `DataQualityUseCase.java`: replace `SALA_ENRICHABLE_FIELDS` with `{address, description, image_url}` (drops `phone`, `website`). Keep `ARTIST_ENRICHABLE_FIELDS = {genre, website, description, image_url}`.  
  File: `api/src/main/java/.../application/DataQualityUseCase.java`

- [x] 2.6 **GREEN** — `application.properties` / `application.yml`: add `app.tavily.auto-fill-threshold=0.8` default config entry.  
  File: `api/src/main/resources/application.properties` (or equivalent)

---

## Phase 3 — Batch approve endpoint + list score filter

- [x] 3.1 **RED** — `DataQualityUseCaseApproveRejectTest` (or new `DataQualityUseCaseApproveAllTest`): add tests:
  - `approveAll_approvesAutoFoundRowsAtOrAboveMinScore`
  - `approveAll_filteredBySeverity_onlyMatchingRows`
  - `approveAll_noMatchingRows_returnsZero`
  - `approveAll_callsApplyResolutionPerApprovedRow`  
  File: `api/src/test/java/.../application/DataQualityUseCaseApproveRejectTest.java`

- [x] 3.2 **GREEN** — `DataQualityUseCase.java`: implement `approveAll(double minScore, String severityFilter)` — calls `repository.findByStatusAndScore("auto_found", minScore, severityFilter)`, calls `applyResolution` per row, calls `writer.updateStatus(id, "approved", now)`, returns count.  
  File: `api/src/main/java/.../application/DataQualityUseCase.java`

- [x] 3.3 **RED** — `DataQualityAdminApiTest`: add tests:
  - `approveAll_returns200WithCount`
  - `approveAll_missingMinScore_returns400`
  - `approveAll_withSeverityFilter_delegates`
  - `listIssues_withMinScore_delegates`  
  File: `api/src/test/java/.../adapters/in/DataQualityAdminApiTest.java`

- [x] 3.4 **GREEN** — `DataQualityAdminApi.java`: add `POST /approve-all` endpoint with required `@RequestParam double minScore` and optional `@RequestParam(required=false) String severity`; return `ResponseEntity<Map<String,Integer>>` with body `{approved: N}`. Validate `minScore` presence (400 if absent/non-numeric via Spring binding).  
  File: `api/src/main/java/.../adapters/in/DataQualityAdminApi.java`

- [x] 3.5 **RED** — `DataQualityUseCaseTest` / `DataQualityAdminApiTest`: add tests for `GET /api/admin/quality?minScore=X`:
  - `listIssues_minScoreFilter_excludesNullAndBelowThreshold`
  - `listIssues_invalidMinScore_returns400`
  - `listIssues_statusAutoApproved_isValidFilter`  
  File: `api/src/test/java/.../adapters/in/DataQualityAdminApiTest.java`

- [x] 3.6 **GREEN** — `DataQualityInputPort.java` + `DataQualityUseCase.java` + `DataQualityAdminApi.java`: extend `listIssues` to accept optional `minScore` parameter; pass through to repository; return 400 on invalid value.  
  Files: `DataQualityInputPort.java`, `DataQualityUseCase.java`, `DataQualityAdminApi.java`

---

## Phase 4 — Integration test coverage + FieldSeverity alignment verification

- [x] 4.1 **RED** — `DataQualityIntegrationTest`: add scenario `autoFill_endToEnd_nonSevereHighScore` — fires `DataQualityCheckEvent` with a mocked `TavilySearchPort` returning score=0.92 for a sala description; asserts DB row has `status=auto_approved` and `score=0.92`; asserts entity column is updated.  
  File: `api/src/test/java/.../DataQualityIntegrationTest.java`

- [x] 4.2 **RED** — `DataQualityIntegrationTest`: add scenario `reImport_doesNotOverwrite_autoApproved` — saves a row with `status=auto_approved`; runs `saveAll` with `status=missing`; asserts row still `auto_approved`.  
  File: `api/src/test/java/.../DataQualityIntegrationTest.java`

- [x] 4.3 **GREEN** — Fix any compilation failures surfaced by integration tests (missing wiring, missing mock config, etc.).

- [x] 4.4 Verify `FieldSeverity` usage is consistent: confirm `sala.address` and `artist.genre` are treated as SEVERE in `onDataQualityCheck` branch logic (inline predicate or dedicated helper — no separate class required unless shared). No new file if inline predicate suffices.

- [x] 4.5 Run full test suite: `./gradlew test` from `conciertosBack/`. All prior tests must still pass. Fix any regressions from signature changes to `DataQuality` record and `updateSuggestion`.

---

## Spec Coverage Traceability

| Spec Requirement | Tasks |
|------------------|-------|
| Score persistence (domain + schema + DTO + migration) | 1.1–1.10, 1.15–1.16 |
| auto_approved VALID_STATUSES | 1.12–1.13 |
| auto_approved guardNotTerminal | 1.12, 1.14 |
| auto_approved W-01 upsert preserve-guard | 1.15–1.16 |
| Two-gate score filtering + hybrid fill | 2.1–2.3 |
| applyResolution (shared write path) | 2.2–2.3 |
| Enrichable-field fix (ghost phone/website) | 2.4–2.5 |
| Config threshold | 2.1, 2.3, 2.6 |
| Batch approve endpoint | 3.1–3.4 |
| List minScore filter + auto_approved status filter | 3.5–3.6 |
| Integration / re-import guard | 4.1–4.2 |

---

## Parallelism Notes

- Tasks within a phase are **sequential** (each builds on the previous).
- Phases 1 → 2 → 3 are **strictly sequential** (later phases depend on earlier signatures).
- 4.1–4.2 can be written (RED) in parallel with Phase 3 GREEN work, since they only read DB state.
- 4.3–4.5 are gate tasks — run after all prior GREEN steps.
