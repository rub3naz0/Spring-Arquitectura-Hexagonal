# Design: Scraper Field Alignment

## Technical Approach

Apply changes domain-first in strict dependency-rule order: shared records first, then scraper parsers/use-cases, then API adapters/schema, then frontend. Each layer compiles independently after its slice is done. The 6 changes group into 3 PR slices to stay under the 400-line review budget.

Dependency direction: `domain <- application <- adapters` (never reversed).

## Architecture Decisions

### Decision: Change Ordering Strategy

**Choice**: Domain records (shared) first, then scraper, then API, then frontend. Within each layer, removals before additions.
**Alternatives**: Feature-by-feature across all layers (rejected); big-bang all-at-once (rejected).
**Rationale**: Changing record shapes first surfaces compile errors immediately in all consumers. The compiler becomes the verification tool -- every dependent module that fails to compile reveals exactly where the field was used. Removals before additions reduces noise: fewer fields in records means simpler constructors to update when adding new ones.

### Decision: ArtistDetailParser Returns a Result Record

**Choice**: Introduce `ArtistDetail(String description, String imageUrl)` record returned from a new `parse(html, discrepancies)` method. Deprecate standalone `parseDescription()`.
**Alternatives**: Add separate `parseImageUrl()` method (rejected); return `Map<String,String>` (rejected).
**Rationale**: The parser already visits the same HTML for description; extracting the image from the same document avoids a second parse pass. A typed record is safer than a Map and makes the caller's intent clear. Both fields are `@Nullable` -- absent elements produce `null`.

```java
// scraper/domain/ArtistDetail.java
public record ArtistDetail(String description, String imageUrl) {}
```

### Decision: Stay22 Fallback as Private Method in VenueDetailParser

**Choice**: Add `parseStay22LatLng(Document)` as a private method inside `VenueDetailParser`. Called only when Google Maps extraction returns null.
**Alternatives**: Separate `Stay22Parser` component (rejected); chain-of-responsibility pattern (rejected).
**Rationale**: The fallback is a 10-line regex extraction on the same Document, not a separate concern. A new component would be over-engineering for what is essentially an `if (result == null) tryAlternative()` branch. Keep it local; extract later only if more fallback sources appear.

```
Regex pattern: Pattern.compile("lat:\\s*(-?\\d+\\.\\d+)")  // same for lng
Scope: <script> elements only — doc.select("script")
```

### Decision: Venue Description Selector

**Choice**: `doc.selectFirst("div.texto")` — take `.text()` trimmed.
**Alternatives**: `doc.select("div.texto")` returning all matches joined (rejected); CSS selector `article div.texto` (rejected).
**Rationale**: The exploration confirms venue pages have a single `div.texto` containing the editorial description. Using `selectFirst` returns the first match and avoids accidental concatenation if the page structure adds more `.texto` divs in the future. If absent, return `null`.

### Decision: Single Backend Schema.sql (No Migration Files)

**Choice**: Modify `schema.sql` in place with `CREATE TABLE IF NOT EXISTS` using the new column set. Existing SQLite databases used in production are re-created from staging imports -- there is no persistent production database that needs ALTER TABLE migration.
**Alternatives**: Add SQL migration scripts (rejected); use Flyway (rejected).
**Rationale**: The API module uses `DataSourceInitializer` with `CREATE TABLE IF NOT EXISTS` on every startup. The SQLite file is ephemeral -- rebuilt from staging JSON on each import cycle. There is no long-lived production database state to migrate. Adding Flyway or migration scripts would be pure ceremony for this data architecture.

### Decision: Frontend Room Migration -- One Combined Migration

**Choice**: Single Room migration (version N -> N+1) that: drops `ticket_url` from concerts, drops `phone`/`website` from salas, adds `description` to salas.
**Alternatives**: Three separate migrations, one per entity change (rejected).
**Rationale**: All three changes ship in the same app release. Multiple migrations add Room overhead and complicate rollback. SQLite ALTER TABLE cannot drop columns (pre-3.35), so the migration must recreate tables -- doing it once is cheaper than three recreate cycles. Room's `Migration` class handles this as a single transaction.

### Decision: PR Splitting Strategy (3 Slices)

**Choice**: Three chained PRs:
1. **PR1 -- Domain + Price Bugfix** (~120 lines): shared records reshape + TestFixtures + use-case price fix
2. **PR2 -- Scraper Enhancements** (~180 lines): parser changes (artist image, venue description, Stay22 fallback, remove ticketUrl/phone/website parsing)
3. **PR3 -- API + Frontend** (~200 lines): schema.sql, SQLite adapters, DTOs, staging DTOs, data quality, frontend models + Room migration

**Alternatives**: 2 PRs (too large for PR2); 5 PRs (excessive overhead); 1 PR (~500 lines, over budget).
**Rationale**: Each PR compiles and tests independently. PR1 establishes the record shape contract. PR2 fixes scraper logic against those records. PR3 wires the API and frontend. Natural dependency chain: PR1 -> PR2 -> PR3.

## Data Flow

### Scraping Flow (after changes)

```
ConcertListParser                    ArtistDetailParser
  parse(html) -> ScrapedConcert        parse(html) -> ArtistDetail
  [price: scraped]                     [description + imageUrl from detail page]
  [ticketUrl: REMOVED]                        |
       |                                      v
       v                              ArtistEnrichmentUseCase
InitialLoadUseCase / RecurringSyncUseCase     [uses ArtistDetail.imageUrl instead of
  [passes sc.price() not null]                 concert.imageUrl()]
  [no ticketUrl in Concert constructor]        |
       |                                      v
       +-------> StagingJsonWriterAdapter -> staging JSON files
                 [no ticketUrl, no phone/website in salas,
                  description added to salas]

VenueDetailParser
  parse(html) -> ScrapedVenue
  [description: from div.texto]
  [phone/website: REMOVED]
  [lat/lng: Google Maps primary, Stay22 fallback]
       |
       v
  ScrapedVenue.toDomain() -> SalaConcierto
  [description propagated, no phone/website]
```

### API Import Flow (after changes)

```
StagingFileAdapter                 SQLite
  readSalas()                       salas_concierto
    StagingSalaDto.toDomain()         [+description, -phone, -website]
    [ignores unknown fields]               |
  readConcerts()                    concerts
    StagingConcertDto.toDomain()      [-ticket_url]
    [ignores unknown fields]               |
       |                                   v
       v                            SalaConciertoSqliteAdapter
  ImportUseCase                       [upsert: +description, -phone, -website]
    [quality checks: remove          ConcertSqliteAdapter
     phone/website/ticketUrl           [upsert: -ticket_url]
     from monitored fields]                |
                                          v
                                    SalaConciertoDto / ConcertDto
                                      [+description, -phone, -website, -ticketUrl]
                                          |
                                          v
                                    REST response to frontend
```

## File Changes

| File | Action | Description |
|------|--------|-------------|
| **PR1: Domain + Price Bugfix** | | |
| `shared/.../domain/Concert.java` | Modify | Remove `ticketUrl` field |
| `shared/.../domain/SalaConcierto.java` | Modify | Remove `phone`, `website`; add `description` |
| `shared/.../TestFixtures.java` | Modify | Update all factory methods for new record shapes |
| `scraper/.../domain/ScrapedConcert.java` | Modify | Remove `ticketUrl` field |
| `scraper/.../domain/ScrapedVenue.java` | Modify | Remove `phone`, `website`; add `description`; update `toDomain()` |
| `scraper/.../usecases/InitialLoadUseCase.java` | Modify | Pass `sc.price()` instead of `null`; remove `sc.ticketUrl()` |
| `scraper/.../usecases/RecurringSyncUseCase.java` | Modify | Pass `sc.price()` instead of `null`; remove `sc.ticketUrl()` |
| **PR2: Scraper Enhancements** | | |
| `scraper/.../domain/ArtistDetail.java` | Create | New record: `ArtistDetail(String description, String imageUrl)` |
| `scraper/.../parsers/ArtistDetailParser.java` | Modify | Add `parse()` returning `ArtistDetail`; extract `img[itemprop="image"]` |
| `scraper/.../parsers/VenueDetailParser.java` | Modify | Add `div.texto` description extraction; add `parseStay22LatLng()` fallback; remove phone/website null-passing |
| `scraper/.../parsers/ConcertListParser.java` | Modify | Remove `a.comprarentradas` ticket URL parsing |
| `scraper/.../usecases/ArtistEnrichmentUseCase.java` | Modify | Use `ArtistDetail.imageUrl()` instead of `concert.imageUrl()` |
| `scraper/.../adapters/out/StagingJsonWriterAdapter.java` | Modify | Remove ticketUrl from concertToMap; remove phone/website from salaToMap; add description to salaToMap |
| **PR3: API + Frontend** | | |
| `api/.../resources/schema.sql` | Modify | Remove `ticket_url` from concerts; remove `phone`/`website` from salas; add `description` to salas |
| `api/.../dto/ConcertDto.java` | Modify | Remove `ticketUrl` field and `from()` mapping |
| `api/.../dto/SalaConciertoDto.java` | Modify | Remove `phone`/`website`; add `description` |
| `api/.../sqlite/ConcertSqliteAdapter.java` | Modify | Remove `ticket_url` from all SQL queries, ROW_MAPPER, upsert |
| `api/.../sqlite/SalaConciertoSqliteAdapter.java` | Modify | Remove `phone`/`website`; add `description` to queries, ROW_MAPPER, upsert, ALLOWED_FIELDS |
| `api/.../staging/StagingConcertDataDto.java` | Modify | Remove `ticketUrl` from inner record and `toDomain()` |
| `api/.../staging/StagingSalaDto.java` | Modify | Remove `phone`/`website`; add `description`; update `toDomain()` |
| `api/.../application/ImportUseCase.java` | Modify | Remove `phone`/`website`/`ticketUrl` from quality detection and MONITORED_FIELDS |
| Frontend: models, entities, DTOs, mappers, DAOs, migrations, UI | Modify | See proposal for full frontend file list |

## Interfaces / Contracts

New record added to scraper domain:

```java
package com.rubenazo.buscaConciertos.scraper.domain;

public record ArtistDetail(String description, String imageUrl) {}
```

Updated `ArtistDetailParser` public API:

```java
// New method (primary)
public ArtistDetail parse(String html, List<Discrepancy> discrepancies) { ... }

// Existing method stays for backwards compat during transition, calls parse() internally
public Optional<String> parseDescription(String html, List<Discrepancy> discrepancies) { ... }
```

Updated domain record shapes (final state):

```java
// Concert: ticketUrl removed
public record Concert(String id, String salaConciertoId, List<String> artistIds,
    LocalDate date, String time, String price, String sourceUrl, Instant updatedAt) {}

// SalaConcierto: phone/website removed, description added
public record SalaConcierto(String id, String name, String address, String city,
    String province, Double lat, Double lng, String imageUrl, String description,
    String sourceUrl, Instant updatedAt) {}
```

## Testing Strategy

| Layer | What to Test | Approach |
|-------|-------------|----------|
| Unit | `ArtistDetailParser.parse()` returns imageUrl from `img[itemprop="image"]` | JUnit 5 + AssertJ; HTML fixtures as String literals |
| Unit | `VenueDetailParser` description extraction from `div.texto` | JUnit 5 + AssertJ; HTML fixtures |
| Unit | `VenueDetailParser` Stay22 lat/lng fallback | JUnit 5; test Google Maps present (no fallback), absent (fallback used), both absent (null) |
| Unit | `ConcertListParser` no longer produces `ticketUrl` | Existing parser test updated |
| Unit | `InitialLoadUseCase` passes `price` through | Mock ports; assert Concert.price() equals scraped value |
| Unit | `RecurringSyncUseCase` passes `price` through | Same pattern |
| Integration | `ConcertSqliteAdapter` upsert/query without ticket_url | `@SpringBootTest` with in-memory SQLite |
| Integration | `SalaConciertoSqliteAdapter` with description, without phone/website | `@SpringBootTest` with in-memory SQLite |
| Integration | `StagingFileAdapter` reads old JSON with extra fields without error | Explicit test with FAIL_ON_UNKNOWN_PROPERTIES scenario |
| Integration | `ImportUseCase` quality detection omits removed fields | `@SpringBootTest`; assert no `phone`/`website`/`ticket_url` quality issues |

Strict TDD: write failing test first, then production code, for every change.

## Migration / Rollout

**Backend SQLite**: No migration needed. `schema.sql` uses `CREATE TABLE IF NOT EXISTS` and the database is ephemeral (rebuilt from staging imports). Modified `schema.sql` applies on next startup.

**Old staging JSON files**: Already handled. `spring.jackson.deserialization.fail-on-unknown-properties=false` is configured in `application.properties`. Old files with `ticketUrl`, `phone`, `website` will be deserialized without error -- those fields are simply ignored by the updated DTOs.

**Frontend Room**: Single migration (N -> N+1) in `DatabaseMigrations.kt`:
1. Recreate `concerts` table without `ticket_url`
2. Recreate `salas_concierto` table without `phone`/`website`, with new `description TEXT` column
3. Copy data from old tables, drop old tables, rename new tables

**Rollback**: Each PR is independently revertable. Domain record changes are pure value types with no state. Frontend Room migration requires a follow-up migration to undo.

## Open Questions

- [x] Jackson backwards compatibility: CONFIRMED -- `fail-on-unknown-properties=false` is set in `application.properties`
- [x] `ImportUseCase` quality detection references `phone`/`website`/`ticket_url`: MUST be updated to remove those checks
- [ ] Frontend Room schema version: current version number must be read from `DatabaseMigrations.kt` before writing migration code
