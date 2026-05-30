# Design: Unify Scraper and API into Single Deployable

## Technical Approach

Convert `scraper/` from a standalone Spring Boot app to a `java-library` Gradle module. The api module absorbs scraper as a dependency, wires its beans via `@ComponentScan`, and replaces the InitialLoad/RecurringSync/Import pipeline with a single `SyncUseCase` orchestrated through `POST /api/admin/sync`. Staging files are eliminated entirely -- scraped domain objects flow directly into the existing SQLite write ports.

## Architecture Decisions

### Decision: ComponentScan vs explicit @Import for scraper beans

| Option | Tradeoff | Chosen |
|--------|----------|--------|
| `@ComponentScan(basePackages = {"com.rubenazo.buscaConciertos"})` on main app | Simple, auto-discovers all scraper @Service/@Component beans. Risk: accidentally pulls in unwanted beans from other packages. | YES |
| `@Import({ConcertScraperUseCase.class, VenueScraperUseCase.class, ...})` | Explicit control. Fragile: every new scraper bean requires manual addition. | No |
| Separate `@Configuration` class in scraper with `@Bean` methods | Good encapsulation but over-engineered for 5 beans. | No |

**Rationale**: `BuscaConciertosApplication` already lives at `com.rubenazo.buscaConciertos` which is the parent package. Spring Boot's `@SpringBootApplication` includes `@ComponentScan` that scans that package and subpackages. Since scraper beans are under `com.rubenazo.buscaConciertos.scraper.*`, they will be auto-discovered with ZERO config changes once `@Profile` annotations are removed. No explicit `@ComponentScan` or `@Import` needed.

### Decision: SyncUseCase location (api application layer vs scraper)

| Option | Tradeoff | Chosen |
|--------|----------|--------|
| `api/.../application/SyncUseCase.java` | Owns the DB write ports, event publisher, Clock. Natural home for orchestration. | YES |
| `scraper/.../application/usecases/SyncUseCase.java` | Would need api's write ports as dependencies, creating a circular module dependency. | No |

**Rationale**: SyncUseCase depends on both scraper use cases (scraping) AND api write ports (persistence). Placing it in api avoids circular dependencies. Scraper remains a pure library with no knowledge of persistence.

### Decision: ExistingDataReaderPort implementation strategy

| Option | Tradeoff | Chosen |
|--------|----------|--------|
| Rewrite adapter to accept `JdbcTemplate` | Shares api's DataSource/connection pool. Clean, testable. | YES |
| New adapter in `api/adapters/out/sqlite/` implementing same port | Duplicates the port interface location concern but keeps modules cleaner. | No |
| Keep DriverManager hack, inject db-path | Works but bypasses connection pool, no transaction integration. | No |

**Rationale**: The adapter stays in `scraper/adapters/out/` but its constructor changes from `@Value("${scraper.db-path}") String dbPath` to `JdbcTemplate jdbcTemplate`. The port interface stays in scraper (it belongs to the scraper's application layer). Spring auto-wires api's JdbcTemplate into the scraper adapter since they share the same ApplicationContext.

### Decision: Async execution model

| Option | Tradeoff | Chosen |
|--------|----------|--------|
| `@Async` on `SyncUseCase.execute()` | Leverages existing `AsyncConfig`. Controller returns 202 immediately. Simple. | YES |
| `CompletableFuture` manual thread | More control, but reinvents what `@Async` already provides. | No |
| `TaskExecutor` bean with explicit submit | Useful for queue depth control, overkill for single-concurrent-run. | No |

**Rationale**: `AsyncConfig` with `@EnableAsync(proxyTargetClass = true)` already exists. The `SyncUseCase` method gets `@Async`, the controller gets the run ID synchronously before the async method starts, and concurrent guard uses `sync_runs` status=RUNNING check.

### Decision: Concurrent sync guard mechanism

| Option | Tradeoff | Chosen |
|--------|----------|--------|
| DB check: `SELECT COUNT(*) FROM sync_runs WHERE status='RUNNING'` | Durable across restarts, simple. Small race window between check and insert. | YES |
| `AtomicBoolean` in-memory lock | Zero race window but lost on restart (orphaned RUNNING rows). | No |
| DB check + `AtomicBoolean` double guard | Belt-and-suspenders. Complexity not justified for admin-only endpoint. | No |

**Rationale**: The race window between check-and-insert is acceptable because: (1) this is an admin-only endpoint, not user-facing, (2) worst case is two concurrent syncs which is annoying but not data-corrupting since upserts are idempotent. A startup cleanup query (`UPDATE sync_runs SET status='FAILED' WHERE status='RUNNING'`) handles orphaned rows.

## Data Flow

```
POST /api/admin/sync
       |
  SyncAdminApi (controller)
       |
       |-- check sync_runs for RUNNING -> 409 if busy
       |-- insert sync_runs(status=RUNNING) -> get runId
       |-- return 202 { runId }
       |
  @Async SyncUseCase.execute(runId)
       |
       |-- ExistingDataReaderPort.existing*Ids()  [scraper port, JdbcTemplate impl]
       |-- ConcertScraperUseCase.scrape()         [scraper, kept as-is]
       |-- VenueScraperUseCase.scrapeByUrls()     [scraper, kept as-is]
       |-- ArtistEnrichmentUseCase.enrich()        [scraper, kept as-is]
       |
       |-- ConcertWritePort.deleteBeforeDate()     [api port, existing]
       |-- SalaConciertoWritePort.upsert()         [api port, FK order 1]
       |-- ArtistWritePort.upsert()                [api port, FK order 2]
       |-- ConcertWritePort.upsert()               [api port, FK order 3]
       |-- SyncMetadataWritePort.updateLastModified()
       |-- DataQualityWritePort.saveAll()
       |-- ApplicationEventPublisher.publishEvent(DataQualityCheckEvent)
       |
       |-- SyncRunPort.complete(runId, counts)     [new port]
       |   OR SyncRunPort.fail(runId, error)
```

## File Changes

| File | Action | Description |
|------|--------|-------------|
| `scraper/build.gradle` | Modify | Remove `org.springframework.boot` plugin, add `java-library` plugin, remove `bootRun` block, keep deps minus boot-starter (use spring-context instead) |
| `api/build.gradle` | Modify | Add `implementation project(':scraper')`, add `spring-boot-starter-json` (for ObjectMapper used by DiscrepancyJsonReporterAdapter) |
| `api/src/main/resources/application.properties` | Modify | Add `scraper.base-url`, `scraper.rate-limit-ms`, `scraper.chunk-months`, `scraper.reports-dir`. Remove `app.staging.path` |
| `api/src/main/resources/schema.sql` | Modify | Add `sync_runs` table DDL |
| `api/.../application/SyncUseCase.java` | Create | Unified orchestrator merging InitialLoad + RecurringSync + Import logic |
| `api/.../application/ports/in/SyncInputPort.java` | Create | Input port: `void execute(String runId)` |
| `api/.../application/ports/out/SyncRunPort.java` | Create | Output port: `start()`, `complete()`, `fail()`, `findLatest()`, `findById()`, `isRunning()` |
| `api/.../application/SyncRun.java` | Create | Domain record for sync run state |
| `api/.../adapters/out/sqlite/SyncRunSqliteAdapter.java` | Create | JdbcTemplate implementation of SyncRunPort |
| `api/.../adapters/in/SyncAdminApi.java` | Create | POST /api/admin/sync, GET .../latest, GET .../{runId} |
| `api/.../adapters/in/dto/SyncRunDto.java` | Create | Response DTO for sync run status |
| `scraper/.../adapters/out/ExistingDataSqliteReaderAdapter.java` | Modify | Replace DriverManager with JdbcTemplate constructor. Remove `@Profile("recurring")`. Delete test constructor hack |
| `scraper/.../application/usecases/ConcertScraperUseCase.java` | Modify | Remove `@Profile` if present (currently none -- no change needed) |
| `scraper/.../application/usecases/VenueScraperUseCase.java` | Modify | No change needed (no @Profile) |
| `scraper/.../application/usecases/ArtistEnrichmentUseCase.java` | Modify | No change needed (no @Profile) |
| `api/.../BuscaConciertosApplication.java` | Modify | Remove `dataDirectoryInitializer` bean (no more staging dir) |
| `scraper/.../ScraperApplication.java` | Delete | No standalone app entry point |
| `scraper/.../adapters/in/InitialLoadRunner.java` | Delete | CLI runner |
| `scraper/.../adapters/in/RecurringSyncRunner.java` | Delete | CLI runner |
| `scraper/.../application/ports/in/InitialLoadInputPort.java` | Delete | No separate modes |
| `scraper/.../application/ports/in/RecurringSyncInputPort.java` | Delete | No separate modes |
| `scraper/.../application/usecases/InitialLoadUseCase.java` | Delete | Merged into SyncUseCase |
| `scraper/.../application/usecases/RecurringSyncUseCase.java` | Delete | Merged into SyncUseCase |
| `scraper/.../application/ports/out/StagingWriterPort.java` | Delete | No staging |
| `scraper/.../adapters/out/StagingJsonWriterAdapter.java` | Delete | No staging |
| `api/.../application/ports/out/StagingDataPort.java` | Delete | No staging |
| `api/.../adapters/out/staging/StagingFileAdapter.java` | Delete | No staging |
| `api/.../adapters/out/staging/StagingConcertDataDto.java` | Delete | No staging |
| `api/.../adapters/out/staging/StagingSalaDto.java` | Delete | No staging |
| `api/.../adapters/out/staging/StagingArtistDto.java` | Delete | No staging |
| `api/.../application/ImportUseCase.java` | Delete | Replaced by SyncUseCase |
| `api/.../application/ImportResult.java` | Delete | Replaced by SyncRun |
| `api/.../application/ports/in/ImportInputPort.java` | Delete | Replaced by SyncInputPort |
| `api/.../adapters/in/AdminApi.java` | Delete | Replaced by SyncAdminApi |
| `api/.../adapters/in/dto/ImportResultDto.java` | Delete | Replaced by SyncRunDto |
| `scraper/src/main/resources/application.properties` | Delete | Config moves to api |
| `scraper/src/main/resources/application-initial.properties` | Delete | No profiles |
| `scraper/src/main/resources/application-recurring.properties` | Delete | No profiles |

## Interfaces / Contracts

```java
// New input port
public interface SyncInputPort {
    void execute(String runId);
}

// New output port
public interface SyncRunPort {
    String start();                     // INSERT RUNNING row, return UUID
    void complete(String runId, int salas, int artists, int concerts,
                  int errors, int discrepancies);
    void fail(String runId, String errorMessage);
    Optional<SyncRun> findLatest();
    Optional<SyncRun> findById(String runId);
    boolean isRunning();
}

// New domain record
public record SyncRun(
    String id, String status,
    Instant startedAt, Instant completedAt,
    int salasCount, int artistsCount, int concertsCount,
    int errorsCount, int discrepanciesCount,
    String errorMessage, Instant createdAt
) {}

// sync_runs DDL
CREATE TABLE IF NOT EXISTS sync_runs (
    id TEXT PRIMARY KEY,
    status TEXT NOT NULL DEFAULT 'RUNNING',
    started_at TEXT NOT NULL,
    completed_at TEXT,
    salas_count INTEGER NOT NULL DEFAULT 0,
    artists_count INTEGER NOT NULL DEFAULT 0,
    concerts_count INTEGER NOT NULL DEFAULT 0,
    errors_count INTEGER NOT NULL DEFAULT 0,
    discrepancies_count INTEGER NOT NULL DEFAULT 0,
    error_message TEXT,
    created_at TEXT NOT NULL
);

// REST API
POST /api/admin/sync         -> 202 { "runId": "uuid" }
                             -> 409 { "error": "Sync already running" }
GET  /api/admin/sync/latest  -> 200 SyncRunDto | 404
GET  /api/admin/sync/{runId} -> 200 SyncRunDto | 404
```

## Testing Strategy

| Layer | What to Test | Approach |
|-------|-------------|----------|
| Unit | SyncUseCase orchestration flow | Mock all ports (scraper use cases, write ports, SyncRunPort). Verify FK order, error handling, run status updates. Replaces InitialLoadUseCaseTest + RecurringSyncUseCaseTest |
| Unit | SyncAdminApi controller | MockMvc. Test 202/409 responses, concurrent guard |
| Integration | SyncRunSqliteAdapter | In-memory SQLite + JdbcTemplate. CRUD operations on sync_runs |
| Integration | ExistingDataSqliteReaderAdapter (rewrite) | In-memory SQLite + JdbcTemplate. Same queries, new wiring |
| Unchanged | 17 parser tests, all scraper domain tests, all api read-path tests | No changes to parser, domain, or GET endpoint logic |

## Migration / Rollout

**Order of operations** (single PR, applied atomically):

1. Modify `scraper/build.gradle` (library conversion)
2. Delete scraper runners, ScraperApplication, profiles, staging ports
3. Rewrite ExistingDataSqliteReaderAdapter for JdbcTemplate
4. Remove @Profile from InitialLoadUseCase/RecurringSyncUseCase (then delete them)
5. Add `sync_runs` DDL to schema.sql
6. Create SyncRun, SyncRunPort, SyncRunSqliteAdapter in api
7. Create SyncUseCase in api (merges scraper + import logic)
8. Create SyncAdminApi, SyncInputPort, SyncRunDto
9. Delete api staging layer (StagingDataPort, StagingFileAdapter, staging DTOs)
10. Delete ImportUseCase, ImportInputPort, ImportResult, ImportResultDto, AdminApi
11. Update api/build.gradle and application.properties
12. Remove dataDirectoryInitializer from BuscaConciertosApplication
13. Delete/rewrite tests

No data migration. `sync_runs` is additive (new table). Staging files are transient artifacts, not persistent data.

## Open Questions

- None blocking. All decisions resolved above.
