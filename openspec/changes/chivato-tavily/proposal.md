# Proposal: Chivato + Tavily Data Quality System

## Intent

Imported venue and artist data often has missing fields (phone, website, genre, etc.) that degrade the mobile app experience. This system detects gaps automatically after each import and enriches them via Tavily web search, surfacing suggestions for admin approval. Without it, data quality depends entirely on manual inspection of hundreds of records.

## Scope

### In Scope
- Synchronous missing-field detection after import (null/blank check on monitored fields)
- `DataQuality` domain record and SQLite persistence via existing `data_quality` table
- Async Tavily enrichment via `ApplicationEvent`, triggered post-import
- `TavilySearchPort` output port + `TavilySearchAdapter` (Spring `RestClient`)
- Admin endpoints: list quality issues, approve/reject suggestions
- Approval writes back to the source entity and bumps `sync_meta`
- Graceful degradation when `TAVILY_API_KEY` is absent (detection only, no enrichment)
- Per-import Tavily call cap (max ~20 calls) to respect free-tier limits

### Out of Scope
- Concert field enrichment via Tavily (price/ticketUrl/time are event-specific)
- Scheduled background re-scans or self-healing loops
- UI dashboard for quality management (admin uses REST endpoints directly)
- Tavily paid-tier features or advanced search depth
- Geocoding (lat/lng) from enriched addresses

## Capabilities

### New Capabilities
- `data-quality-detection`: Missing-field scanning engine, DataQuality domain, persistence port/adapter
- `tavily-enrichment`: Tavily REST integration, async event-driven enrichment pipeline
- `data-quality-admin`: Admin endpoints for listing issues and approving/rejecting suggestions

### Modified Capabilities
- None

## Approach

**Synchronous detection + async Tavily enrichment via ApplicationEvent** (Approach 1 from exploration).

1. After `ImportUseCase.importStagingData()` completes upserts, scan imported entities for null/blank monitored fields
2. Write `status='missing'` rows to `data_quality` table
3. Publish `DataQualityCheckEvent` with entity references
4. `DataQualityUseCase` listens (`@EventListener` + `@Async`), calls `TavilySearchPort` for enrichable fields (salas: phone/website/address; artists: website/genre)
5. Update `data_quality` rows to `status='auto_found'` with `suggested` value and `source` URL
6. Admin calls `GET /api/admin/quality` to review, `POST /api/admin/quality/{id}/approve` or `/reject`
7. Approval updates the source entity via its `*WritePort` and bumps `sync_meta.last_modified`

## Affected Areas

| Area | Impact | Hex Layer |
|------|--------|-----------|
| `shared/.../domain/DataQuality.java` | New | Domain |
| `shared/.../domain/TavilyResult.java` | New | Domain |
| `api/.../application/ports/out/DataQualityRepositoryPort.java` | New | Port (out) |
| `api/.../application/ports/out/DataQualityWritePort.java` | New | Port (out) |
| `api/.../application/ports/out/TavilySearchPort.java` | New | Port (out) |
| `api/.../application/ports/in/DataQualityInputPort.java` | New | Port (in) |
| `api/.../application/DataQualityUseCase.java` | New | Application |
| `api/.../adapters/out/DataQualitySqliteAdapter.java` | New | Adapter (out) |
| `api/.../adapters/out/TavilySearchAdapter.java` | New | Adapter (out) |
| `api/.../adapters/in/AdminApi.java` | Modified | Adapter (in) |
| `api/.../adapters/in/dto/DataQualityIssueDto.java` | New | Adapter (in) |
| `api/.../application/ImportUseCase.java` | Modified | Application |
| `api/src/main/resources/application.properties` | Modified | Config |

## Risks

| Risk | Likelihood | Mitigation |
|------|------------|------------|
| Tavily free-tier exhaustion (1000 calls/month) | Med | Cap at 20 calls per import; prioritize salas over artists; skip concerts |
| Silent `@Async` failures swallow Tavily errors | Med | Configure `AsyncUncaughtExceptionHandler`; log all failures |
| Missing `TAVILY_API_KEY` breaks startup | Low | Feature flag: detect-only mode when key absent; no `@ConditionalOnProperty` on detection |
| Approval write to entity without sync bump | Low | Explicit `SyncMetadataWritePort` call inside approve flow; test covers this |
| Tavily returns irrelevant results | Med | Filter by `score >= 0.7`; admin review gate prevents bad data from reaching clients |

## Rollback Plan

1. Revert the `ImportUseCase` hook (remove detection scan + event publish) — import returns to pre-Fase-4 behavior
2. `data_quality` table rows become inert (no code reads them) — no schema migration needed
3. Remove `@EnableAsync` config if no other async consumers exist
4. Admin endpoints removed — no client depends on them (admin-only)

## Dependencies

- `TAVILY_API_KEY` environment variable (free tier at tavily.com)
- `data_quality` table already exists in `schema.sql` — no migration required
- Spring `@EnableAsync` configuration (new, but no external dependency)

## Success Criteria

- [ ] Import with missing fields produces `data_quality` rows with `status='missing'`
- [ ] Tavily enrichment populates `suggested` + `source` for enrichable fields
- [ ] `GET /api/admin/quality` returns all pending issues filtered by status
- [ ] `POST /api/admin/quality/{id}/approve` writes value back to entity and bumps sync timestamp
- [ ] App starts and imports work normally when `TAVILY_API_KEY` is absent (graceful degradation)
- [ ] Tavily calls per import do not exceed configured cap
- [ ] All new code follows hexagonal naming conventions (`*Port`, `*UseCase`, `*Adapter`, `*Api`)
