# Proposal: Cleanup Conciertos Pasados

## Intent

Concerts with `date < today` accumulate in SQLite indefinitely. The API adapter already filters them out (`WHERE date >= today`), so they are invisible to clients but waste storage and slow queries over time. A hard DELETE of past concerts at import start keeps the DB lean without adding scheduler infrastructure.

## Scope

### In Scope
- Add `deleteBeforeDate(LocalDate)` method to `ConcertWritePort`
- Implement hard DELETE in `ConcertSqliteAdapter` (concerts + concert_artists + related data_quality entries)
- Call cleanup at the start of `ImportUseCase.importStagingData()`, before processing staging data
- Unit and integration tests for the new cleanup path
- Log the count of deleted past concerts

### Out of Scope
- Frontend (Room) cleanup of past concerts (separate repo, separate change)
- Scheduled/cron-based cleanup (cleanup runs only on import trigger)
- Cancelled future concert detection
- Removing `deleted_ids` from the API contract (field stays, returns empty)
- Schema migration (no DDL changes needed; `ON DELETE CASCADE` considered but deferred -- explicit delete is safer and more visible)

## Capabilities

### New Capabilities
- `past-concert-cleanup`: Hard DELETE of concerts where `date < today`, triggered at import start, including orphan cleanup in `concert_artists` and `data_quality`.

### Modified Capabilities
- None (import behavior changes internally but the `ImportInputPort` contract and `ImportResult` shape stay the same)

## Approach

1. Add `int deleteBeforeDate(LocalDate cutoff)` to `ConcertWritePort` output port
2. Implement in `ConcertSqliteAdapter`: DELETE from `concert_artists` WHERE concert_id IN (past concerts), DELETE from `data_quality` WHERE entity_type='concert' AND entity_id IN (past concerts), then DELETE from `concerts` WHERE date < cutoff
3. In `ImportUseCase.importStagingData()`, call `concertWriter.deleteBeforeDate(LocalDate.now(clock))` as the FIRST operation (before `hasData()` check, so cleanup runs even if there's no new staging data)
4. Log count at INFO level; return continues with existing flow unchanged

Rationale: placing cleanup before import avoids inserting then immediately re-evaluating. Using the existing `Clock` injection keeps it testable. Explicit multi-table delete (not CASCADE) keeps the operation visible and auditable.

## Affected Areas

| Area | Impact | Description |
|------|--------|-------------|
| `api/.../application/ports/out/ConcertWritePort.java` | Modified | New `deleteBeforeDate` method |
| `api/.../adapters/out/sqlite/ConcertSqliteAdapter.java` | Modified | Implement hard DELETE across 3 tables |
| `api/.../application/ImportUseCase.java` | Modified | Call cleanup at import start |
| `api/src/test/.../application/ImportUseCaseTest.java` | Modified | Test cleanup invocation |
| `api/src/test/...` (new adapter test) | New | Integration test for DELETE correctness |

## Risks

| Risk | Likelihood | Mitigation |
|------|------------|------------|
| FK violation if concert_artists not cleaned first | Low | Explicit delete order: concert_artists -> data_quality -> concerts |
| Data loss if clock is wrong | Low | Clock is injected + tested; DELETE uses strict `< today` (not `<=`) |
| Slow delete on large datasets | Low | `idx_concerts_date` index exists; single-statement DELETE with subquery |

## Rollback Plan

Revert the three modified files to their previous state. No schema migration to undo. Data already deleted is unrecoverable but was invisible to clients anyway (filtered by `date >= today`). If needed, re-import from scraper staging files to repopulate.

## Dependencies

- None. All affected code is within the `api` module. No external service or schema migration required.

## Success Criteria

- [ ] Past concerts (`date < today`) are hard-deleted from `concerts`, `concert_artists`, and `data_quality` on every import run
- [ ] Cleanup runs even when no staging data is available
- [ ] Existing import flow (upsert salas/artists/concerts, sync_meta, data quality) remains unchanged
- [ ] Unit test verifies `deleteBeforeDate` is called with correct date
- [ ] Integration test verifies cascading delete across all three tables
- [ ] `./gradlew build` passes with no regressions
