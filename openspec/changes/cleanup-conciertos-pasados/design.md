# Design: Cleanup Conciertos Pasados

## Technical Approach

Extend `ConcertWritePort` with `int deleteBeforeDate(LocalDate cutoff)`. The adapter executes three ordered DELETEs within the existing `@Transactional` of `ImportUseCase.importStagingData()`. Cleanup runs BEFORE the `hasData()` check so past concerts are purged even when no staging data exists. The deleted count is logged at INFO level; `ImportResult` is NOT modified.

## Architecture Decisions

| Decision | Choice | Rejected | Rationale |
|----------|--------|----------|-----------|
| Port placement | Extend `ConcertWritePort` | New `CleanupPort` | Follows existing pattern: write operations on concerts live in `ConcertWritePort`. A dedicated port adds a new interface + injection for a single method. |
| Delete strategy | Three explicit DELETEs with subquery | ON DELETE CASCADE DDL | No schema migration needed. Explicit deletes are visible, auditable, and match the existing `upsert()` pattern in `ConcertSqliteAdapter`. |
| Execution point | Before `hasData()` check | After imports / separate method | Cleanup must run even when no staging data exists. Placing it first avoids inserting then re-evaluating. |
| ImportResult change | No change — log only | Add `pastConcertsDeleted` field | Avoids touching all existing tests that construct ImportResult. Operator checks logs, not curl response. |
| Transaction scope | Reuse existing `@Transactional` on `importStagingData()` | Separate transaction | Cleanup + import should be atomic. The method is already transactional. |

## Data Flow

```
importStagingData()
  |
  +-- concertWriter.deleteBeforeDate(LocalDate.now(clock))
  |     |
  |     +-- DELETE concert_artists WHERE concert_id IN (past)
  |     +-- DELETE data_quality WHERE entity_type='concert' AND entity_id IN (past)
  |     +-- DELETE concerts WHERE date < cutoff
  |     +-- return count
  |
  +-- if (!stagingData.hasData()) return early
  |
  +-- upsert salas -> artists -> concerts -> markDeleted -> syncMeta -> quality
  |
  +-- return ImportResult(...)  // unchanged shape
```

## File Changes

| File | Action | Description |
|------|--------|-------------|
| `api/.../ports/out/ConcertWritePort.java` | Modify | Add `int deleteBeforeDate(LocalDate cutoff)` |
| `api/.../adapters/out/sqlite/ConcertSqliteAdapter.java` | Modify | Implement three-table DELETE with subquery |
| `api/.../application/ImportUseCase.java` | Modify | Call cleanup before `hasData()`, wire count into result |
| `api/.../application/ImportResult.java` | No change | Shape unchanged; deleted count logged only |
| `api/src/test/.../application/ImportUseCaseTest.java` | Modify | Test cleanup invocation with correct date, test no-staging-data still cleans |
| `api/src/test/.../adapters/out/sqlite/ConcertSqliteAdapterTest.java` | Modify | Integration tests for cascading DELETE correctness |

## Interfaces / Contracts

```java
// ConcertWritePort.java — new method
int deleteBeforeDate(LocalDate cutoff);
```

```java
// ImportResult.java — NO CHANGE (deleted count logged, not returned)
```

```java
// ConcertSqliteAdapter — implementation sketch
@Override
public int deleteBeforeDate(LocalDate cutoff) {
    String cutoffStr = cutoff.toString();
    // 1. concert_artists
    jdbcTemplate.update("""
        DELETE FROM concert_artists
        WHERE concert_id IN (SELECT id FROM concerts WHERE date < ?)
        """, cutoffStr);
    // 2. data_quality
    jdbcTemplate.update("""
        DELETE FROM data_quality
        WHERE entity_type = 'concert'
          AND entity_id IN (SELECT id FROM concerts WHERE date < ?)
        """, cutoffStr);
    // 3. concerts — return affected count
    return jdbcTemplate.update(
        "DELETE FROM concerts WHERE date < ?", cutoffStr);
}
```

## Testing Strategy

| Layer | What to Test | Approach |
|-------|-------------|----------|
| Unit | `ImportUseCase` calls `deleteBeforeDate(today)` before `hasData()` | Mockito: verify call order with `InOrder`, verify correct `LocalDate` arg |
| Unit | Deleted count is logged, not in ImportResult | Mock `deleteBeforeDate` to return N, verify log output or just verify call |
| Unit | Cleanup runs even when `hasData()` returns false | Mock `hasData() = false`, verify `deleteBeforeDate` still called |
| Integration | Three-table cascade in `ConcertSqliteAdapter` | In-memory SQLite: insert past concert + concert_artists + data_quality rows, call `deleteBeforeDate`, assert all three tables clean |
| Integration | Future concerts untouched | Insert mix of past/future, assert only past deleted |
| Integration | No rows to delete returns 0 | Call on empty DB, assert returns 0 |

## Migration / Rollout

No migration required. No DDL changes. The `data_quality` table already exists with `entity_type`/`entity_id` columns. Rollback is a three-file revert with no schema undo.

## Open Questions

None. All technical decisions are resolved from codebase analysis.
