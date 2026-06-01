# Graceful Sync Specification

## Purpose

Define the required behavior for partial-record persistence and severity-based sync eligibility filtering.
A sync run MUST never discard scraped data due to venue-detail or artist-enrichment failures.
Missing severe fields are tracked in `data_quality` and resolved query-time; no pre-calculation needed.

---

## Requirements

### Requirement: Schema — severity and sync_eligible columns

The `data_quality` table MUST gain two new columns:

| Column | Type | Constraint | Values |
|---|---|---|---|
| `severity` | TEXT | NOT NULL DEFAULT 'non_severe' | `'severe'` \| `'non_severe'` |
| `sync_eligible` | INTEGER | NOT NULL DEFAULT 1 | `0` = ineligible, `1` = eligible |

The index on `(entity_type, entity_id, severity)` MUST be created to support NOT EXISTS subqueries without full scans.
`schema.sql` MUST remain idempotent (`CREATE TABLE IF NOT EXISTS`, `ALTER TABLE` guarded or handled by migrations).

#### Scenario: Columns exist after schema apply

- GIVEN schema.sql is applied to a fresh SQLite database
- WHEN the `data_quality` table is inspected
- THEN columns `severity` (TEXT, default 'non_severe') and `sync_eligible` (INTEGER, default 1) are present
- AND the composite index `idx_quality_severity` on `(entity_type, entity_id, severity)` exists

#### Scenario: Existing rows default correctly

- GIVEN `data_quality` rows exist before the migration
- WHEN the columns are added
- THEN all existing rows have `severity = 'non_severe'` and `sync_eligible = 1`

---

### Requirement: Severity field classification

The system MUST classify missing fields as `severe` or `non_severe` per the table below.
A severe field is one whose absence breaks navigation or filters in the front end.

| Entity type | Severe fields | Non-severe fields |
|---|---|---|
| `sala` | `name`, `address`, `lat`, `lng`, `city`, `province` | `description`, `image_url`, `source_url` |
| `artist` | `name`, `genre` | `image_url`, `website`, `description`, `source_url` |
| `concert` | `sala_concierto_id`, `date` | `time`, `price`, `source_url` |
| `concert_artists` | min 1 artist required | — |

`name` and `date` MUST NOT be null when persisting (they are NOT NULL columns). A partial record without them MUST NOT be inserted.

---

### Requirement: Partial sala persistence on venue-detail scrape failure

When venue-detail scraping fails for a new venue, SyncUseCase MUST persist a partial `salas_concierto` record using only listing-page fields and MUST NOT drop the associated concerts.

The partial sala MUST include: `id` (derived from slug), `name`, `province`, `city` (if available from href), `updated_at`.
Fields not available from the listing (`address`, `lat`, `lng`, `description`, `image_url`, `source_url`) MAY be null.

After persisting the partial sala, SyncUseCase MUST insert `data_quality` rows with `severity = 'severe'` for each missing severe field (`address`, `lat`, `lng`).

#### Scenario: Venue detail fails — partial sala created

- GIVEN a scraped concert references a new venue not in the database
- AND venue-detail scraping for that venue URL fails (network error or scraper returns empty result)
- WHEN SyncUseCase processes the concert
- THEN a `salas_concierto` row is inserted with `name` and `province` from the listing
- AND `data_quality` rows with `severity='severe'` exist for fields `address`, `lat`, `lng` on that sala
- AND the concert is persisted with the partial sala's id as `sala_concierto_id`

#### Scenario: Venue already exists — no duplicate created

- GIVEN a `salas_concierto` row with `name='Sala Apolo'`, `province='Barcelona'` already exists
- WHEN a new concert listing references the same venue by name and province
- THEN no second `salas_concierto` row is inserted
- AND the concert uses the existing sala's id

#### Scenario: Venue name missing from listing — concert dropped

- GIVEN a scraped concert has null or blank `venueName`
- WHEN SyncUseCase processes the concert
- THEN no partial sala is created
- AND the concert is not persisted
- AND a discrepancy of type UNKNOWN_VENUE is recorded

---

### Requirement: Stub artist data_quality on enrichment failure

When artist enrichment fails and a stub artist is created (name only), SyncUseCase MUST insert a `data_quality` row with `severity = 'severe'` for field `genre` on that artist.

This augments the existing stub-creation behavior; the stub artist MUST still be persisted.

#### Scenario: Stub artist gets severe data_quality for genre

- GIVEN artist enrichment for slug `"banda-X"` fails or is skipped
- AND a stub `Artist` with id `"banda-X"` and `genre = null` is created
- WHEN SyncUseCase completes the transaction
- THEN the stub artist exists in `artists`
- AND a `data_quality` row exists with `entity_type='artist'`, `entity_id='banda-X'`, `field='genre'`, `severity='severe'`

#### Scenario: Enriched artist with genre gets non-severe data_quality for image_url

- GIVEN an enriched artist has `genre='Rock'` but `image_url = null`
- WHEN SyncUseCase writes data_quality rows
- THEN no severe data_quality row exists for that artist
- AND a `data_quality` row with `severity='non_severe'` exists for `field='image_url'`

---

### Requirement: DataQuality domain record extended with severity

The `DataQuality` Java record MUST include a `severity` field of type `String` (values: `"severe"` | `"non_severe"`).
The record MUST remain a pure Java record with no framework annotations.

#### Scenario: DataQuality record carries severity

- GIVEN a `DataQuality` instance is constructed
- WHEN `severity()` is called
- THEN it returns either `"severe"` or `"non_severe"`

---

### Requirement: DataQualityWritePort bulk-insert with severity

`DataQualityWritePort` MUST expose a method to bulk-insert quality rows including the `severity` column.
The upsert semantics from the existing data-quality-detection spec MUST be preserved:
- Insert if absent
- Leave unchanged if existing status is `auto_found`, `approved`, or `rejected`
- Overwrite `updated_at` if existing status is `missing`

#### Scenario: Bulk insert writes severity correctly

- GIVEN a list of `DataQuality` records with mixed severities
- WHEN `DataQualityWritePort.saveAll(issues)` is called
- THEN each row in `data_quality` has the correct `severity` value

---

### Requirement: Query-time sync eligibility filtering

All three sync API adapters (salas, artists, concerts) MUST exclude records with one or more severe-missing data_quality rows from their query results. Filtering MUST be done at query time via NOT EXISTS subqueries — no pre-computed flags.

**Concert eligibility rule** — a concert MUST be excluded when any of the following is true:
1. The concert itself has a severe data_quality row
2. Its parent sala has a severe data_quality row
3. ALL linked artists have severe data_quality rows (i.e., none is clean)
4. No `concert_artists` row links to the concert

The `concerts` endpoint MUST apply all four exclusion conditions.
The `salas-concierto` endpoint MUST exclude salas that have a severe data_quality row.
The `artists` endpoint MUST exclude artists that have a severe data_quality row.

#### Scenario: Concert with partial sala is excluded

- GIVEN a concert has `sala_concierto_id = 'sala-partial'`
- AND `data_quality` contains a row `(entity_type='sala', entity_id='sala-partial', severity='severe')`
- WHEN `GET /api/v1/concerts?since=...` is called
- THEN that concert is NOT in the response

#### Scenario: Concert with no artist link is excluded

- GIVEN a concert exists with no rows in `concert_artists`
- WHEN `GET /api/v1/concerts?since=...` is called
- THEN that concert is NOT in the response

#### Scenario: Concert with one clean artist is included

- GIVEN a concert links to two artists: `artist-A` (severe genre missing) and `artist-B` (no severe issues)
- WHEN `GET /api/v1/concerts?since=...` is called
- THEN the concert IS in the response (at least one artist is clean)

#### Scenario: Concert with all artists having severe issues is excluded

- GIVEN a concert links only to `artist-A` which has `severity='severe'` for `genre`
- WHEN `GET /api/v1/concerts?since=...` is called
- THEN that concert is NOT in the response

#### Scenario: Sala without severe issues is included

- GIVEN a sala exists with no `data_quality` rows of `severity='severe'`
- WHEN `GET /api/v1/salas-concierto?since=...` is called
- THEN the sala IS in the response

#### Scenario: Tavily resolves a severe field — record becomes visible without restart

- GIVEN a sala has a severe data_quality row for `address`
- AND Tavily fills in `address` and the data_quality row is deleted
- WHEN `GET /api/v1/salas-concierto?since=...` is called
- THEN the sala IS in the response (no cache or pre-computed flag to invalidate)

---

### Requirement: Re-scrape idempotency for partial records

When SyncUseCase is run again and a partial sala already exists (created from a previous partial run), the system MUST:
- Not insert a duplicate sala
- Re-attempt detail scraping (same as new venue flow)
- If detail scrape now succeeds: upsert the sala with complete fields; remove or update the corresponding severe data_quality rows
- If detail scrape still fails: leave the existing partial sala and data_quality rows unchanged

#### Scenario: Second run with successful venue detail

- GIVEN a partial sala `'sala-partial'` exists with severe data_quality for `address`, `lat`, `lng`
- AND venue detail scraping now succeeds for that venue URL
- WHEN SyncUseCase runs
- THEN the sala is upserted with complete `address`, `lat`, `lng` values
- AND the severe data_quality rows for `address`, `lat`, `lng` on `'sala-partial'` are removed or resolved

#### Scenario: Second run with still-failing venue detail

- GIVEN a partial sala `'sala-partial'` exists
- AND venue detail scraping still fails
- WHEN SyncUseCase runs
- THEN no duplicate sala row is inserted
- AND existing data_quality rows are unchanged

---

### Requirement: Sync run counters reflect actual persisted concerts

`sync_runs.concerts_count` MUST reflect the number of concerts actually persisted in that run (including those linked to partial salas), not only those linked to fully-resolved venues.

#### Scenario: Partial-sala concerts counted

- GIVEN 5 new concerts reference a venue whose detail scraping fails
- WHEN SyncUseCase completes
- THEN `sync_runs.concerts_count` is 5 (or the subset that met minimum criteria)
- AND `sync_runs.discrepancies_count` reflects detected data issues
