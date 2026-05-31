# Exploration: Graceful Sync — Save All, Mark Incomplete

## Problem Statement

Current SyncUseCase drops concerts entirely when venue detail scraping fails (can't resolve venueId, HTTP errors, missing data). A single run for June 2026 produced 95 discrepancies and 0 new concerts persisted. Valuable data is being discarded.

## Current Behavior

1. Scraper fetches concert listings -> gets name, date, venue name/province/href, artist name
2. Filters to new concerts only (not in DB)
3. Attempts to scrape venue detail pages for lat/lng/address
4. If venue scrape fails or venue can't be resolved -> concert DROPPED entirely
5. Discrepancies counted in-memory but NOT persisted (only total count in sync_runs)
6. Artist enrichment failure -> stub artist created (name only) -- this part already works

## New Strategy: Save Everything, Mark What's Missing

### Core Principle

NEVER discard scraped data. Save all available fields from listing page. Mark missing severe fields in `data_quality`. Let Tavily fill gaps later.

### Field Severity Classification

Criterion: **Does the missing field break navigation or filters?**

| Entity | SEVERE (blocks sync to front) | NON-SEVERE (syncs normally) |
|--------|-------------------------------|------------------------------|
| salas_concierto | name, address, lat, lng, city, province | description, image_url, source_url |
| artists | name, genre | image_url, website, description, source_url |
| concerts | sala_concierto_id, date | time, price, source_url |
| concert_artists | min 1 artist required | -- |

### Partial Records Strategy

- **Sala**: listing gives name + province (+ possibly city from href). Detail scrape fails -> save sala with available data, mark lat/lng/address as severe-missing
- **Artist**: listing gives name. Enrichment fails -> save stub with name, mark genre as severe-missing
- **Concert**: always has sala_concierto_id (real partial sala) + date. FK satisfied.
- **concert_artists**: listing gives artist slug -> stub artist exists -> FK satisfied

### Schema Change: data_quality

Reutilize existing `data_quality` table. Add columns:

```sql
ALTER TABLE data_quality ADD COLUMN severity TEXT NOT NULL DEFAULT 'non_severe';
-- Values: 'severe' | 'non_severe'

ALTER TABLE data_quality ADD COLUMN sync_eligible INTEGER NOT NULL DEFAULT 1;
-- 0 = record not eligible for sync to front
-- 1 = record eligible (may still be excluded by parent's ineligibility)
```

### Sync Eligibility: Query-Time Resolution

No pre-calculation. Endpoints JOIN against data_quality at query time:

```sql
-- Concerts eligible for sync:
SELECT c.* FROM concerts c
WHERE c.deleted = 0 AND c.date >= ?
  AND NOT EXISTS (
    SELECT 1 FROM data_quality dq
    WHERE dq.entity_type='concert' AND dq.entity_id=c.id AND dq.severity='severe'
  )
  AND NOT EXISTS (
    SELECT 1 FROM data_quality dq
    WHERE dq.entity_type='sala' AND dq.entity_id=c.sala_concierto_id AND dq.severity='severe'
  )
  AND EXISTS (
    SELECT 1 FROM concert_artists ca WHERE ca.concert_id=c.id
  )
  AND NOT EXISTS (
    SELECT 1 FROM concert_artists ca
    JOIN data_quality dq ON dq.entity_type='artist' AND dq.entity_id=ca.artist_id AND dq.severity='severe'
    WHERE ca.concert_id=c.id
  )
```

Benefit: when Tavily fills a severe field and removes the data_quality row, the record becomes immediately sync-eligible without cascading updates.

### SyncUseCase Changes (High Level)

1. Remove concert-dropping logic for UNKNOWN_VENUE
2. When venue detail scrape fails -> create partial sala with listing data (name, province, city) -> insert data_quality rows for missing severe fields (lat, lng, address)
3. When artist enrichment fails -> stub already created (existing behavior) -> add data_quality row for genre as severe
4. Persist ALL scraped concerts that have at minimum: id, date, sala (partial), 1 artist (stub ok)
5. After write transaction: bulk-insert data_quality rows for all detected missing severe fields

### Future: Tavily Integration (Out of Scope for this change)

- Scheduled job queries data_quality for severe-missing fields
- Tavily searches for the missing info using available context (venue name + city, artist name)
- On success: updates the record, removes data_quality row -> record becomes sync-eligible
- On failure: increments retry count, backs off

## Decisions Made

| # | Decision | Rationale |
|---|----------|-----------|
| 1 | Save all data, never discard | 95 discrepancies = 95 lost concerts per run |
| 2 | Severity = breaks navigation/filters | User criterion |
| 3 | Reutilize data_quality + severity + sync_eligible | Table already tracks entity/field/status |
| 4 | Partial records (no placeholders) | Real data, FK satisfied, no pollution |
| 5 | Query-time eligibility (option A) | Simpler, always consistent, no cascade |
| 6 | Concert without sala or artist = not shown | Hard requirement |
| 7 | address is severe for sala | User decision |

## Impact

- Schema: 2 new columns on data_quality
- SyncUseCase: major refactor of venue resolution + concert persistence logic
- Sync API adapters: queries gain NOT EXISTS subqueries
- Scraper module: no changes (already returns partial data from listing)
- Front (KMP): no changes (just sees fewer/more records based on eligibility)

## Open Questions (None Blocking)

- Add `retry_count` / `last_attempted` to data_quality for Tavily scheduling? (decide when implementing Tavily)
- Expose GET /api/admin/data-quality endpoint? (nice-to-have)
