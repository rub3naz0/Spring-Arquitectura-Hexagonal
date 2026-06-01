# Archive Report: graceful-sync

## Change
**Name**: graceful-sync
**Title**: Graceful Sync — Save All, Mark Incomplete
**Status**: ARCHIVED
**Date**: 2026-06-01

## Final Verdict

**PASS** — All tasks complete, all spec scenarios passing, W-01 (auto_found preservation) resolved via strict-TDD follow-up.

## Artifact Traceability (Engram topic keys)

| Artifact | Topic Key | Observation ID |
|----------|-----------|----------------|
| Proposal | sdd/graceful-sync/proposal | #174 |
| Specification | sdd/graceful-sync/spec | #175 |
| Design | sdd/graceful-sync/design | #176 |
| Tasks | sdd/graceful-sync/tasks | #177 |
| Apply Progress | sdd/graceful-sync/apply-progress | #178 |
| Verify Report | sdd/graceful-sync/verify-report | #180 |
| Archive Report | sdd/graceful-sync/archive-report | #181 |

## Build Evidence (Final)

```
./gradlew clean test
BUILD SUCCESSFUL in 8s
20 actionable tasks: 20 executed
Total tests : 366
Failures    : 0
Errors      : 0
```

## Source Files Changed

### Core Implementation
- `shared/src/main/java/com/rubenazo/buscaConciertos/domain/DataQuality.java` — Added severity field (9-arg record)
- `shared/src/main/java/com/rubenazo/buscaConciertos/domain/FieldSeverity.java` — NEW: Severity classification enum with static REGISTRY map
- `api/src/main/resources/schema.sql` — Added severity column + idx_quality_severity index
- `api/src/main/java/com/rubenazo/buscaConciertos/adapters/out/sqlite/DataQualitySqliteAdapter.java` — Reads/writes severity column; W-01 fix: auto_found added to all 5 CASE guards
- `api/src/main/java/com/rubenazo/buscaConciertos/application/SyncUseCase.java` — Added createPartialSala(), severity classification in buildQualityIssues()
- `api/src/main/java/com/rubenazo/buscaConciertos/adapters/out/sqlite/ConcertSqliteAdapter.java` — 4-condition eligibility filter via NOT EXISTS subqueries
- `api/src/main/java/com/rubenazo/buscaConciertos/adapters/out/sqlite/SalaConciertoSqliteAdapter.java` — NOT EXISTS severe filter
- `api/src/main/java/com/rubenazo/buscaConciertos/adapters/out/sqlite/ArtistSqliteAdapter.java` — NOT EXISTS severe filter

### Test Changes (12+ test files)
- `shared/src/test/java/.../domain/DataQualityTest.java` — Updated 8→9 arg constructors
- `shared/src/test/java/.../domain/FieldSeverityTest.java` — NEW: Full test coverage of severity classification
- `api/src/test/java/.../adapters/out/sqlite/DataQualitySqliteAdapterTest.java` — W-01: Added saveAll_doesNotOverwriteAutoFoundRow test
- `api/src/test/java/.../adapters/out/sqlite/ConcertSqliteAdapterTest.java` — Added 5 eligibility filtering tests
- `api/src/test/java/.../adapters/out/sqlite/SalaConciertoSqliteAdapterTest.java` — Added 4 eligibility tests
- `api/src/test/java/.../adapters/out/sqlite/ArtistSqliteAdapterTest.java` — Added 4 eligibility tests
- `api/src/test/java/.../adapters/out/sqlite/PartialSalaEligibilityIntegrationTest.java` — NEW: Full lifecycle integration test
- `api/src/test/java/.../application/SyncUseCaseTest.java` — Added 5 new tests for partial sala + severity classification
- Plus: DataQualityAdminApiTest, DataQualityIssueDtoTest, DataQualityUseCaseTest, DataQualityUseCaseApproveRejectTest, DataQualityIntegrationTest, EndpointIntegrationTest — all updated for 9-arg DataQuality

## Spec Compliance Summary

All 28 spec scenarios PASS:

### Schema & Domain
- severity + index columns created
- DataQuality record carries severity field
- FieldSeverity enum classifies all entity/field pairs correctly

### Persistence & Sync Logic
- Partial salas created on venue-detail scrape failure
- Severity classification applied to all detected missing severe fields
- Stub artists get severe quality row for genre
- ON CONFLICT upsert preserves auto_found/approved/rejected status (W-01 fix)

### Query-Time Eligibility Filtering
- Concerts excluded when own severe data_quality exists
- Concerts excluded when parent sala has severe data_quality
- Concerts excluded when no concert_artist link
- Concerts excluded when ALL linked artists have severe issues
- Concerts included when at least 1 artist is clean
- findModifiedAfter applies same eligibility rules
- Same filters applied to salas and artists endpoints

### Advanced
- Tavily field resolutions make records immediately visible (no cache/flag)
- Re-scrape idempotency: duplicate salas not created via ON CONFLICT upsert
- Record lifecycle: visible → add severe → excluded → remove severe → visible

## Spec Deltas Merged to Main Specs

**Main Spec Created**: `openspec/specs/graceful-sync/spec.md`

This is the first graceful-sync specification. All requirements from the change spec were merged (no conflicts, full copy since no prior main spec existed).

## Archive Folder Location

**OpenSpec Archive**: `/Users/rubenazo/Documents/wks/buscaConciertos/conciertosBack/openspec/changes/archive/2026-06-01-graceful-sync/`

**Contents**:
- explore.md ✅
- proposal.md ✅
- spec.md ✅
- design.md ✅
- tasks.md ✅
- verify-report.md ✅
- archive-report.md ✅

## Decisions & Rationale

| Decision | Rationale | Status |
|----------|-----------|--------|
| No sync_eligible column | Query-time NOT EXISTS is source of truth; column would be redundant | CONFIRMED |
| Severity in code enum + REGISTRY | Type-safe, testable, stable field lists (4 entities); deployment acceptable | CONFIRMED |
| Venue dedup via SlugUtils.venueId | Existing PK formula; ON CONFLICT naturally handles re-scraping | CONFIRMED |
| NOT EXISTS subqueries, no views | Readable, composable, performant at ~2K concerts; index on (entity_type, severity, entity_id) | CONFIRMED |
| buildQualityIssues() evolves for severity | Single method, single transaction boundary, clean responsibility | CONFIRMED |

## Risk Resolution

| Risk | Likelihood | Mitigation | Status |
|------|------------|-----------|--------|
| NOT EXISTS subqueries degrade performance | Low | Index idx_quality_severity; SQLite handles well at current scale | MITIGATED |
| Duplicate partial salas | Med | ON CONFLICT(id) DO UPDATE + venueId derivation formula | CONFIRMED SAFE |
| chivato-tavily schema conflict | Low | Both add columns to same table; coordinated via schema.sql | NO CONFLICT |

## Rollback Plan (Preserved)

If rollback needed:
1. Revert schema.sql to remove severity + idx_quality_severity
2. Revert SyncUseCase to previous drop-on-failure behavior
3. Revert adapter queries to remove NOT EXISTS clauses
4. Drop data_quality rows with non-null severity
5. File-based SQLite backup provides instant rollback

## Next Steps

The graceful-sync change is fully archived and closed. No follow-up work needed in this change.

Future related work:
- `chivato-tavily`: Implement Tavily enrichment + add retry scheduling columns
- `data-quality-admin`: Expose `/api/admin/data-quality` endpoint (nice-to-have)

## Session Summary

**What**: Graceful-sync SDD change successfully archived with all artifacts persisted to hybrid store (Engram + OpenSpec filesystem).

**Why**: Change completed verification as PASS (all 28 tasks done, 366 tests passing, W-01 resolved). Archive closes the SDD cycle and marks change as production-ready.

**Where**: Engram (topic_key sdd/graceful-sync/archive-report, obs #181) + filesystem (openspec/changes/archive/2026-06-01-graceful-sync/, openspec/specs/graceful-sync/spec.md).

**Learned**: W-01 fix (auto_found preservation) demonstrates the power of strict TDD — test failure caught what code review might miss. Upsert semantics with multiple status branches require comprehensive guard coverage. Spec delta merge is trivial when no prior main spec exists (copy entire file).
