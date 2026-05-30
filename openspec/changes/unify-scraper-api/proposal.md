# Proposal: Unify Scraper and API into Single Deployable

## Intent

The scraper runs as a standalone CLI that serializes domain objects to JSON staging files, only for the API to deserialize them back on import. This round-trip through the filesystem is unnecessary complexity: the scraper already produces shared domain objects in memory. Unifying eliminates ~20 dead files, a manual two-step workflow, and a raw `DriverManager` hack in the scraper's DB reader.

**Success**: one `POST /api/admin/sync` triggers scrape + upsert + quality detection + Tavily enrichment end-to-end. No staging files, no separate process.

## Scope

### In Scope
- Convert `scraper/` from Spring Boot app to plain `java-library`
- New `SyncUseCase` merging `InitialLoadUseCase` + `RecurringSyncUseCase` logic
- New `POST /api/admin/sync` (202 Accepted) + `GET /api/admin/sync/latest`
- New `sync_runs` table in `schema.sql`
- Delete entire staging layer (~20 files across both modules)
- Rewrite `ExistingDataSqliteReaderAdapter` to use `JdbcTemplate`
- Migrate scraper config properties to `api/application.properties`

### Out of Scope
- `markDeleted` / `deletedIds` logic (currently a no-op, stays that way)
- Scheduled/cron sync (manual trigger only for now)
- UI for sync status
- Changing any parser, HTML fetch, or shared domain logic

## Capabilities

### New Capabilities
- `sync-admin`: Admin endpoint to trigger and monitor unified scrape-import-enrich cycle

### Modified Capabilities
- None (no existing spec-level behavior changes; import is fully replaced by sync)

## Approach

1. **Scraper becomes library**: Drop `org.springframework.boot` plugin, remove `ScraperApplication`, runners, `@Profile` annotations, and `System.exit()` calls. Keep parsers, scraper use cases, Jsoup adapter, domain objects, and discrepancy reporter intact.
2. **API absorbs orchestration**: Add `implementation project(':scraper')` to `api/build.gradle`. New `SyncUseCase` always queries DB for existing IDs (empty DB = implicit initial load), scrapes, upserts (salas -> artists -> concerts FK order), runs quality detection, fires Tavily event, records result in `sync_runs`.
3. **Async via existing config**: `SyncUseCase.execute()` is `@Async`. `SyncAdminApi` returns 202 immediately.
4. **Delete staging**: Remove all staging writers, readers, DTOs, ports, and the import use case.

## Affected Areas

| Area | Impact | Description |
|------|--------|-------------|
| `scraper/build.gradle` | Modified | Boot plugin removed, becomes java-library |
| `scraper/**/ScraperApplication.java` | Removed | Standalone app entry point |
| `scraper/**/InitialLoad*, RecurringSync*` | Removed | Runners, use cases, input ports |
| `scraper/**/Staging*` | Removed | Writer port + adapter |
| `scraper/**/ExistingDataSqliteReaderAdapter` | Modified | Rewritten for JdbcTemplate |
| `api/build.gradle` | Modified | Adds scraper dependency |
| `api/**/AdminApi, Import*, Staging*` | Removed | Entire import/staging layer |
| `api/**/SyncAdminApi, SyncUseCase, SyncRunPort` | New | Unified sync orchestration |
| `api/**/schema.sql` | Modified | New sync_runs table |
| `api/**/application.properties` | Modified | Scraper config properties added |

## Risks

| Risk | Likelihood | Mitigation |
|------|------------|------------|
| CI/CD references `scraper:bootJar` | Med | Audit deploy scripts before merge |
| FK insertion order violated | Low | SyncUseCase preserves salas->artists->concerts order from ImportUseCase |
| `@Profile` removal breaks component scan | Low | Scraper beans registered explicitly or via `@ComponentScan` in api |
| ~10 test files need deletion/rewrite | Med | Parser tests (17) untouched; new SyncUseCaseTest covers merged logic |

## Rollback Plan

Revert the single PR. The scraper module can be restored to a standalone Boot app by re-adding the plugin and runners. No data migration is involved (staging files are transient, sync_runs table is additive).

## Dependencies

- No external dependencies. Jsoup is already in scraper; all other deps exist in api transitively.

## Success Criteria

- [ ] `POST /api/admin/sync` returns 202 and triggers full scrape-import-enrich cycle
- [ ] `GET /api/admin/sync/latest` returns status and counts of last sync run
- [ ] No `data/staging/` directory created or read at runtime
- [ ] `scraper/` module has no `main` class and no `bootJar` task
- [ ] All existing parser and domain tests pass unchanged
- [ ] New `SyncUseCaseTest` covers merged initial+recurring logic
