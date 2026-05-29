# Tasks: Scraper Field Alignment

## Review Workload Forecast

| Field | Value |
|-------|-------|
| Estimated changed lines | ~500 (PR1 ~120 + PR2 ~180 + PR3 ~200) |
| 400-line budget risk | High |
| Chained PRs recommended | Yes |
| Suggested split | PR1 Domain+Price → PR2 Scraper → PR3 API+Frontend |
| Delivery strategy | ask-on-risk |
| Chain strategy | stacked-to-main |

Decision needed before apply: Yes
Chained PRs recommended: Yes
Chain strategy: stacked-to-main
400-line budget risk: High

### Suggested Work Units

| Unit | Goal | Likely PR | Notes |
|------|------|-----------|-------|
| 1 | Domain record reshape + price bugfix | PR1 | Base: main; ~120L; compiles independently |
| 2 | Scraper parser enhancements | PR2 | Base: PR1 branch; ~180L; depends on PR1 record shapes |
| 3 | API schema + DTOs + frontend Room migration | PR3 | Base: PR2 branch; ~200L; depends on PR2 staging output |

---

## PR1 — Domain + Price Bugfix (~120 lines)

### Phase 1: Shared Domain (failing tests first)

- [x] 1.1 **[RED]** Write failing test in `shared/.../TestFixtures.java` asserting `Concert` has no `ticketUrl` — compile error confirms field exists. Spec: concert-field-cleanup §ticketUrl removed.
- [x] 1.2 **[GREEN]** Remove `ticketUrl` from `shared/.../domain/Concert.java` record. Update all constructor call-sites. `./gradlew :shared:build` must pass.
- [x] 1.3 **[RED]** Write failing test asserting `SalaConcierto` has no `phone`/`website` and has `description`. Spec: sala-concierto-field-cleanup, venue-description-scraping §domain.
- [x] 1.4 **[GREEN]** Remove `phone`/`website`; add `description String` to `shared/.../domain/SalaConcierto.java` record. Update constructor.
- [x] 1.5 Update `shared/.../TestFixtures.java` factory methods to match new `Concert` and `SalaConcierto` shapes. All shared tests green.

### Phase 2: Scraper Domain (failing tests first)

- [x] 2.1 **[RED]** Write failing test asserting `ScrapedConcert` has no `ticketUrl`. Spec: concert-field-cleanup.
- [x] 2.2 **[GREEN]** Remove `ticketUrl` from `scraper/.../domain/ScrapedConcert.java`. Update constructor.
- [x] 2.3 **[RED]** Write failing test asserting `ScrapedVenue` has no `phone`/`website` and has `description`. Spec: sala-concierto-field-cleanup, venue-description-scraping.
- [x] 2.4 **[GREEN]** Remove `phone`/`website`; add `description String` to `scraper/.../domain/ScrapedVenue.java`. Update `toDomain()` to propagate `description`. `./gradlew :scraper:build` must pass.

### Phase 3: Price Bugfix in Use Cases (failing tests first)

- [x] 3.1 **[RED]** Write failing unit test for `InitialLoadUseCase`: given `ScrapedConcert.price()` = "12€", assert resulting `Concert.price()` = "12€" (mock ports). Spec: concert-field-cleanup §price passthrough.
- [x] 3.2 **[GREEN]** Fix `scraper/.../usecases/InitialLoadUseCase.java`: pass `sc.price()` instead of `null` in `Concert` constructor; remove `sc.ticketUrl()` argument.
- [x] 3.3 **[RED]** Write same failing test for `RecurringSyncUseCase`. Spec: concert-field-cleanup §price passthrough.
- [x] 3.4 **[GREEN]** Fix `scraper/.../usecases/RecurringSyncUseCase.java`: same price passthrough + ticketUrl removal.
- [x] 3.5 **[VERIFY]** `./gradlew :shared:test :scraper:test` — all green. PR1 ready.

---

## PR2 — Scraper Enhancements (~180 lines)

### Phase 4: New ArtistDetail Domain Record + Parser (failing tests first)

- [ ] 4.1 Create `scraper/.../domain/ArtistDetail.java` record: `ArtistDetail(String description, String imageUrl)`. No framework annotations.
- [ ] 4.2 **[RED]** Write failing test for `ArtistDetailParser.parse()`: given HTML with `<img itemprop="image" src="/doc/a/2023/a_russianred.jpg">`, assert `ArtistDetail.imageUrl()` = that URL. Spec: artist-photo-source §detail page has img.
- [ ] 4.3 **[RED]** Write failing test: given HTML with no `itemprop="image"`, assert `ArtistDetail.imageUrl()` is null. Spec: artist-photo-source §absent img.
- [ ] 4.4 **[GREEN]** Add `parse(String html, List<Discrepancy> discrepancies)` method to `scraper/.../parsers/ArtistDetailParser.java` returning `ArtistDetail`. Extract `img[itemprop="image"]` src and description. Keep `parseDescription()` delegating to `parse()`.

### Phase 5: VenueDetailParser Enhancements (failing tests first)

- [ ] 5.1 **[RED]** Write failing test: given HTML with `<div class="texto">Some text</div>`, assert `ScrapedVenue.description()` = "Some text". Spec: venue-description-scraping §parser extracts description.
- [ ] 5.2 **[RED]** Write failing test: given HTML without `div.texto`, assert `ScrapedVenue.description()` is null. Spec: venue-description-scraping §absent div.
- [ ] 5.3 **[GREEN]** Add `doc.selectFirst("div.texto")` description extraction to `scraper/.../parsers/VenueDetailParser.java`. Remove `phone`/`website` null-passing.
- [ ] 5.4 **[RED]** Write failing test for Stay22 fallback: no Google Maps iframe, HTML has `<script>lat: 40.4168 ... lng: -3.7038</script>`, assert lat=40.4168 lng=-3.7038. Spec: venue-latlng-fallback §Stay22 present.
- [ ] 5.5 **[RED]** Write failing test: both sources absent → lat=null, lng=null. Spec: venue-latlng-fallback §both fail.
- [ ] 5.6 **[RED]** Write failing test: Google Maps iframe present → Stay22 NOT consulted; lat/lng from Maps. Spec: venue-latlng-fallback §Google Maps primary.
- [ ] 5.7 **[GREEN]** Add private `parseStay22LatLng(Document)` method to `VenueDetailParser` using regex `lat:\s*(-?\d+\.\d+)` on `<script>` elements. Call only when Google Maps returns null.

### Phase 6: ConcertListParser + ArtistEnrichmentUseCase + StagingJsonWriterAdapter

- [ ] 6.1 **[RED]** Write failing test for `ConcertListParser`: parsed result has no `ticketUrl` (or field doesn't exist). Spec: concert-field-cleanup §ticketUrl removed.
- [ ] 6.2 **[GREEN]** Remove `a.comprarentradas` ticket URL parsing from `scraper/.../parsers/ConcertListParser.java`.
- [ ] 6.3 **[RED]** Write failing test for `ArtistEnrichmentUseCase`: asserts stored `Artist.imageUrl` equals `ArtistDetail.imageUrl()` from detail page, NOT `concert.imageUrl()`. Spec: artist-photo-source §enrichment uses detail image.
- [ ] 6.4 **[GREEN]** Update `scraper/.../usecases/ArtistEnrichmentUseCase.java` to use `ArtistDetail.imageUrl()` for `Artist.imageUrl`.
- [ ] 6.5 **[GREEN]** Update `scraper/.../adapters/out/StagingJsonWriterAdapter.java`: remove `ticketUrl` from concertToMap; remove `phone`/`website` from salaToMap; add `description` to salaToMap.
- [ ] 6.6 **[VERIFY]** `./gradlew :scraper:test` — all green. PR2 ready.

---

## PR3 — API + Frontend (~200 lines)

### Phase 7: Backend Schema + Staging DTOs (failing tests first)

- [x] 7.1 **[RED]** Write failing integration test for `SalaConciertoSqliteAdapter`: upsert venue with `description`, query back, assert `description` present; assert no `phone`/`website` columns. Spec: venue-description-scraping §API returns description, sala-concierto-field-cleanup §SQLite.
- [x] 7.2 **[RED]** Write failing integration test for `ConcertSqliteAdapter`: upsert concert, query back, assert no `ticket_url` column. Spec: concert-field-cleanup §ticketUrl removed from SQLite.
- [x] 7.3 **[GREEN]** Update `api/.../resources/schema.sql`: remove `ticket_url` from concerts table; remove `phone`/`website` from salas table; add `description TEXT` to salas table.
- [x] 7.4 **[GREEN]** Update `api/.../sqlite/ConcertSqliteAdapter.java`: remove `ticket_url` from SQL queries, ROW_MAPPER, and upsert.
- [x] 7.5 **[GREEN]** Update `api/.../sqlite/SalaConciertoSqliteAdapter.java`: remove `phone`/`website`; add `description` to queries, ROW_MAPPER, upsert, and ALLOWED_FIELDS.
- [x] 7.6 **[RED]** Write failing test for `StagingFileAdapter` backwards compat: old staging JSON with `ticketUrl`/`phone`/`website` fields deserializes without error. Spec: concert-field-cleanup §old staging JSON, sala-concierto-field-cleanup §old staging JSON.
- [x] 7.7 **[GREEN]** Update `api/.../staging/StagingConcertDataDto.java`: remove `ticketUrl` from inner record and `toDomain()`.
- [x] 7.8 **[GREEN]** Update `api/.../staging/StagingSalaDto.java`: remove `phone`/`website`; add `description`; update `toDomain()`.

### Phase 8: API DTOs + ImportUseCase Quality Checks

- [x] 8.1 **[GREEN]** Update `api/.../dto/ConcertDto.java`: remove `ticketUrl` field and `from()` mapping. Spec: concert-field-cleanup §GET response has no ticketUrl.
- [x] 8.2 **[GREEN]** Update `api/.../dto/SalaConciertoDto.java`: remove `phone`/`website`; add `description`. Spec: sala-concierto-field-cleanup §GET response, venue-description-scraping §API returns description.
- [x] 8.3 **[RED]** Write failing test for `ImportUseCase` quality detection: assert no quality issues flagged for `phone`/`website`/`ticket_url`. Spec: concert-field-cleanup, sala-concierto-field-cleanup (data quality guard).
- [x] 8.4 **[GREEN]** Update `api/.../application/ImportUseCase.java`: remove `phone`/`website`/`ticketUrl` from `MONITORED_FIELDS` and quality detection logic.
- [x] 8.5 **[VERIFY]** `./gradlew :api:test` — all green.

### Phase 9: Frontend KMP Models + Room Migration

- [x] 9.1 Read current Room schema version from frontend `DatabaseMigrations.kt`. Determine N+1 version number.
- [x] 9.2 Update KMP `SalaConciertoDto.kt`: remove `phone`/`website`; add `description` (nullable). Confirm `@JsonIgnoreProperties` is present. Spec: sala-concierto-field-cleanup §frontend, venue-description-scraping §frontend.
- [x] 9.3 Update KMP `ConcertDto.kt`: remove `ticketUrl`. Spec: concert-field-cleanup §frontend.
- [x] 9.4 Update KMP `SalaConcierto` domain model: remove `phone`/`website`; add `description`.
- [x] 9.5 Update KMP `SalaConciertoEntity` (Room entity): remove `phone`/`website`; add `description TEXT nullable`.
- [x] 9.6 Update KMP `Mappers.kt`: align `SalaConciertoDto → SalaConciertoEntity → SalaConcierto` chain for new/removed fields.
- [x] 9.7 Update KMP DAO(s) referencing `phone`/`website` on salas, `ticket_url` on concerts.
- [x] 9.8 Write Room migration (version N → N+1) in `DatabaseMigrations.kt`: recreate `concerts` table without `ticket_url`; recreate `salas_concierto` table without `phone`/`website`, with `description TEXT`. Copy data, drop old tables, rename new. Spec: venue-description-scraping §Room migration, sala-concierto-field-cleanup §Room migration.
- [x] 9.9 Remove ENTRADAS UI block from `ConcertDetailScreen`. Spec: concert-field-cleanup §frontend has no ENTRADAS block.
- [x] 9.10 **[VERIFY]** Frontend builds and Room migration runs without crash. `./gradlew build` full pass.
