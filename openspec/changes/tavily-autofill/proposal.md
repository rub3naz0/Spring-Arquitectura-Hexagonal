# Proposal: Tavily Hybrid Autofill by Severity

## Intent

Tavily currently never fills missing fields. `DataQualityUseCase.onDataQualityCheck` only records a `auto_found` suggestion; the value reaches the entity only when a human calls `approve(id)`, one row at a time. The sole approver cannot scale this. Additionally, the Tavily `score` is discarded (never persisted), and `SALA_ENRICHABLE_FIELDS` references ghost columns (`phone`, `website`) that do not exist on `salas_concierto`. We want trustworthy, high-confidence, low-harm fields filled automatically while keeping high-harm fields under manual control.

## Scope

### In Scope
- Persist Tavily `score` on `data_quality`: add `score REAL` column (schema.sql + idempotent `SqliteSchemaMigrations.ensureScoreColumn`), add `score` to the `DataQuality` record, carry it through `updateSuggestion` and the DTO.
- Hybrid fill in `onDataQualityCheck`: split on `FieldSeverity.of(entityType, field)` + score. `non_severe && score >= auto-fill-threshold` → auto-fill via the existing `approve` write path (`updateField` + `syncMetadataWritePort.updateLastModified`, bump `updated_at`/last_modified); else record `auto_found` carrying the score.
- Batch approval endpoint `POST /api/admin/quality/approve-all?minScore=X[&severity=severe]`; keep per-row approve/reject. List endpoint exposes `score`, sortable/filterable by it.
- Ground enrichable fields in REAL columns: sala → {address (severe), description (non), image_url (non)}; artist → {genre (severe), website (non), description (non), image_url (non)}. Concerts never enriched.
- Config `app.tavily.auto-fill-threshold` (default 0.8). `SCORE_THRESHOLD` (0.7) remains the floor to even consider a result.

### Out of Scope
- Admin web UI / frontend (approval stays API/curl; a screen is future work).
- Auto-filling severe fields (kept manual; promotable later once Tavily proves accurate).
- Scraper `ArtistEnrichmentUseCase` (separate enrichment path, untouched).

## Capabilities

> Research `openspec/specs/` before specs phase. No existing specs directory present yet.

### New Capabilities
- None

### Modified Capabilities
- `data-quality-enrichment`: requirements change — Tavily now auto-fills non_severe high-confidence fields and persists score; severe fields stay manual via batch approval. (If no spec file exists yet, spec phase authors it fresh.)

## Approach

Two confidence gates already exist conceptually; formalize them. The `SCORE_THRESHOLD` (0.7) floor decides whether a Tavily result is worth recording at all. A new `auto-fill-threshold` (0.8) plus `FieldSeverity` decides whether a recorded result is written automatically. Auto-fill REUSES the proven `approve` write path (entity `updateField` + sync-meta bump) so devices re-sync on next pull — no duplicated write logic. The score flows from `TavilyResult.score()` into `updateSuggestion`, persisted on the row so batch approval and listing can filter by confidence.

## Affected Areas

| Area | Impact | Description |
|------|--------|-------------|
| `shared/.../domain/DataQuality.java` | Modified | Add `Double score` field (record grows 9→10) |
| `api/.../resources/schema.sql` | Modified | Add `score REAL` to `data_quality` |
| `api/.../sqlite/SqliteSchemaMigrations.java` | Modified | Add `ensureScoreColumn` (idempotent ALTER) |
| `api/.../application/DataQualityUseCase.java` | Modified | Hybrid fill split; fix enrichable sets; new threshold config; batch approve |
| `api/.../ports/out/DataQualityWritePort.java` + adapter | Modified | `updateSuggestion` carries score; map score in reads |
| `api/.../adapters/in/DataQualityAdminApi.java` + DTO | Modified | `approve-all` endpoint; expose/filter score |

## Risks

| Risk | Likelihood | Mitigation |
|------|------------|------------|
| Auto-filled wrong non_severe value silently propagates to devices | Med | Conservative 0.8 threshold; only low-harm fields; reject/re-enrich path stays |
| `score` column migration breaks pre-existing DBs | Low | Idempotent guarded ALTER mirroring `ensureSeverityColumn` |
| W-01 upsert preserve-guards conflict with new auto-filled status | Med | Flag for design phase (status modeling decision) |

## Rollback Plan

Revert the use-case split and config; auto-fill is additive — removing the threshold branch restores pure `auto_found` recording. The `score` column is nullable/additive and harmless if left in place. No data migration to undo (column add is forward-only and idempotent).

## Dependencies

- None external. Relies on existing `TavilyResult.score()`, `FieldSeverity`, and the `approve` write path.

## Open Design Decisions (for design phase — do NOT resolve here)

- Distinct status for auto-filled rows (e.g. `auto_approved`) vs reusing `approved`, and impact on `VALID_STATUSES` and the W-01 upsert preserve-guards in `DataQualitySqliteAdapter`.
- Idempotency/migration approach for the new `score` column on pre-existing DBs (mirror `SqliteSchemaMigrations`).

## Success Criteria

- [ ] A non_severe field with Tavily score ≥ 0.8 is written to the entity automatically, with `updated_at` and `sync_meta` last_modified bumped, no human action.
- [ ] A severe field is never auto-filled; it is recorded `auto_found` with its score.
- [ ] `score` is persisted on `data_quality` and visible in the list/DTO.
- [ ] `POST /api/admin/quality/approve-all?minScore=X` approves all matching `auto_found` rows in one call.
- [ ] Enrichable field sets reference only real columns; no ghost-field reads.
- [ ] `./gradlew test` passes.
