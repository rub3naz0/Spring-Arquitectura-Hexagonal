# Design: Chivato + Tavily Data Quality System

## Technical Approach

Synchronous missing-field detection inside `ImportUseCase` after upsert loops, followed by async Tavily enrichment via `ApplicationEventPublisher` + `@Async`. Admin approval writes back to entities through existing `*WritePort` interfaces and bumps `sync_meta`. All new components follow the established hexagonal naming and layering conventions exactly.

## Architecture Decisions

### Decision: Event-driven async enrichment vs. inline Tavily calls

| Option | Tradeoff | Decision |
|--------|----------|----------|
| `ApplicationEvent` + `@Async` listener | Decouples enrichment from import transaction; import stays fast; requires `@EnableAsync` config | **Chosen** |
| Inline Tavily in `importStagingData()` | Simple; blocks import 15-30s for N entities; no retry isolation | Rejected |
| Separate `/enrich` endpoint | Full operator control; defeats automation goal | Rejected |
| `@Scheduled` background job | Self-healing; overkill for current scale; harder to trace | Rejected |

**Rationale**: The import endpoint must return quickly. Tavily calls are 500ms-2s each and may fail. Event decoupling keeps the import transaction boundary clean while allowing independent retry and error handling for enrichment.

### Decision: Single adapter class for DataQuality read + write

| Option | Tradeoff | Decision |
|--------|----------|----------|
| `DataQualitySqliteAdapter implements DataQualityRepositoryPort, DataQualityWritePort` | Matches existing pattern (`ArtistSqliteAdapter`, `SalaConciertoSqliteAdapter`) | **Chosen** |
| Separate read/write adapter classes | Violates established project convention; no benefit at this scale | Rejected |

**Rationale**: Every existing SQLite adapter implements both its read and write port in a single `@Component`. Follow the pattern.

### Decision: Tavily graceful degradation via `@ConditionalOnProperty`

| Option | Tradeoff | Decision |
|--------|----------|----------|
| `@ConditionalOnProperty("app.tavily.api-key")` on `TavilySearchAdapter` + no-op fallback bean | App starts without key; detection works; enrichment silently skipped | **Chosen** |
| Fail-fast on missing key | Breaks startup in non-enrichment environments (dev, test) | Rejected |
| Runtime null check in use case | Leaks infrastructure concern into application layer | Rejected |

**Rationale**: The detection subsystem (missing-field scan) has value without Tavily. A conditional bean keeps infrastructure concerns in the adapter layer. The `DataQualityUseCase` depends on `Optional<TavilySearchPort>` or a no-op implementation; it never checks for API keys.

### Decision: Approval writes to source entity via existing `*WritePort` + field-level update

| Option | Tradeoff | Decision |
|--------|----------|----------|
| Add `updateField(id, field, value, updatedAt)` to `ArtistWritePort` / `SalaConciertoWritePort` | Targeted update; avoids full-entity reconstruction; needs new port method | **Chosen** |
| Read full entity, reconstruct with approved value, call `upsert()` | Uses existing port method; reads before write; wasteful | Rejected |

**Rationale**: Approval modifies a single field. Reading the full entity just to rewrite it with one changed value is wasteful and error-prone (stale data risk). A `updateField` method maps directly to `UPDATE artists SET {field} = ? WHERE id = ?`.

### Decision: Tavily call cap via configuration property

| Option | Tradeoff | Decision |
|--------|----------|----------|
| `app.tavily.max-calls-per-import=20` in `application.properties` | Configurable; respects free-tier; simple counter in use case | **Chosen** |
| Hardcoded limit | Not configurable per environment | Rejected |
| Token bucket / rate limiter | Overkill for batch-per-import usage pattern | Rejected |

## Data Flow

```
POST /api/admin/import
        |
        v
  ImportUseCase.importStagingData()
        |
  1. Upsert salas, artists, concerts (existing)
  2. Scan imported entities for null/blank monitored fields
  3. Batch INSERT status='missing' rows into data_quality
  4. Publish DataQualityCheckEvent(entityRefs)
  5. Return ImportResult (sync, fast)
        |
        v  (async, @EventListener)
  DataQualityUseCase.onDataQualityCheck(event)
        |
  6. Read 'missing' rows from DataQualityRepositoryPort
  7. For each (up to cap): call TavilySearchPort.search(query)
  8. Parse results, extract field values
  9. Update data_quality: status='auto_found', suggested=value, source=url
        |
        v  (admin, later)
  GET  /api/admin/quality?status=auto_found
  POST /api/admin/quality/{id}/approve
        |
  10. Read DataQuality row
  11. Call *WritePort.updateField(entityId, field, value, now)
  12. Update data_quality: status='approved'
  13. Call SyncMetadataWritePort.updateLastModified(resource, now)
```

## File Changes

| File | Action | Description |
|------|--------|-------------|
| `shared/.../domain/DataQuality.java` | Create | Domain record: id, entityType, entityId, field, status, suggested, source, updatedAt |
| `shared/.../domain/TavilyResult.java` | Create | Domain record: title, url, content, score |
| `api/.../application/ports/out/DataQualityRepositoryPort.java` | Create | Read port: findByStatus, findByEntityTypeAndStatus |
| `api/.../application/ports/out/DataQualityWritePort.java` | Create | Write port: saveAll, updateStatus |
| `api/.../application/ports/out/TavilySearchPort.java` | Create | Output port: search(query) returns List of TavilyResult |
| `api/.../application/ports/in/DataQualityInputPort.java` | Create | Input port: listIssues, approve, reject |
| `api/.../application/DataQualityUseCase.java` | Create | Detection logic + async enrichment listener + admin operations |
| `api/.../application/DataQualityCheckEvent.java` | Create | ApplicationEvent carrying entity references for async processing |
| `api/.../adapters/out/sqlite/DataQualitySqliteAdapter.java` | Create | Implements both DataQuality ports via JdbcTemplate |
| `api/.../adapters/out/tavily/TavilySearchAdapter.java` | Create | RestClient-based Tavily API integration, `@ConditionalOnProperty` |
| `api/.../adapters/out/tavily/TavilyNoOpAdapter.java` | Create | No-op fallback when API key absent |
| `api/.../adapters/in/DataQualityAdminApi.java` | Create | REST endpoints: GET /quality, POST /quality/{id}/approve, POST /quality/{id}/reject |
| `api/.../adapters/in/dto/DataQualityIssueDto.java` | Create | Response DTO with `static from(DataQuality)` factory |
| `api/.../application/ImportUseCase.java` | Modify | Add detection scan after upserts + publish event |
| `api/.../application/ImportResult.java` | Modify | Add `qualityIssuesFound` field |
| `api/.../application/ports/out/ArtistWritePort.java` | Modify | Add `updateField(id, field, value, updatedAt)` |
| `api/.../application/ports/out/SalaConciertoWritePort.java` | Modify | Add `updateField(id, field, value, updatedAt)` |
| `api/.../adapters/out/sqlite/ArtistSqliteAdapter.java` | Modify | Implement `updateField` |
| `api/.../adapters/out/sqlite/SalaConciertoSqliteAdapter.java` | Modify | Implement `updateField` |
| `api/src/main/resources/application.properties` | Modify | Add `app.tavily.*` properties |
| `api/.../config/AsyncConfig.java` | Create | `@EnableAsync` + `AsyncUncaughtExceptionHandler` |

## Interfaces / Contracts

```java
// --- Domain (shared/) ---

public record DataQuality(
    Long id, String entityType, String entityId,
    String field, String status,  // missing | auto_found | approved | rejected
    String suggested, String source, Instant updatedAt
) {}

public record TavilyResult(String title, String url, String content, double score) {}

// --- Output Ports ---

public interface DataQualityRepositoryPort {
    List<DataQuality> findByStatus(String status);
    List<DataQuality> findByEntityTypeAndStatus(String entityType, String status);
    Optional<DataQuality> findById(Long id);
}

public interface DataQualityWritePort {
    void saveAll(List<DataQuality> issues);
    void updateSuggestion(Long id, String status, String suggested, String source, Instant updatedAt);
    void updateStatus(Long id, String status, Instant updatedAt);
}

public interface TavilySearchPort {
    List<TavilyResult> search(String query);
}

// --- Input Port ---

public interface DataQualityInputPort {
    List<DataQuality> listIssues(String status);
    void approve(Long id);
    void reject(Long id);
}

// --- Event ---

public record DataQualityCheckEvent(
    List<String> salaIds,
    List<String> artistIds
) {}

// --- Modified ports: new method ---
// ArtistWritePort: void updateField(String id, String field, String value, Instant updatedAt);
// SalaConciertoWritePort: void updateField(String id, String field, String value, Instant updatedAt);
```

## Testing Strategy

| Layer | What to Test | Approach |
|-------|-------------|----------|
| Unit | `DataQualityUseCase` detection logic (null/blank scan) | Mock ports; verify correct `saveAll` calls per entity |
| Unit | `DataQualityUseCase` enrichment logic (Tavily result parsing) | Mock `TavilySearchPort`; verify `updateSuggestion` calls |
| Unit | `DataQualityUseCase` approve/reject flow | Mock read + write ports; verify entity update + sync bump |
| Unit | `DataQualityUseCase` Tavily call cap enforcement | Mock port; verify max N calls |
| Integration | `DataQualitySqliteAdapter` CRUD | In-memory SQLite; verify saveAll, findByStatus, updateStatus |
| Integration | `TavilySearchAdapter` HTTP call | WireMock stub; verify request shape + response parsing |
| Integration | `DataQualityAdminApi` endpoints | `@WebMvcTest`; verify 200/400/404 responses |
| Integration | Import + detection flow end-to-end | Full Spring context; verify data_quality rows created after import |

## Migration / Rollout

No migration required. The `data_quality` table already exists in `schema.sql`. New properties in `application.properties` use safe defaults (enrichment disabled when key absent).

## Open Questions

- [ ] Tavily result parsing heuristics: how to extract a phone number or website from free-text `content` field (regex vs. simple URL detection). Decide during implementation based on real Tavily responses.
- [ ] Whether `updateField` should validate the field name against an allowed list at the port level or the use case level. Recommend use case level to keep ports infrastructure-agnostic.
