# Design: Tavily Hybrid Autofill by Severity

## Technical Approach

Two-gate hybrid fill inside the existing `@Async` event flow. `SCORE_THRESHOLD` (0.7) stays as the floor that decides whether a Tavily result is recorded at all. A new `app.tavily.auto-fill-threshold` (default 0.8) plus `FieldSeverity.of(entityType, field)` decides whether a recorded non_severe result is written straight to the entity. Auto-filled rows get terminal status `auto_approved` (FIXED decision) and carry the Tavily `score`, now persisted on `data_quality`. Severe fields and sub-0.8 non_severe results keep recording `auto_found` (+score) for batch human approval via a new `approve-all` endpoint. The auto-fill write reuses the exact `approve()` write path, extracted into a shared `applyResolution(...)` helper so both branches stay DRY.

## Architecture Decisions

| Decision | Choice | Alternative rejected | Rationale |
|---|---|---|---|
| Auto-fill status | `auto_approved` (distinct, terminal) | reuse `approved` | Keeps audit trail (human vs machine), lets W-01 preserve-guard and `guardNotTerminal` treat it uniformly without conflating provenance |
| DRY write path | Extract `applyResolution(entityType, entityId, field, value, now)` | duplicate updateField+sync bump in both branches | Single proven path; `approve()` and auto-fill call it identically |
| Batch approval query | New scored adapter query `findByStatusAndScore(status, minScore[, severity])` | `findByStatus("auto_found")` + in-memory filter | Score is now a persisted column; `WHERE score >= ?` is cleaner, indexable, avoids loading rejected rows |
| Score column rollout | `score REAL` in schema.sql CREATE TABLE + idempotent `ensureScoreColumn` ALTER | schema.sql only | Mirrors `ensureSeverityColumn`; pre-existing DBs (CREATE TABLE IF NOT EXISTS is a no-op) need the guarded ALTER |
| Threshold config | `@Value("${app.tavily.auto-fill-threshold:0.8}")` | hardcode | Matches existing `max-calls-per-import` injection pattern; tunable without redeploy logic change |

## Data Flow (post-sync)

    DataQualityCheckEvent
        │ @Async @EventListener
        ▼
    onDataQualityCheck ── findByStatus("missing") ── filter enrichable ── Tavily.search
        │
        ▼ best result, score >= 0.7 (SCORE_THRESHOLD floor)
        │
        ├─ NON_SEVERE && score >= autoFillThreshold (0.8)
        │     └─► applyResolution(type,id,field,value,now)   ← shared with approve()
        │            updateField + syncMeta.updateLastModified
        │         updateSuggestion(id,"auto_approved",value,url,score,now)
        │
        └─ else (severe, or score 0.7..0.8)
              └─► updateSuggestion(id,"auto_found",value,url,score,now)

    POST /api/admin/quality/approve-all?minScore&severity
        └─► approveAll → findByStatusAndScore("auto_found",min,sev) ── applyResolution each ── count

## File Changes

| File | Action | Description |
|---|---|---|
| `shared/.../domain/DataQuality.java` | Modify | Add `Double score` (9→10 fields, nullable) |
| `api/.../resources/schema.sql` | Modify | Add `score REAL` to `data_quality` CREATE TABLE |
| `api/.../sqlite/SqliteSchemaMigrations.java` | Modify | Add idempotent `ensureScoreColumn(Connection)` (PRAGMA guard + ALTER ADD COLUMN score REAL) |
| `api/.../sqlite/SqliteConfig.java` | Modify | Call `ensureScoreColumn` in migration populator alongside `ensureSeverityColumn` |
| `api/.../ports/out/DataQualityWritePort.java` | Modify | `updateSuggestion(... , Double score, Instant)` new signature |
| `api/.../ports/out/DataQualityRepositoryPort.java` | Modify | Add `findByStatusAndScore(String status, double minScore, String severityOrNull)` |
| `api/.../sqlite/DataQualitySqliteAdapter.java` | Modify | ROW_MAPPER reads `score`; updateSuggestion SET score; add scored query; **W-01 preserve-guard adds `'auto_approved'` to every IN(...) status list** |
| `api/.../application/DataQualityUseCase.java` | Modify | VALID_STATUSES += `auto_approved`; fix enrichable sets; `@Value` threshold; hybrid branch; extract `applyResolution`; `guardNotTerminal` rejects `auto_approved`; implement `approveAll` |
| `api/.../ports/in/DataQualityInputPort.java` | Modify | Add `int approveAll(double minScore, String severityFilter)` |
| `api/.../adapters/in/DataQualityAdminApi.java` | Modify | `POST /approve-all` → returns `{approved: count}` |
| `api/.../adapters/in/dto/DataQualityIssueDto.java` | Modify | Add `Double score` field + map in `from` |

## Interfaces / Contracts

```java
// DataQualityWritePort
void updateSuggestion(Long id, String status, String suggested, String source, Double score, Instant updatedAt);

// DataQualityRepositoryPort — severityFilter null = no filter
List<DataQuality> findByStatusAndScore(String status, double minScore, String severityFilter);

// DataQualityInputPort — severityFilter null/blank = all
int approveAll(double minScore, String severityFilter);
```

```java
// DataQualityUseCase — shared resolution (DRY)
private void applyResolution(String entityType, String entityId, String field, String value, Instant now) {
    if ("artist".equals(entityType)) { artistWritePort.updateField(entityId, field, value, now); syncMetadataWritePort.updateLastModified(RESOURCE_ARTISTS, now); }
    else if ("sala".equals(entityType)) { salaConciertoWritePort.updateField(entityId, field, value, now); syncMetadataWritePort.updateLastModified(RESOURCE_SALAS, now); }
}
```

W-01 preserve-guard: every `IN ('auto_found','approved','rejected')` in `saveAll` becomes `IN ('auto_found','approved','rejected','auto_approved')` so re-sync never resets an auto-filled row to `missing`.

Enrichable sets corrected to real, writable columns (verified against `ALLOWED_FIELDS`):
`SALA_ENRICHABLE_FIELDS = {address, description, image_url}` (drops ghost `phone`,`website`);
`ARTIST_ENRICHABLE_FIELDS = {genre, website, description, image_url}`.

## Testing Strategy (Strict TDD — `./gradlew test` from `conciertosBack/`)

| Layer | Unit | Approach |
|---|---|---|
| Use case | hybrid branch: non_severe+0.8→auto_approved & entity written; severe→auto_found; 0.7–0.8 non_severe→auto_found | mock ports, fixed `Clock`, stub Tavily score |
| Use case | `approveAll` count + applyResolution invoked per row | mock repo returns scored rows |
| Use case | `guardNotTerminal` rejects `auto_approved`; VALID_STATUSES accepts it | direct unit |
| Adapter | ROW_MAPPER reads score; updateSuggestion persists score; scored query `WHERE score>=?` | JdbcTemplate against in-memory/file SQLite |
| Adapter | W-01 preserve keeps `auto_approved` on re-sync `missing` upsert | saveAll round-trip |
| Migration | `ensureScoreColumn` idempotent on legacy table (no score col) | PRAGMA assertion after run |

Independently testable units: `applyResolution` (via approve + auto-fill), `approveAll`, the branch predicate, `ensureScoreColumn`, ROW_MAPPER/score persistence, and the W-01 guard — each isolatable behind mocks or a throwaway SQLite file.

## Migration / Rollout

Forward-only, additive. `score` nullable; legacy rows read `NULL`. Idempotent guarded `ALTER` mirrors `ensureSeverityColumn`. No data backfill. Rollback = remove the threshold branch (restores pure `auto_found`); leftover nullable `score` column is harmless.

## Open Questions

- None blocking. `approve-all` returns count only; richer per-row report deferred (out of scope).
