# scraper

Standalone Spring Boot CLI that populates the `api` module's staging JSON files
by scraping `conciertos.club`. Two modes: **initial load** (first run, full scrape)
and **recurring sync** (incremental update from the live SQLite database).

## Prerequisites

- Java 21
- Gradle 8.x
- The `api` module's SQLite database at the path configured in `scraper.db-path`
  (recurring mode only)

## Configuration

All properties live in `scraper/src/main/resources/application.properties`.
Override any value via `--spring.xxx.yyy=value` on the command line.

| Property | Default | Description |
|----------|---------|-------------|
| `scraper.base-url` | `https://conciertos.club` | Base URL for scraping |
| `scraper.rate-limit-ms` | `500` | Minimum ms between HTTP requests |
| `scraper.chunk-months` | `1` | Month-sized chunks for search.php calls |
| `scraper.output-dir` | `data/staging` | Where staging JSONs are written |
| `scraper.reports-dir` | `data/reports` | Where discrepancy reports are written |
| `scraper.db-path` | `data/conciertos.db` | Path to the api module's SQLite file (recurring mode) |

## Running Initial Load

Builds the fat JAR and runs a full scrape of venues + 6 months of concerts:

```bash
./gradlew :scraper:bootJar
java -jar scraper/build/libs/scraper-*.jar --spring.profiles.active=initial
```

Or via Gradle directly:

```bash
./gradlew :scraper:bootRun --args='--spring.profiles.active=initial'
```

Output:
- `data/staging/salas-concierto.json`
- `data/staging/artists.json`
- `data/staging/concerts.json`
- `data/reports/discrepancy-{timestamp}.json`

After the initial load, trigger an import into the api's SQLite DB:

```bash
curl -X POST http://localhost:8080/api/admin/import
```

## Running Recurring Sync

Diffs the live database against a fresh search.php crawl and writes only new data:

```bash
java -jar scraper/build/libs/scraper-*.jar \
  --spring.profiles.active=recurring \
  --scraper.db-path=/path/to/data/conciertos.db
```

The `scraper.db-path` must point to the same SQLite file the `api` module writes to.
By default this is `data/conciertos.db` relative to the working directory.

Recurring sync does NOT re-scrape venues. It compares concert IDs and artist IDs
from the DB to avoid duplicate writes.

## Exit Codes

| Code | Meaning |
|------|---------|
| `0` | Run completed (discrepancies may exist but were non-fatal) |
| `1` | Fatal error (output directory not writable, uncaught exception) |

## Discrepancy Reports

Every run writes a JSON report to `scraper.reports-dir` regardless of whether
discrepancies occurred. The empty-discrepancies report is valid and expected on
a clean run.

Report filename: `discrepancy-{YYYY-MM-DDTHH-mm-ss}.json`

Fields: `runMode`, `startedAt`, `completedAt`, `totalProcessed`,
`totalDiscrepancies`, `items[]`.

## Tests

```bash
./gradlew :scraper:test
```

All tests use stubs or WireMock — zero live HTTP calls in the test suite.
