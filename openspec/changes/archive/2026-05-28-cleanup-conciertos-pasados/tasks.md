# Tasks: Cleanup Conciertos Pasados

## Review Workload Forecast

| Field | Value |
|-------|-------|
| Estimated changed lines | 80–130 |
| 400-line budget risk | Low |
| Chained PRs recommended | No |
| Suggested split | Single PR |
| Delivery strategy | ask-on-risk |
| Chain strategy | N/A |

Decision needed before apply: No
Chained PRs recommended: No
Chain strategy: size-exception
400-line budget risk: Low

### Suggested Work Units

| Unit | Goal | Likely PR | Notes |
|------|------|-----------|-------|
| 1 | All 4 production files + 2 test files | PR 1 | Sequential: port → adapter → use case → tests |

---

> **Spec/Design conflict (RISK — resolve before apply)**
> The spec (`spec.md`) defines the port method as `deleteBeforeDate(LocalDate cutoff)` and
> explicitly requires `ImportResult` shape to remain unchanged (no new fields).
> The design document uses `deletePastConcerts(LocalDate cutoff)` and adds `pastConcertsDeleted`
> to `ImportResult`. **The spec is the binding contract.** Tasks below follow the spec:
> method name = `deleteBeforeDate`, `ImportResult` unchanged, deleted count is only logged.

---

## Phase 1: Port Contract (Foundation)

- [x] 1.1 In `api/src/main/java/com/rubenazo/buscaConciertos/application/ports/out/ConcertWritePort.java`, add method `int deleteBeforeDate(LocalDate cutoff);` (import `java.time.LocalDate`).

## Phase 2: Adapter Implementation (Core)

- [x] 2.1 In `api/src/main/java/com/rubenazo/buscaConciertos/adapters/out/sqlite/ConcertSqliteAdapter.java`, implement `deleteBeforeDate(LocalDate cutoff)`: three ordered `jdbcTemplate.update()` calls — delete from `concert_artists`, then `data_quality` (entity_type='concert'), then `concerts WHERE date < ?`; return row count from the last DELETE. Use `cutoff.toString()` as the parameter.

## Phase 3: Use Case Wiring (Integration)

- [x] 3.1 In `api/src/main/java/com/rubenazo/buscaConciertos/application/ImportUseCase.java`, at the top of `importStagingData()` (before the `hasData()` check), add: `int pastDeleted = concertWriter.deleteBeforeDate(LocalDate.now(clock));` and `log.info("Deleted {} past concerts", pastDeleted);`. Add import `java.time.LocalDate`.
- [x] 3.2 Confirm `ImportResult` constructor call remains unchanged (no new argument). The `pastDeleted` count is logged only, not returned.

## Phase 4: Tests — TDD RED then GREEN (Strict TDD)

> Test runner: `./gradlew test`. Write failing tests first, then make them pass.

- [x] 4.1 **RED** — In `ImportUseCaseTest.java`, add test `deleteBeforeDate_calledBeforeHasData_withTodayDate`: use `InOrder` to verify `concertWriter.deleteBeforeDate(LocalDate.now(FIXED_CLOCK))` is called before `stagingData.hasData()`. Stub `deleteBeforeDate` to return 0. Run test — expect failure.
- [x] 4.2 **RED** — In `ImportUseCaseTest.java`, add test `deleteBeforeDate_calledEvenWhenNoStagingData`: stub `stagingData.hasData()` to return `false`, verify `concertWriter.deleteBeforeDate(any())` is still invoked once. Run test — expect failure.
- [x] 4.3 **GREEN** — Apply task 3.1 / 3.2 production changes. Run `./gradlew test` — both new tests pass, existing tests still pass.
- [x] 4.4 **RED** — In `ConcertSqliteAdapterWriteTest.java`, add integration test `deleteBeforeDate_deletesPastConcertsAcrossThreeTables`: insert one past concert with matching `concert_artists` and `data_quality` rows; call `deleteBeforeDate(today)`; assert all three tables are empty and return value is 1. Run test — expect failure.
- [x] 4.5 **RED** — In `ConcertSqliteAdapterWriteTest.java`, add test `deleteBeforeDate_doesNotDeleteTodayOrFutureConcerts`: insert one past concert and one future concert; call `deleteBeforeDate(today)`; assert future concert row still exists in `concerts`. Run test — expect failure.
- [x] 4.6 **RED** — In `ConcertSqliteAdapterWriteTest.java`, add test `deleteBeforeDate_returnsZeroWhenNothingToDelete`: call `deleteBeforeDate(today)` on empty DB; assert returns 0. Run test — expect failure.
- [x] 4.7 **GREEN** — Apply task 2.1 adapter implementation. Run `./gradlew test` — all three new adapter tests pass.
- [x] 4.8 **REFACTOR** — Review `deleteBeforeDate` implementation for clarity; no behaviour changes allowed. Re-run `./gradlew test` to confirm green.

## Phase 5: Cleanup

- [x] 5.1 Verify no `LocalDate.now()` call exists without a `Clock` argument in production source (`rg 'LocalDate\.now\(\)' api/src/main`). Fix any hit.
- [x] 5.2 Confirm `ImportResult` record in `ImportResult.java` is unchanged (still 6 fields, no `pastConcertsDeleted`).
