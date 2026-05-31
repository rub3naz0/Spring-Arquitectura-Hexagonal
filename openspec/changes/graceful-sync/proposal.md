# Proposal: Graceful Sync — Save All, Mark Incomplete

## Intent

SyncUseCase drops concerts when venue detail scraping fails. A single June 2026 run produced 95 discrepancies and 0 new concerts persisted. This change eliminates data loss by saving partial records and tracking missing fields via `data_quality`, deferring enrichment to a future Tavily integration.

## Scope

### In Scope
- Schema migration: add `severity` TEXT and `sync_eligible` INTEGER columns to `data_quality`
- Refactor SyncUseCase to persist partial salas (name + province/city from listing) instead of dropping concerts
- Insert `data_quality` rows with severity classification for every detected missing severe field
- Modify sync API adapter queries (salas, artists, concerts) to exclude records with severe-missing fields via NOT EXISTS subqueries
- Ensure existing artist stub behavior also creates data_quality rows for missing genre

### Out of Scope
- Tavily enrichment (separate `chivato-tavily` change)
- Admin API endpoint for data_quality (nice-to-have, future)
- `retry_count` / `last_attempted` columns (Tavily scheduling concern)
- Front-end (KMP) changes (none needed)
- Scraper module changes (already returns partial data)

## Capabilities

### New Capabilities
- `graceful-sync`: Partial-record persistence with severity-based sync eligibility filtering

### Modified Capabilities
- None (existing `data-quality-detection` from `chivato-tavily` is not yet implemented; we bootstrap the severity/eligibility columns here)

## Approach

1. **Schema**: Add `severity` and `sync_eligible` columns to existing `data_quality` table via schema.sql migration
2. **Domain**: Add severity enum and sync-eligibility concept to DataQuality domain record
3. **SyncUseCase refactor**: Replace venue-resolution-or-drop with create-partial-sala-and-mark pattern. On detail scrape failure: persist sala with listing fields, insert severe data_quality rows for lat/lng/address
4. **Artist enrichment**: On failure, persist stub (existing) + insert data_quality row for genre as severe
5. **Query-time filtering**: Modify SQLite adapters for concerts/salas/artists endpoints to add NOT EXISTS subqueries against data_quality severe rows
6. **Cascade rule**: Concert excluded if own severe fields OR parent sala has severe fields OR all linked artists have severe fields

## Affected Areas

| Area | Impact | Description |
|------|--------|-------------|
| `api/src/main/resources/schema.sql` | Modified | Add severity + sync_eligible columns |
| `api/.../application/SyncUseCase.java` | Modified | Remove drop logic, add partial-persist + data_quality writes |
| `api/.../domain/DataQuality.java` | Modified | Add severity field to domain record |
| `api/.../adapters/out/sqlite/*SqliteAdapter.java` | Modified | Add NOT EXISTS eligibility subqueries |
| `api/.../application/ports/out/DataQualityPort.java` | New/Modified | Port for bulk-insert of quality rows |

## Risks

| Risk | Likelihood | Mitigation |
|------|------------|------------|
| NOT EXISTS subqueries degrade query performance | Low | SQLite handles well at current scale (~2K concerts); add index on data_quality(entity_type, entity_id, severity) |
| Partial salas with duplicate name+province create duplicates | Med | Use existing venue-matching logic (name + province) before creating new sala |
| `chivato-tavily` change conflicts with schema additions | Low | Both add columns to same table; coordinate via shared schema.sql |

## Rollback Plan

1. Revert schema.sql to remove `severity` and `sync_eligible` columns
2. Revert SyncUseCase to previous drop-on-failure behavior
3. Revert adapter queries to remove NOT EXISTS clauses
4. Drop any data_quality rows with non-null severity (cleanup)
5. Database is file-based SQLite — full backup before migration provides instant rollback

## Dependencies

- Existing `data_quality` table must be present (already in schema.sql)
- No external service dependencies (Tavily is out of scope)

## Success Criteria

- [ ] Sync run persists concerts even when venue detail scrape fails (0 concerts dropped due to venue resolution)
- [ ] Partial salas created with available listing fields (name, province, city)
- [ ] data_quality rows inserted for every missing severe field with correct severity
- [ ] Sync API endpoints exclude records with severe-missing fields (front never sees incomplete data)
- [ ] Existing tests pass; new tests cover partial-persist and eligibility filtering
- [ ] A sync run that previously produced 95 discrepancies + 0 concerts now produces 95 data_quality rows + N concerts persisted
