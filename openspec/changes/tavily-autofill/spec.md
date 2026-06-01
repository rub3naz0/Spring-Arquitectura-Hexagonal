# Delta for data-quality-enrichment
# Change: tavily-autofill

> This is a FULL spec for `data-quality-enrichment` (no prior canonical spec existed).
> It incorporates and supersedes the enrichment requirements from `chivato-tavily`.

---

## Purpose

Extends the Tavily enrichment pipeline with: score persistence on `data_quality`, hybrid auto-fill by field severity and confidence, a batch approval endpoint, and a corrected set of enrichable fields grounded in real schema columns.

---

## Requirements

### Requirement: Score Persistence on DataQuality

The `DataQuality` domain record MUST carry a `score` field (`Double`, nullable).
The `data_quality` table MUST have a `score REAL` column.
`DataQualityWritePort.updateSuggestion` MUST persist the score supplied by the caller.
The list endpoint DTO MUST expose `score` on every row.
The schema migration MUST be idempotent (guarded `ALTER TABLE … ADD COLUMN`) so pre-existing DBs without the column are upgraded without data loss.

#### Scenario: Score is stored when suggestion is recorded

- GIVEN Tavily returns a result with `score=0.85` for artist `website`
- WHEN the enrichment listener calls `updateSuggestion`
- THEN the `data_quality` row has `score=0.85`

#### Scenario: Score appears in list response

- GIVEN a `data_quality` row with `score=0.91` exists
- WHEN `GET /api/admin/quality` is called
- THEN the response item for that row includes `"score": 0.91`

#### Scenario: Migration on pre-existing DB

- GIVEN the `data_quality` table exists without a `score` column
- WHEN the application starts and `ensureScoreColumn` runs
- THEN the column is added and all pre-existing rows have `score=NULL`
- AND running `ensureScoreColumn` again does NOT throw or alter existing data

---

### Requirement: Enrichable Fields Are Grounded in Real Columns

The system MUST limit Tavily enrichment to columns that physically exist on the target table.
Ghost fields (`phone`, `website` on sala) MUST NOT appear in the enrichable sets.

| Entity  | Enrichable Fields                                   |
|---------|-----------------------------------------------------|
| `sala`  | `address` (severe), `description` (non_severe), `image_url` (non_severe) |
| `artist`| `genre` (severe), `website` (non_severe), `description` (non_severe), `image_url` (non_severe) |
| concert | (none — concerts are never enriched)                |

#### Scenario: Attempt to auto-fill a ghost field does not execute

- GIVEN Tavily returns a result for sala field `phone`
- WHEN the enrichment handler processes the result
- THEN no entity write is attempted and no exception is thrown
- AND the row is NOT created in `data_quality`

#### Scenario: Concert fields are not enriched

- GIVEN a concert is imported with null `ticketUrl`
- WHEN the enrichment event fires
- THEN no Tavily call is made for that field

---

### Requirement: Two-Gate Score Filtering

The system MUST apply two ordered score gates:

1. **Record floor** (`SCORE_THRESHOLD = 0.7`): results below this MUST be discarded entirely — no row written.
2. **Auto-fill threshold** (`app.tavily.auto-fill-threshold`, default `0.8`): results at or above this AND for a `non_severe` field are auto-filled; all others (score in [0.7, 0.8) OR severe regardless of score) are recorded as `auto_found`.

#### Scenario: Result below record floor is discarded

- GIVEN Tavily returns a result with `score=0.65` for artist `description`
- WHEN the enrichment listener processes the result
- THEN NO `data_quality` row is written or updated for that field
- AND the row retains `status='missing'`

#### Scenario: Result in [0.7, 0.8) is recorded as auto_found

- GIVEN Tavily returns `score=0.75` for sala `description` (non_severe)
- WHEN the enrichment listener processes the result
- THEN the row is written with `status='auto_found'` and `score=0.75`
- AND the entity is NOT modified

#### Scenario: Non-severe result above auto-fill threshold is auto-filled

- GIVEN Tavily returns `score=0.90` for sala `description` (non_severe)
- AND `app.tavily.auto-fill-threshold=0.8`
- WHEN the enrichment listener processes the result
- THEN the entity `description` field is updated with the suggested value
- AND `updated_at` on the entity is bumped
- AND `sync_meta.last_modified` is bumped for the entity's resource type
- AND the `data_quality` row status becomes `auto_approved` with `score=0.90`

#### Scenario: Severe field above auto-fill threshold stays manual

- GIVEN Tavily returns `score=0.95` for artist `genre` (severe)
- AND `app.tavily.auto-fill-threshold=0.8`
- WHEN the enrichment listener processes the result
- THEN the entity `genre` field is NOT modified
- AND the `data_quality` row status is `auto_found` with `score=0.95`

#### Scenario: Auto-fill threshold is configurable

- GIVEN `app.tavily.auto-fill-threshold=0.9` is set in application properties
- WHEN Tavily returns `score=0.85` for a non_severe field
- THEN the field is recorded as `auto_found` (not auto-filled)

---

### Requirement: auto_approved Status

`auto_approved` MUST be added to the set of valid `data_quality` statuses.
An `auto_approved` row is TERMINAL: it MUST NOT be re-approved or rejected via the per-row endpoints.
The W-01 upsert preserve-guard MUST treat `auto_approved` as a preserved status — a later import sync MUST NOT overwrite an `auto_approved` row back to `missing`.

Valid statuses after this change: `missing`, `auto_found`, `approved`, `auto_approved`, `rejected`.

#### Scenario: Re-approve auto_approved row returns 409

- GIVEN a `data_quality` row with `id=10` has `status='auto_approved'`
- WHEN `POST /api/admin/quality/10/approve` is called
- THEN the response is HTTP 409
- AND the row is unchanged

#### Scenario: Reject auto_approved row returns 409

- GIVEN a `data_quality` row with `id=10` has `status='auto_approved'`
- WHEN `POST /api/admin/quality/10/reject` is called
- THEN the response is HTTP 409

#### Scenario: Re-import does not overwrite auto_approved

- GIVEN a `data_quality` row with `status='auto_approved'` for `(sala, id-5, description)`
- WHEN the same sala is re-imported with `description` still blank
- THEN the existing `auto_approved` row is left unchanged
- AND no duplicate row is created

---

### Requirement: Auto-Fill Reuses Approve Write Path

When the system auto-fills a non_severe field it MUST use the same write path as the manual approve endpoint: `updateField` on the entity's write port and `syncMetadataWritePort.updateLastModified`.
No separate write logic is permitted for auto-fill.

#### Scenario: Auto-fill write path is identical to manual approval

- GIVEN a non_severe field is auto-filled by the enrichment listener
- WHEN the entity is read back from the DB
- THEN its field value equals the Tavily suggested value
- AND `sync_meta.last_modified` for the resource is newer than before the enrichment ran

---

### Requirement: Batch Approval Endpoint

The system MUST expose `POST /api/admin/quality/approve-all?minScore=X` (optional `&severity=severe|non_severe`).
On invocation it MUST approve every `auto_found` row where `score >= minScore` and (if `severity` is supplied) the field severity matches.
Each approval MUST write the field value to the entity and bump `sync_meta.last_modified` and set the row to `status='approved'`.
The response MUST return the count of rows approved as a JSON body `{ "approved": N }`.
The `minScore` parameter is REQUIRED; an absent or non-numeric value MUST return HTTP 400.

#### Scenario: Batch approve all auto_found at/above threshold

- GIVEN 4 `auto_found` rows exist with scores `[0.92, 0.85, 0.78, 0.65]`
- WHEN `POST /api/admin/quality/approve-all?minScore=0.8` is called
- THEN rows with scores 0.92 and 0.85 transition to `status='approved'` and their entities are updated
- AND rows with scores 0.78 and 0.65 are NOT modified
- AND the response body is `{ "approved": 2 }`

#### Scenario: Batch approve filtered by severity

- GIVEN 3 `auto_found` rows with `score=0.88`: one for severe field `genre`, two for non_severe fields
- WHEN `POST /api/admin/quality/approve-all?minScore=0.8&severity=non_severe` is called
- THEN only the 2 non_severe rows are approved
- AND the `genre` row is unchanged
- AND the response body is `{ "approved": 2 }`

#### Scenario: Missing minScore parameter returns 400

- GIVEN no `minScore` query parameter is provided
- WHEN `POST /api/admin/quality/approve-all` is called
- THEN the response is HTTP 400

#### Scenario: Batch approve with no matching rows returns 0

- GIVEN no `auto_found` rows exist with `score >= 0.95`
- WHEN `POST /api/admin/quality/approve-all?minScore=0.95` is called
- THEN the response body is `{ "approved": 0 }`
- AND the HTTP status is 200

---

### Requirement: List Endpoint Score Filtering and Sorting

`GET /api/admin/quality` MUST accept optional query parameters `minScore` (Double) and `sort=score` (ascending or descending).
An invalid `minScore` value MUST return HTTP 400.
`auto_approved` MUST be a valid value for the existing `status` filter.

#### Scenario: Filter by minScore

- GIVEN rows with scores `[0.91, 0.75, NULL, 0.83]` exist
- WHEN `GET /api/admin/quality?minScore=0.8` is called
- THEN only rows with scores 0.91 and 0.83 are returned (NULL rows excluded)

#### Scenario: Filter by auto_approved status

- GIVEN 2 rows with `status='auto_approved'` exist
- WHEN `GET /api/admin/quality?status=auto_approved` is called
- THEN exactly 2 rows are returned

---

### Requirement: Per-Row Approve/Reject Guard Extension

The existing per-row approve and reject endpoints MUST extend their terminal-status check to include `auto_approved`.
Attempting to approve or reject an `auto_approved` row MUST return HTTP 409.

(This is an extension of the existing `approved`/`rejected` terminal guard — no other behavior changes.)
