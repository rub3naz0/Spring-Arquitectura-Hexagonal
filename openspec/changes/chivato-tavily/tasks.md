# Tasks: Chivato + Tavily Data Quality System

## Review Workload Forecast

| Field | Value |
|-------|-------|
| Estimated changed lines | 800–1100 |
| 400-line budget risk | High |
| Chained PRs recommended | Yes |
| Suggested split | PR 1: Foundation + Detection → PR 2: Enrichment → PR 3: Admin endpoints |
| Delivery strategy | ask-on-risk |
| Chain strategy | pending |

Decision needed before apply: Yes
Chained PRs recommended: Yes
Chain strategy: pending
400-line budget risk: High

### Suggested Work Units

| Unit | Goal | Likely PR | Notes |
|------|------|-----------|-------|
| 1 | Domain records, ports, SQLite adapter, DB schema, detection in ImportUseCase | PR 1 | Self-contained; detection runs without Tavily; all 7 detection scenarios pass |
| 2 | AsyncConfig, event, TavilySearchPort + adapters, enrichment in DataQualityUseCase | PR 2 | Depends on PR 1 ports; all 9 enrichment scenarios pass |
| 3 | DataQualityAdminApi, DataQualityIssueDto, updateField on write ports/adapters | PR 3 | Depends on PR 1 + PR 2; all 11 admin scenarios pass |

---

## Phase 1: Foundation — Shared Domain + DB Schema

- [x] 1.1 **[RED]** Write `shared/src/test/.../domain/DataQualityTest.java` — assert pure record, no annotations, all 8 fields (id, entityType, entityId, field, status, suggested, source, updatedAt). Covers spec scenario: "Domain record is a pure Java record".
- [x] 1.2 **[GREEN]** Create `shared/src/main/.../domain/DataQuality.java` — pure Java record, no Spring/Jackson imports.
- [x] 1.3 **[RED]** Write `shared/src/test/.../domain/TavilyResultTest.java` — assert pure record, fields: title, url, content, score.
- [x] 1.4 **[GREEN]** Create `shared/src/main/.../domain/TavilyResult.java` — pure Java record in shared/.
- [x] 1.5 Add `data_quality` table DDL to `api/src/main/resources/schema.sql` — already existed.

## Phase 2: Output Ports + Input Port

- [x] 2.1 Create `api/src/main/java/.../application/ports/out/DataQualityRepositoryPort.java` — `findByStatus(String)`, `findByEntityTypeAndStatus(String, String)`, `findById(Long)`.
- [x] 2.2 Create `api/src/main/java/.../application/ports/out/DataQualityWritePort.java` — `saveAll(List)`, `updateSuggestion(Long, String, String, String, Instant)`, `updateStatus(Long, String, Instant)`.
- [x] 2.3 Create `api/src/main/java/.../application/ports/out/TavilySearchPort.java` — `List<TavilyResult> search(String query)`.
- [x] 2.4 Create `api/src/main/java/.../application/ports/in/DataQualityInputPort.java` — `listIssues(String status)`, `approve(Long id)`, `reject(Long id)`.
- [x] 2.5 **[Modify]** Add `void updateField(String id, String field, String value, Instant updatedAt)` to `api/src/main/java/.../application/ports/out/ArtistWritePort.java`.
- [x] 2.6 **[Modify]** Add `void updateField(String id, String field, String value, Instant updatedAt)` to `api/src/main/java/.../application/ports/out/SalaConciertoWritePort.java`.

## Phase 3: SQLite Adapter for DataQuality

- [x] 3.1 **[RED]** Write `api/src/test/.../adapters/out/sqlite/DataQualitySqliteAdapterTest.java` — test `saveAll` inserts a row; test re-upsert of missing updates; test approved row not overwritten. Covers scenarios: "Adapter stores a detection row", "Re-import of still-missing field", "Re-import after approval must not revert".
- [x] 3.2 **[GREEN]** Create `api/src/main/java/.../adapters/out/sqlite/DataQualitySqliteAdapter.java` — implements both `DataQualityRepositoryPort` and `DataQualityWritePort`; uses JdbcTemplate; `saveAll` uses ON CONFLICT with CASE guard for approved/rejected rows.
- [x] 3.3 **[RED]** Add to `DataQualitySqliteAdapterTest`: test `findByStatus` returns correct rows; test `findById` returns Optional correctly.
- [x] 3.4 **[GREEN]** Implement `findByStatus`, `findByEntityTypeAndStatus`, `findById` in `DataQualitySqliteAdapter`.

## Phase 4: updateField on Existing SQLite Adapters

- [x] 4.1 **[RED]** Add to `api/src/test/.../adapters/out/sqlite/ArtistSqliteAdapterWriteTest.java` — test `updateField("genre", value)` writes to artists table.
- [x] 4.2 **[GREEN]** Implement `updateField` in `api/src/main/java/.../adapters/out/sqlite/ArtistSqliteAdapter.java`.
- [x] 4.3 **[RED]** Add to `api/src/test/.../adapters/out/sqlite/SalaConciertoSqliteAdapterWriteTest.java` — same pattern as 4.1 for salas.
- [x] 4.4 **[GREEN]** Implement `updateField` in `api/src/main/java/.../adapters/out/sqlite/SalaConciertoSqliteAdapter.java`.

## Phase 5: Detection in ImportUseCase (PR 1 close)

- [x] 5.1 **[RED]** Add detection scenarios to `api/src/test/.../application/ImportUseCaseTest.java` — mock `DataQualityWritePort`; verify `saveAll` called for null artist genre; verify NOT called (or called with empty list) for fully populated entity. Covers scenarios: "Import produces missing fields", "Fully populated entity generates no rows".
- [x] 5.2 **[RED]** Add to `ImportUseCaseTest`: detection exception does not abort import; assert import result still returned when detection throws. Covers scenario: "Detection error does not abort import".
- [x] 5.3 **[GREEN]** Modify `api/src/main/java/.../application/ImportUseCase.java` — inject `DataQualityWritePort` and `ApplicationEventPublisher`; add post-upsert scan loop; wrap detection in try/catch with WARN log; publish `DataQualityCheckEvent`.
- [x] 5.4 **[GREEN]** Modify `api/src/main/java/.../application/ImportResult.java` — add `qualityIssuesFound` field.
- [x] 5.5 Create `api/src/main/java/.../application/DataQualityCheckEvent.java` — record with `List<String> salaIds`, `List<String> artistIds`.
- [x] 5.6 Add `app.tavily.api-key` and `app.tavily.max-calls-per-import=20` to `api/src/main/resources/application.properties`.

---

## Phase 6: AsyncConfig + Tavily Adapters (PR 2 start)

- [x] 6.1 Create `api/src/main/java/.../config/AsyncConfig.java` — `@EnableAsync(proxyTargetClass=true)`; `AsyncUncaughtExceptionHandler` logs at ERROR level.
- [x] 6.2 **[RED]** Write `api/src/test/.../adapters/out/tavily/TavilySearchAdapterTest.java` — use WireMock; assert POST to `https://api.tavily.com/search` with `Authorization: Bearer tvly-{key}`; assert returned `TavilyResult` list has url and score. Covers scenario: "Adapter calls Tavily REST endpoint".
- [x] 6.3 **[GREEN]** Create `api/src/main/java/.../adapters/out/tavily/TavilySearchAdapter.java` — implements `TavilySearchPort`; uses `RestClient`; registered via `TavilyConfig` when api-key is non-blank.
- [x] 6.4 Create `api/src/main/java/.../adapters/out/tavily/TavilyNoOpAdapter.java` — implements `TavilySearchPort`; returns empty list; registered via `TavilyConfig` when api-key is absent/blank; logs INFO on each call.

## Phase 7: Enrichment Use Case

- [x] 7.1 **[RED]** Write `api/src/test/.../application/DataQualityUseCaseTest.java` — mock `TavilySearchPort` and `DataQualityWritePort`; assert enrichment skipped for concert rows; assert `updateSuggestion` called with status='auto_found' when score >= 0.7; assert row stays 'missing' when score < 0.7. Covers scenarios: "Concert missing field is detected but not enriched", "High-score result triggers auto_found", "Low-score results are discarded".
- [x] 7.2 **[RED]** Add to `DataQualityUseCaseTest`: assert max N calls made when cap < total rows; verify salas prioritized over artists. Covers scenarios: "Cap prevents over-calling Tavily", "Cap is configurable".
- [x] 7.3 **[RED]** Add to `DataQualityUseCaseTest`: when API key absent (no-op adapter), zero calls and INFO log. Covers scenarios: "App starts without API key", "Enrichment skipped without API key".
- [x] 7.4 **[GREEN]** Modify `api/src/main/java/.../application/DataQualityUseCase.java` — `@Service`; `@EventListener` + `@Async` on `onDataQualityCheck`; implements `DataQualityInputPort`; enforces call cap from `app.tavily.max-calls-per-import`; score filter >= 0.7.
- [x] 7.5 **[RED]** Add to `DataQualityUseCaseTest`: Tavily 5xx causes ERROR log; application continues. Covers scenario: "Tavily HTTP failure does not crash the app".

---

## Phase 8: Admin Endpoints (PR 3 start)

- [ ] 8.1 **[RED]** Write `api/src/test/.../adapters/in/dto/DataQualityIssueDtoTest.java` — assert `from()` maps all fields; assert JSON keys are camelCase. Covers scenario: "DTO serializes correctly".
- [ ] 8.2 **[GREEN]** Create `api/src/main/java/.../adapters/in/dto/DataQualityIssueDto.java` — Java record; `static from(DataQuality)`; no Jackson annotations.
- [ ] 8.3 **[RED]** Write `api/src/test/.../adapters/in/DataQualityAdminApiTest.java` (`@WebMvcTest`):
  - GET /api/admin/quality → 200 + all rows. Covers "List all pending issues".
  - GET /api/admin/quality?status=auto_found → 200 + filtered rows. Covers "Filter by status".
  - GET /api/admin/quality?status=invalid_value → 400. Covers "Unknown status value".
  - POST /api/admin/quality/1/approve → 200 + entity updated + sync bumped. Covers "Approve a sala phone suggestion", "Approve an artist genre suggestion".
  - POST /api/admin/quality/999/approve → 404. Covers "Approve non-existent row".
  - POST /api/admin/quality/2/approve (already approved) → 409. Covers "Re-approve already approved row".
  - POST /api/admin/quality/3/reject → 200 + row rejected + entity unchanged. Covers "Reject a suggestion".
  - POST /api/admin/quality/888/reject → 404. Covers "Reject non-existent row".
  - Approve triggers sync bump even if entity value unchanged. Covers "Sync bump fires even if entity value was already correct".
- [ ] 8.4 **[GREEN]** Create `api/src/main/java/.../adapters/in/DataQualityAdminApi.java` — `@RestController`; three endpoints; delegates to `DataQualityInputPort`; unknown status → `ResponseStatusException(400)`; missing id → `ResponseStatusException(404)`; already approved/rejected → `ResponseStatusException(409)`.
- [ ] 8.5 **[GREEN]** Wire approve flow in `DataQualityUseCase.approve()` — read row, call `*WritePort.updateField`, call `SyncMetadataWritePort.updateLastModified`, call `DataQualityWritePort.updateStatus('approved')`.
- [ ] 8.6 **[GREEN]** Wire reject flow in `DataQualityUseCase.reject()` — read row, call `DataQualityWritePort.updateStatus('rejected')`; no entity or sync write.
- [ ] 8.7 **[RED]** Write `api/src/test/.../application/DataQualityUseCaseApproveRejectTest.java` — unit-test approve writes entity + bumps sync; reject does not touch entity or sync; 404 on missing id; 409 on already-approved or already-rejected.

## Phase 9: Wiring + Smoke Test

- [ ] 9.1 Register `DataQualityUseCase`, `DataQualitySqliteAdapter`, `TavilySearchAdapter`, `TavilyNoOpAdapter` as Spring beans (confirm `@Service`/`@Component` annotations present; no XML/explicit config needed).
- [ ] 9.2 **[RED]** Add to `api/src/test/.../EndpointIntegrationTest.java` (or create `DataQualityIntegrationTest.java`) — full Spring context; import batch with missing fields → check `data_quality` table; `GET /api/admin/quality` returns rows; `POST /api/admin/quality/{id}/approve` updates entity and bumps sync_meta. Covers scenario: "Import response is not delayed by Tavily calls" (stub Tavily with no-op).
- [ ] 9.3 Run `./gradlew test` — all 27 scenarios green; no regressions in existing tests.
