# Design: Graceful Sync — Save All, Mark Incomplete

## Technical Approach

Replace SyncUseCase's drop-on-venue-failure with a persist-and-mark pattern. When venue detail scraping fails, create a partial sala from listing data (name + province + city) and insert `data_quality` rows with `severity = 'severe'` for missing critical fields. Adapter read queries gain NOT EXISTS subqueries against `data_quality(severity='severe')` so the mobile app never sees incomplete records, but the data is preserved for future Tavily enrichment.

## Architecture Decisions

| # | Decision | Alternatives Rejected | Rationale |
|---|----------|----------------------|-----------|
| 1 | Severity config lives in code (enum + static map) | DB-driven config table; YAML file | Only 4 entities with stable field lists; code is type-safe, testable, no runtime lookup cost. Change requires redeploy which is acceptable for this project. |
| 2 | Add `severity` column to existing `data_quality` table (no `sync_eligible` column) | Separate eligibility table; boolean flag on entity tables | `sync_eligible` was redundant — query-time NOT EXISTS against `severity='severe'` is the source of truth. Extra column adds nothing. |
| 3 | Venue dedup by `SlugUtils.venueId(province, venueName)` before creating partial sala | Name-only matching; separate dedup table | `venueId` is already the PK derivation formula. Using `ON CONFLICT(id) DO UPDATE` on upsert naturally deduplicates. Re-scraping same venue name+province hits same ID. |
| 4 | `buildQualityIssues()` evolves to classify severity using the static map | Separate new method; external classifier | Single method, single responsibility (detect + classify). Keeps the transaction boundary intact. |
| 5 | Adapter queries filter via NOT EXISTS (not JOIN/view/materialized) | SQL view; application-layer filter | NOT EXISTS is readable, composable, performs well at ~2K concerts. No schema objects to maintain. Index `(entity_type, severity, entity_id)` ensures O(1) lookups. |

## Data Flow

```
                          CURRENT FLOW
ScrapedConcert ──→ resolveVenueId() ──→ venueId known? ──Y──→ Concert persisted
                                              │
                                              N
                                              │
                                         DROPPED (discrepancy logged)

                          NEW FLOW
ScrapedConcert ──→ resolveVenueId() ──→ venueId from href OK? ──Y──→ Concert persisted
                                              │                         │
                                              N                         ▼
                                              │                buildQualityIssues()
                                              ▼                         │
                                   createPartialSala()                  ▼
                                   (name+province+city)         data_quality rows
                                   venueId = slugify(prov,name)   (severity assigned)
                                              │
                                              ▼
                                     Concert persisted (FK satisfied)
                                              │
                                              ▼
                                   data_quality rows for sala
                                   (lat=severe, lng=severe, address=severe)

           QUERY-TIME FILTERING (adapter layer)
SELECT concerts ──→ NOT EXISTS(severe for concert)
                 ──→ NOT EXISTS(severe for concert's sala)
                 ──→ EXISTS(at least 1 concert_artist)
                 ──→ NOT EXISTS(ALL artists have severe)
```

## File Changes

| File | Action | Description |
|------|--------|-------------|
| `api/src/main/resources/schema.sql` | Modify | Add `severity TEXT DEFAULT 'non_severe'` column + index `(entity_type, severity, entity_id)` |
| `shared/.../domain/DataQuality.java` | Modify | Add `severity` field to record |
| `shared/.../domain/FieldSeverity.java` | Create | Enum `SEVERE, NON_SEVERE` + static map `Map<String, Map<String, FieldSeverity>>` |
| `api/.../application/SyncUseCase.java` | Modify | Remove drop logic (steps 7); add `createPartialSala()`; evolve `buildQualityIssues()` to use FieldSeverity map |
| `api/.../adapters/out/sqlite/DataQualitySqliteAdapter.java` | Modify | Insert severity column in saveAll/queries |
| `api/.../adapters/out/sqlite/ConcertSqliteAdapter.java` | Modify | Add NOT EXISTS eligibility subqueries to `findAll()` and `findModifiedAfter()` |
| `api/.../adapters/out/sqlite/SalaConciertoSqliteAdapter.java` | Modify | Add NOT EXISTS severe filter to `findAll()` and `findModifiedAfter()` |
| `api/.../adapters/out/sqlite/ArtistSqliteAdapter.java` | Modify | Add NOT EXISTS severe filter to `findAll()` and `findModifiedAfter()` |

## Interfaces / Contracts

### DataQuality record (modified)

```java
public record DataQuality(
    Long id,
    String entityType,
    String entityId,
    String field,
    String status,
    String severity,    // "severe" | "non_severe"
    String suggested,
    String source,
    Instant updatedAt
) {}
```

### FieldSeverity (new, in shared module)

```java
public enum FieldSeverity {
    SEVERE, NON_SEVERE;

    // Static registry: entity_type -> field -> severity
    private static final Map<String, Map<String, FieldSeverity>> REGISTRY = Map.of(
        "sala", Map.of("name", SEVERE, "address", SEVERE, "lat", SEVERE,
                       "lng", SEVERE, "city", SEVERE, "province", SEVERE,
                       "description", NON_SEVERE, "image_url", NON_SEVERE, "source_url", NON_SEVERE),
        "artist", Map.of("name", SEVERE, "genre", SEVERE,
                         "image_url", NON_SEVERE, "website", NON_SEVERE,
                         "description", NON_SEVERE, "source_url", NON_SEVERE),
        "concert", Map.of("sala_concierto_id", SEVERE, "date", SEVERE,
                          "time", NON_SEVERE, "price", NON_SEVERE, "source_url", NON_SEVERE)
    );

    public static FieldSeverity of(String entityType, String field) {
        return REGISTRY.getOrDefault(entityType, Map.of()).getOrDefault(field, NON_SEVERE);
    }

    public String toDbValue() {
        return this == SEVERE ? "severe" : "non_severe";
    }
}
```

### Concert eligibility SQL (in ConcertSqliteAdapter)

```sql
SELECT c.id, c.sala_concierto_id, c.date, c.time, c.price, c.source_url, c.updated_at,
       GROUP_CONCAT(ca.artist_id) as artist_ids
FROM concerts c
LEFT JOIN (SELECT * FROM concert_artists ORDER BY position) ca ON c.id = ca.concert_id
WHERE c.date >= ? AND c.deleted = 0
  AND NOT EXISTS (
    SELECT 1 FROM data_quality dq
    WHERE dq.entity_type = 'concert' AND dq.entity_id = c.id AND dq.severity = 'severe'
  )
  AND NOT EXISTS (
    SELECT 1 FROM data_quality dq
    WHERE dq.entity_type = 'sala' AND dq.entity_id = c.sala_concierto_id AND dq.severity = 'severe'
  )
  AND EXISTS (
    SELECT 1 FROM concert_artists ca2 WHERE ca2.concert_id = c.id
  )
GROUP BY c.id
ORDER BY c.date
```

## Testing Strategy

| Layer | What to Test | Approach |
|-------|-------------|----------|
| Unit | `FieldSeverity.of()` returns correct classification | Direct assertions on the static map |
| Unit | `buildQualityIssues()` assigns correct severity per field | Mock-free, pass domain objects, assert DataQuality list |
| Unit | SyncUseCase creates partial sala on venue-scrape failure | Mock ports, verify `salaWriter.upsert()` called with partial sala + `qualityWriter.saveAll()` with severe rows |
| Integration | Adapter queries exclude severe-flagged records | Insert concert + severe data_quality row, assert `findAll()` excludes it |
| Integration | Partial sala upsert deduplicates on re-scrape | Upsert same slug twice, assert single row |
| Integration | Removing severe row makes record visible | Insert severe row -> query returns empty -> delete row -> query returns record |

## Migration / Rollout

Schema change is additive (new column with DEFAULT). SQLite applies it on startup via `schema.sql`. Existing `data_quality` rows get `severity = 'non_severe'` (backward compatible — they were always non-severe informational entries). No data migration script needed beyond the ALTER TABLE.

Index `CREATE INDEX IF NOT EXISTS idx_quality_severity ON data_quality(entity_type, severity, entity_id)` ensures NOT EXISTS subqueries use index scan.

## Open Questions

- None blocking. Tavily retry columns deferred to `chivato-tavily` change.
