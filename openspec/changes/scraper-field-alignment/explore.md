# Exploration: scraper-field-alignment

## Context

The user has a scraping instructions document (`openspec/Instrucciones para el scraping de la pag.md` in the parent workspace) that describes how to scrape conciertos.club. The current scraper implementation diverges from these instructions in several ways, and some fields need cleanup.

## Current State

### Scraper Stack
- Java 21, Spring Boot 3.3 (CLI mode), Jsoup 1.18.1
- Output: staging JSON files → consumed by api import → SQLite
- Modules: `shared` (domain), `scraper` (Jsoup parsers), `api` (REST + SQLite)

### Frontend Stack
- Kotlin Multiplatform + Jetpack Compose Multiplatform
- Room for local SQLite on Android
- Consumes API responses and maps: DTO → Entity → Domain

## 7 Changes Requested

### 1. BUG: Price scraped but dropped
- `ConcertListParser` correctly scrapes `span.precio` into `ScrapedConcert.price`
- `InitialLoadUseCase:106` and `RecurringSyncUseCase:126` pass `null` instead of `sc.price()` when building `Concert`
- Domain `Concert.price` is already `String` — just needs the value passed through

### 2. Artist photo from detail page (not listing thumbnail)
- Currently: `ScrapedArtist.imageUrl` = thumbnail from listing (`/doc/ap/2023/a_russianred_p.jpg`)
- Should be: full photo from artist detail page (`img[itemprop="image"]` → `/doc/a/2023/a_russianred.jpg`)
- `ArtistDetailParser` already visits the concert detail page for description — just needs to also extract the image
- `ArtistEnrichmentUseCase:86` uses `concert.imageUrl()` — should use the detail page image

### 3. Add venue description
- `VenueDetailParser` does NOT extract `div.texto` (venue description)
- `ScrapedVenue` has no `description` field
- `SalaConcierto` (shared domain) has no `description` field
- Need to add through entire stack: domain → scraper → API DTO → SQLite adapter → schema → staging → frontend

### 4. Lat/Lng fallback with Stay22
- Current: Google Maps iframe `?q=lat,lng` parsing
- Fallback needed: Stay22 widget script with `lat:` and `lng:` JS variables
- Only use Stay22 if Google Maps extraction fails

### 5. Remove ticketUrl from Concert
- **BREAKING for frontend**: `ConcertDetailScreen.kt:224` renders "ENTRADAS" section when `ticketUrl != null`
- Remove from: `Concert` domain, `ScrapedConcert`, `ConcertListParser`, both use cases, `ConcertDto`, `ConcertSqliteAdapter`, `StagingConcertDataDto`, `StagingJsonWriterAdapter`, `schema.sql`
- Frontend: `ConcertDto.kt`, `ConcertEntity.kt`, `Concert.kt`, `Mappers.kt`, `ConcertDao.kt` (5 SQL queries), `ConcertDetailScreen.kt`, `DatabaseMigrations.kt` (new migration)

### 6. Keep website on Artist (internal, not displayed)
- No changes needed — already stored but not shown

### 7. Remove phone and website from SalaConcierto
- Neither field is displayed in the frontend — safe to remove
- Remove from: `SalaConcierto` domain, `ScrapedVenue`, `VenueDetailParser`, `SalaConciertoSqliteAdapter`, `SalaConciertoDto`, `StagingSalaDto`, `StagingJsonWriterAdapter`, `schema.sql`
- Frontend: `SalaConciertoDto.kt`, `SalaConciertoEntity.kt`, `SalaConcierto.kt`, `Mappers.kt`, `SalaConciertoDao.kt`, `DatabaseMigrations.kt`

## File Impact Summary

### Backend (~25 production files + ~15 test files)

**shared module** (domain):
- `Concert.java` — remove `ticketUrl`
- `SalaConcierto.java` — remove `phone`, `website`; add `description`
- `Artist.java` — no changes
- `TestFixtures.java` — update all builders

**scraper module**:
- `ScrapedConcert.java` — remove `ticketUrl`
- `ScrapedVenue.java` — remove `phone`, `website`; add `description`
- `ConcertListParser.java` — remove ticketUrl parsing
- `ArtistDetailParser.java` — add `parseImageUrl()` method
- `VenueDetailParser.java` — add description extraction, add Stay22 lat/lng fallback, remove phone/website nulls
- `ArtistEnrichmentUseCase.java` — use detail page image
- `InitialLoadUseCase.java` — pass `sc.price()`, remove `sc.ticketUrl()`
- `RecurringSyncUseCase.java` — same
- `StagingJsonWriterAdapter.java` — update all 3 map methods

**api module**:
- `schema.sql` — remove `ticket_url` from concerts, remove `phone`/`website` from salas, add `description` to salas
- `ConcertDto.java` — remove `ticketUrl`
- `SalaConciertoDto.java` — remove `phone`/`website`, add `description`
- `ConcertSqliteAdapter.java` — update queries, ROW_MAPPER, upsert
- `SalaConciertoSqliteAdapter.java` — update queries, ROW_MAPPER, upsert, ALLOWED_FIELDS
- `StagingConcertDataDto.java` — remove `ticketUrl`
- `StagingSalaDto.java` — remove `phone`/`website`, add `description`
- `StagingJsonWriterAdapter.java` — already in scraper list above
- All corresponding test files

### Frontend (~12 files)
- DTOs: `ConcertDto.kt`, `SalaConciertoDto.kt`
- Entities: `ConcertEntity.kt`, `SalaConciertoEntity.kt`
- Domain: `Concert.kt`, `SalaConcierto.kt`
- Mappers: `Mappers.kt`
- DAOs: `ConcertDao.kt`, `SalaConciertoDao.kt`
- UI: `ConcertDetailScreen.kt` (remove ENTRADAS block)
- Migrations: `DatabaseMigrations.kt` (new migration)

## Risks

1. **Room migration**: Frontend needs a new Room migration to drop/add columns. If not done, the app crashes on update.
2. **Staging JSON backwards compatibility**: If old staging files exist with `ticketUrl`/`phone`/`website`, the import must handle their absence gracefully.
3. **Stay22 script parsing**: JS variable extraction from raw HTML is fragile — regex-based, may break if the site changes widget format.
