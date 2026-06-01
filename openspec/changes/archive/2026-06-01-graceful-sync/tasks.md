# Tasks: Graceful Sync — Save All, Mark Incomplete

## Review Workload Forecast

| Field | Value |
|-------|-------|
| Estimated changed lines | 350–450 |
| 400-line budget risk | Medium |
| Chained PRs recommended | Yes |
| Suggested split | PR 1 → Foundation (schema + domain + FieldSeverity + DataQuality write) · PR 2 → SyncUseCase partial-sala + severity classification · PR 3 → Adapter eligibility queries |
| Delivery strategy | ask-on-risk |
| Chain strategy | pending (decision needed) |

Decision needed before apply: Yes
Chained PRs recommended: Yes
Chain strategy: pending
400-line budget risk: Medium

### Suggested Work Units

| Unit | Goal | Likely PR | Notes |
|------|------|-----------|-------|
| 1 | Schema + FieldSeverity + DataQuality record + adapter write support | PR 1 | Base = main; additive only; all downstream units depend on this |
| 2 | SyncUseCase: partial sala creation + severity classification in buildQualityIssues + stub-artist severity | PR 2 | Base = PR 1 branch; pure write-path; tests mock ports |
| 3 | Adapter read eligibility filters (concerts, salas, artists) + integration tests | PR 3 | Base = PR 2 branch; read-path only; closes all spec scenarios |

---

## Phase 1: Foundation — Schema, Domain, FieldSeverity

- [x] 1.1 **[RED]** Write `DataQualityTest` assertion: `DataQuality.severity()` returns `"severe"` and `"non_severe"`. Confirm compile failure (field absent).
- [x] 1.2 **[GREEN]** Add `severity` field to `shared/src/main/java/com/rubenazo/buscaConciertos/domain/DataQuality.java` (position after `status`). Update all 8-arg constructors in existing tests to pass `"non_severe"` as the new arg.
- [x] 1.3 **[RED]** Write `FieldSeverityTest` in `shared/src/test/java/.../domain/FieldSeverityTest.java`: assert `FieldSeverity.of("sala","address") == SEVERE`, `of("sala","image_url") == NON_SEVERE`, `of("artist","genre") == SEVERE`, `of("unknown","anything") == NON_SEVERE`, `toDbValue()` returns correct strings.
- [x] 1.4 **[GREEN]** Create `shared/src/main/java/com/rubenazo/buscaConciertos/domain/FieldSeverity.java` with the enum + static REGISTRY map as specified in design.
- [x] 1.5 Update `api/src/main/resources/schema.sql`: add `severity TEXT NOT NULL DEFAULT 'non_severe'` column to `data_quality` DDL and add `CREATE INDEX IF NOT EXISTS idx_quality_severity ON data_quality(entity_type, severity, entity_id)`. Keep idempotent via `IF NOT EXISTS`.

---

## Phase 2: DataQuality Adapter — Severity Write Support

- [x] 2.1 **[RED]** In `DataQualitySqliteAdapterTest`, update `setUp()` DDL to include the `severity` column. Add test `saveAll_writesSeverityCorrectly`: insert two rows with mixed severities, assert `severity` column values in DB.
- [x] 2.2 Fix all existing `DataQualitySqliteAdapterTest` constructor calls for `DataQuality` to include `"non_severe"` as the severity arg.
- [x] 2.3 **[GREEN]** Update `DataQualitySqliteAdapter.saveAll()`: add `severity` to the INSERT column list, bind `issue.severity()` in the parameter array, and preserve upsert semantics. Update `ROW_MAPPER` to read the `severity` column.
- [x] 2.4 Update `DataQualitySqliteAdapter.findByStatus()`, `findByEntityTypeAndStatus()`, `findById()` SELECT lists to include `severity`.

---

## Phase 3: SyncUseCase — Severity Classification + Partial Sala

- [x] 3.1 **[RED]** In `SyncUseCaseTest`, add test `buildQualityIssues_assignsSeverityFromFieldSeverityMap`: call `buildQualityIssues()` with a sala missing `address` and an artist missing `genre`; assert returned `DataQuality` rows have `severity = "severe"`. Assert sala missing `image_url` gets `severity = "non_severe"`.
- [x] 3.2 **[GREEN]** Update `SyncUseCase.buildQualityIssues()` to call `FieldSeverity.of(entityType, field).toDbValue()` for every issue created. Update all `new DataQuality(...)` calls in that method to pass severity.
- [x] 3.3 **[RED]** In `SyncUseCaseTest`, add test `venueDetailFailure_createsPartialSalaAndConcert`: mock `venueScraperUseCase.scrapeByUrls` returning empty list for a URL that is in `newVenueUrls`; assert `salaWriter.upsert()` called with partial sala (name + province set, address/lat/lng null); assert `qualityWriter.saveAll()` receives severe rows for `address`, `lat`, `lng`; assert concert is persisted.
- [x] 3.4 **[GREEN]** In `SyncUseCase.doExecute()`, replace step 7's drop logic for missing venue IDs: add `createPartialSala(ScrapedConcert sc, Instant now)` method that builds a `SalaConcierto` from listing fields (id via `SlugUtils.venueId`, name, province, city; nulls for address/lat/lng/description/image_url/source_url). Call `salaWriter.upsert(partialSala)` before concert mapping so the FK is satisfied.
- [x] 3.5 **[RED]** Add test `stubArtist_getsSevereDataQualityForGenre`: after enrichment failure, verify `qualityWriter.saveAll()` receives a `DataQuality` row with `entity_type="artist"`, `field="genre"`, `severity="severe"` for the stub artist.
- [x] 3.6 **[GREEN]** In `buildQualityIssues()` (or where stub artists are processed), ensure stub artists (genre = null) generate a `"severe"` quality row for `genre` via `FieldSeverity.of("artist","genre")`.
- [x] 3.7 **[RED]** Add test `syncRunCounter_includesPartialSalaConcerts`: assert `syncRunPort.complete()` receives the count including concerts linked to partial salas.
- [x] 3.8 **[GREEN]** Verify `syncRunPort.complete()` counter uses `newConcerts.size()` after partial-sala concerts are added to the list (no separate counter needed if partial-sala concerts are pushed into `newConcerts`).

---

## Phase 4: Adapter Read — Eligibility Filtering

- [x] 4.1 **[RED]** In `ConcertSqliteAdapterTest`, add tests for each exclusion rule:
  - `findAll_excludesConcertWithSevereDataQuality`
  - `findAll_excludesConcertWhenSalaHasSevereDataQuality`
  - `findAll_excludesConcertWithNoArtistLink`
  - `findAll_includesConcertWhenAtLeastOneArtistIsClean`
  - `findModifiedAfter_appliesSameEligibilityFilters`
- [x] 4.2 **[GREEN]** Update `ConcertSqliteAdapter.findAll()` and `findModifiedAfter()` SQL to add the four NOT EXISTS / EXISTS subquery conditions from the design's concert eligibility SQL.
- [x] 4.3 **[RED]** In `SalaConciertoSqliteAdapterTest`, add tests:
  - `findAll_excludesSalaWithSevereDataQuality`
  - `findAll_includesSalaWithoutSevereDataQuality`
  - `findModifiedAfter_excludesSevere`
- [x] 4.4 **[GREEN]** Update `SalaConciertoSqliteAdapter.findAll()` and `findModifiedAfter()` to add `AND NOT EXISTS (SELECT 1 FROM data_quality dq WHERE dq.entity_type='sala' AND dq.entity_id=salas_concierto.id AND dq.severity='severe')`.
- [x] 4.5 **[RED]** In `ArtistSqliteAdapterTest`, add tests:
  - `findAll_excludesArtistWithSevereDataQuality`
  - `findAll_includesArtistWithNoSevereDataQuality`
  - `findModifiedAfter_excludesSevere`
- [x] 4.6 **[GREEN]** Update `ArtistSqliteAdapter.findAll()` and `findModifiedAfter()` to add the equivalent NOT EXISTS severe filter.
- [x] 4.7 **[RED]** Add integration test `PartialSalaEligibilityIntegrationTest`: upsert same partial sala twice, assert single row; then add severe row, query via `ConcertSqliteAdapter.findAll()`, assert concert excluded; remove severe row, assert concert visible.

---

## Phase 5: Fix Broken Existing Tests

- [x] 5.1 Update `DataQualityTest` constructor calls (8 args → 9 args) in `shared/src/test/java/...`.
- [x] 5.2 Update `DataQualityAdminApiTest`, `DataQualityIssueDtoTest`, `DataQualityUseCaseTest`, `DataQualityUseCaseApproveRejectTest`, `DataQualityIntegrationTest`, `EndpointIntegrationTest` — all `new DataQuality(...)` calls need the `severity` arg.
- [x] 5.3 Update `SyncUseCaseTest` existing tests that verify `qualityWriter.saveAll()` call args to pass `severity` in the expected `DataQuality` instances.
- [x] 5.4 Run `./gradlew test` from `conciertosBack/` — confirm all tests green before `sdd-apply` is marked complete.
