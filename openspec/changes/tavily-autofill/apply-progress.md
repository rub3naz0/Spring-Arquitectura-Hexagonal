# Apply Progress: tavily-autofill

**Status**: done
**Mode**: Strict TDD
**Delivery**: single-pr with size:exception (~857 lines changed)
**Branch**: feat/tavily-autofill
**Commit**: b472bda
**Test Result**: BUILD SUCCESSFUL — 408 tests (baseline: 369, +39 new)

## All Tasks Completed

### Phase 1 — Foundation
- [x] 1.1 SqliteSchemaMigrationsTest: ensureScoreColumn idempotent tests (3 tests)
- [x] 1.2 SqliteSchemaMigrations.java: ensureScoreColumn (PRAGMA guard + ALTER ADD COLUMN)
- [x] 1.3 SqliteConfig.java: call ensureScoreColumn alongside ensureSeverityColumn
- [x] 1.4 schema.sql: score REAL added to data_quality CREATE TABLE
- [x] 1.5 DataQualityTest: shouldCarryNonNullScore + shouldCarryNullScore
- [x] 1.6 DataQuality.java: Double score field added (position 9); ALL 60+ call sites fixed atomically
- [x] 1.7 DataQualityIssueDtoTest: score mapping tests (null and non-null cases)
- [x] 1.8 DataQualityIssueDto.java: Double score field + from() mapping
- [x] 1.9 DataQualityWritePort.java: updateSuggestion(..., Double score, Instant updatedAt)
- [x] 1.10 DataQualityRepositoryPort.java: findByStatusAndScore(status, minScore, severityFilter)
- [x] 1.11 DataQualityInputPort.java: approveAll + listIssues(status, Double minScore) overload
- [x] 1.12 DataQualityUseCaseApproveRejectTest: guardNotTerminal_rejectsAutoApproved_with409, reject_throws409WhenAutoApproved, listIssues_acceptsAutoApprovedStatus, listIssues_nullStatus_callsFindByStatusFiveTimes
- [x] 1.13 DataQualityUseCase.java: "auto_approved" in VALID_STATUSES
- [x] 1.14 DataQualityUseCase.java: guardNotTerminal extended to reject auto_approved with 409
- [x] 1.15 DataQualitySqliteAdapterTest: saveAll_preservesAutoApprovedOnReImport, rowMapper_readsScore_nonNull/null, updateSuggestion_persistsScore
- [x] 1.16 DataQualitySqliteAdapter.java: ROW_MAPPER null-safe score; updateSuggestion SET score=?; W-01 IN lists += 'auto_approved'; findByStatusAndScore query
- [x] 1.17 DataQualityUseCase.java: all updateSuggestion call sites updated to 6-arg signature

### Phase 2 — Hybrid fill logic + applyResolution + enrichable-field fix + config
- [x] 2.1 DataQualityUseCaseTest: hybrid branch behavior tests (5 tests)
- [x] 2.2 DataQualityUseCaseTest: autoFill_usesApplyResolutionWritePath
- [x] 2.3 DataQualityUseCase.java: @Value autoFillThreshold(0.8), isSevereField predicate, applyResolution private method, two-gate onDataQualityCheck
- [x] 2.4 DataQualityUseCaseTest: ghost field tests (phone, sala-website, concert)
- [x] 2.5 DataQualityUseCase.java: SALA_ENRICHABLE_FIELDS = {address, description, image_url}
- [x] 2.6 application.properties: app.tavily.auto-fill-threshold=0.8

### Phase 3 — Batch approve endpoint + list score filter
- [x] 3.1 DataQualityUseCaseApproveRejectTest: approveAll tests (4 tests)
- [x] 3.2 DataQualityUseCase.java: approveAll = findByStatusAndScore + applyResolution per row + updateStatus
- [x] 3.3 DataQualityAdminApiTest: approveAll_returns200WithCount, _withSeverityFilter_delegates, _noMatchingRows_returns0
- [x] 3.4 DataQualityAdminApi.java: POST /approve-all endpoint (required minScore, optional severity)
- [x] 3.5 DataQualityAdminApiTest: listIssues_withMinScore_delegates
- [x] 3.6 DataQualityInputPort + UseCase + Api: listIssues(status, Double minScore) fully threaded

### Phase 4 — Integration + verification
- [x] 4.1 DataQualityIntegrationTest: approve_returns409WhenAutoApproved, listIssues_statusAutoApproved_isValidFilter, approveAll_returns200WithCount, listIssues_minScoreFilter_excludesNullAndBelowThreshold
- [x] 4.2 DataQualityIntegrationTest: reImport_doesNotOverwrite_autoApproved
- [x] 4.3 No compilation failures (all wiring correct)
- [x] 4.4 FieldSeverity alignment: sala.address=SEVERE, artist.genre=SEVERE via inline isSevereField predicate
- [x] 4.5 Full suite: 408 tests, BUILD SUCCESSFUL

## Files Changed

| File | Action |
|------|--------|
| shared/.../domain/DataQuality.java | Added Double score (10th field) |
| api/.../resources/schema.sql | Added score REAL column |
| api/.../resources/application.properties | Added auto-fill-threshold=0.8 |
| api/.../sqlite/SqliteSchemaMigrations.java | Added ensureScoreColumn |
| api/.../sqlite/SqliteConfig.java | Call ensureScoreColumn |
| api/.../sqlite/DataQualitySqliteAdapter.java | Full update: ROW_MAPPER, updateSuggestion, saveAll W-01, findByStatusAndScore |
| api/.../ports/out/DataQualityWritePort.java | updateSuggestion + Double score |
| api/.../ports/out/DataQualityRepositoryPort.java | findByStatusAndScore added |
| api/.../ports/in/DataQualityInputPort.java | approveAll + listIssues overload |
| api/.../application/DataQualityUseCase.java | Full rewrite: auto_approved, enrichable fields, threshold, applyResolution, hybrid, approveAll, listIssues filter |
| api/.../application/SyncUseCase.java | 10-arg DataQuality constructor |
| api/.../adapters/in/dto/DataQualityIssueDto.java | Double score + mapping |
| api/.../adapters/in/DataQualityAdminApi.java | listIssues minScore, POST /approve-all |
| shared/.../domain/DataQualityTest.java | 10-arg constructors + score tests |
| api/.../DataQualityIntegrationTest.java | 10-arg constructors + integration tests |
| api/.../adapters/in/DataQualityAdminApiTest.java | 10-arg constructors + approveAll tests |
| api/.../adapters/in/dto/DataQualityIssueDtoTest.java | 10-arg constructors + score tests |
| api/.../adapters/out/sqlite/DataQualitySqliteAdapterTest.java | 10-arg constructors + score/W-01 tests |
| api/.../adapters/out/sqlite/PartialSalaEligibilityIntegrationTest.java | 10-arg constructor fix |
| api/.../adapters/out/sqlite/SqliteSchemaMigrationsTest.java | ensureScoreColumn tests |
| api/.../application/DataQualityUseCaseApproveRejectTest.java | 10-arg constructors + auto_approved + approveAll tests |
| api/.../application/DataQualityUseCaseTest.java | 10-arg constructors + hybrid branch + ghost field tests |

## Deviations from Design

None — implementation matches design exactly.
The 3 planned work-unit commits were collapsed to 1 commit because the DataQuality record change required ALL call sites to be updated atomically to keep the build green at every step.

---

## Verify Warning Fixes (W-1, W-2)

**Commit**: 412339b
**Test Result**: BUILD SUCCESSFUL — 409 tests (408 → 409, +1 new integration test)

### W-1: Missing integration test — approveAll_missingMinScore_returns400

Added `approveAll_missingMinScore_returns400` to `DataQualityIntegrationTest`.
The test omits `minScore` and expects HTTP 400. The behavior was already correct at
the framework level (Spring `MissingServletRequestParameterException`), but the catch-all
`@ExceptionHandler(Exception.class)` in `GlobalExceptionHandler` was swallowing it as 500.

**Root cause of 500**: `GlobalExceptionHandler` lacked an explicit handler for
`MissingServletRequestParameterException`. Fixed by adding a dedicated
`@ExceptionHandler(MissingServletRequestParameterException.class)` that returns 400.

Note: this test does NOT follow RED → GREEN (the behavior was already correct in
production semantics once the handler was fixed). It is a coverage-gap fill that
also revealed and fixed a real 500-vs-400 regression.

### W-2: Phantom `manual` status removed from spec

Removed `manual` from the valid-status catalogue in:
- `openspec/changes/tavily-autofill/spec.md` (file edit)
- engram observation #185 (mem_update)

Valid statuses are now: `missing`, `auto_found`, `approved`, `auto_approved`, `rejected`.
No code change needed — `manual` was never in `VALID_STATUSES`.

### Files Changed (verify fixes)

| File | Action |
|------|--------|
| `api/.../adapters/in/GlobalExceptionHandler.java` | Added `MissingServletRequestParameterException` handler → 400 |
| `api/.../DataQualityIntegrationTest.java` | Added `approveAll_missingMinScore_returns400` test |
| `openspec/changes/tavily-autofill/spec.md` | Removed `manual` from valid-status catalogue |
