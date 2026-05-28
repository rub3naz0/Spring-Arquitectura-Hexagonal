# Tavily Enrichment Specification

## Purpose

After detection marks fields as `missing`, the system asynchronously calls the Tavily REST API
to find suggested values for enrichable fields. Results are written as `auto_found` and held for
admin review. The pipeline MUST NOT block the import HTTP response and MUST degrade gracefully
when the Tavily API key is absent.

## Requirements

### Requirement: Enrichment-Eligible Fields

The system MUST call Tavily only for the following fields:

| Entity Type | Enrichable Fields          |
|-------------|----------------------------|
| `sala`      | `phone`, `website`, `address`, `imageUrl` |
| `artist`    | `website`, `genre`         |

Concert fields are NOT enrichable. Detection rows with `entity_type='concert'` MUST be skipped.

### Requirement: Async Enrichment via ApplicationEvent

`ImportUseCase` MUST publish a `DataQualityCheckEvent` after detection completes. The event MUST
carry enough entity references for the listener to build Tavily queries without re-reading the
import source.

`DataQualityUseCase` MUST listen to `DataQualityCheckEvent` via `@EventListener` and execute
enrichment in an `@Async` thread. The import HTTP response MUST be returned before enrichment
completes.

#### Scenario: Import response is not delayed by Tavily calls

- GIVEN an import batch has 5 salas each missing `phone`
- WHEN `POST /api/admin/import` is called
- THEN the HTTP response is returned before Tavily calls complete
- AND enrichment continues in a background thread

#### Scenario: Enrichment event carries entity references

- GIVEN `importStagingData()` completes with detected missing fields
- WHEN `DataQualityCheckEvent` is published
- THEN the event payload includes the entity type, entity ID, and entity name for each missing-field record

### Requirement: TavilySearchPort and TavilySearchAdapter

`TavilySearchPort` MUST be an output port in `application/ports/out/` with a single method
returning a list of `TavilyResult` domain records. `TavilySearchAdapter` MUST implement the port
using Spring `RestClient` calling `https://api.tavily.com/search`. No new Gradle dependency is
required.

`TavilyResult` MUST be a pure domain record in `shared/` carrying: `title`, `url`, `content`,
`score`.

#### Scenario: Adapter calls Tavily REST endpoint

- GIVEN `TAVILY_API_KEY` is set and Tavily returns results
- WHEN `TavilySearchPort.search(query)` is called
- THEN a POST request is sent to `https://api.tavily.com/search` with `Authorization: Bearer tvly-{key}`
- AND the returned list contains `TavilyResult` records with non-null `url` and `score`

#### Scenario: Adapter is replaceable in tests

- GIVEN a test wires a mock `TavilySearchPort`
- WHEN enrichment runs
- THEN no real HTTP call is made to Tavily

### Requirement: Tavily Call Cap Per Import

The system MUST NOT exceed a configurable maximum number of Tavily calls per import event.
The default cap is 20. When the cap is reached, remaining missing-field rows retain
`status='missing'` and are not enriched in this event cycle. Salas SHOULD be prioritized over
artists when the cap is applied.

#### Scenario: Cap prevents over-calling Tavily

- GIVEN an import produces 25 enrichable missing-field rows
- WHEN the enrichment event is processed with a cap of 20
- THEN exactly 20 Tavily calls are made
- AND 5 rows retain `status='missing'`

#### Scenario: Cap is configurable

- GIVEN `tavily.calls-per-import=5` is set in application properties
- WHEN an import produces 10 enrichable rows
- THEN no more than 5 Tavily calls are made

### Requirement: Graceful Degradation Without API Key

When `TAVILY_API_KEY` is absent or blank, the system MUST start normally. Detection MUST still
run. The enrichment listener MUST detect the missing key, skip all Tavily calls, and log a
single INFO-level message per event. No exception MUST propagate to the caller.

#### Scenario: App starts without API key

- GIVEN `TAVILY_API_KEY` is not set in the environment
- WHEN the application context starts
- THEN startup succeeds
- AND detection runs normally on import

#### Scenario: Enrichment skipped without API key

- GIVEN `TAVILY_API_KEY` is absent
- WHEN a `DataQualityCheckEvent` is published
- THEN no Tavily calls are made
- AND a single INFO log message is emitted stating enrichment is disabled

### Requirement: Result Score Filter and Status Transition

The system MUST filter Tavily results to those with `score >= 0.7`. For each passing result, the
corresponding `data_quality` row MUST be updated to `status='auto_found'` with `suggested` set to
the result content or URL and `source` set to the result URL.

If no result passes the score threshold, the row MUST retain `status='missing'`.

#### Scenario: High-score result triggers auto_found

- GIVEN Tavily returns a result with `score=0.85` for sala `phone`
- WHEN the enrichment listener processes the result
- THEN the `data_quality` row is updated to `status='auto_found'` with `suggested` populated
- AND `source` is set to the result URL

#### Scenario: Low-score results are discarded

- GIVEN Tavily returns only results with `score=0.5` for an artist `genre`
- WHEN the enrichment listener processes the results
- THEN the `data_quality` row retains `status='missing'`

### Requirement: Async Exception Handling

The application MUST configure an `AsyncUncaughtExceptionHandler`. Uncaught exceptions from
enrichment MUST be logged at ERROR level and MUST NOT propagate to crash the thread pool or the
application.

#### Scenario: Tavily HTTP failure does not crash the app

- GIVEN Tavily returns a 5xx error
- WHEN the enrichment listener calls `TavilySearchPort.search()`
- THEN the exception is caught and logged at ERROR level
- AND the application continues running normally
