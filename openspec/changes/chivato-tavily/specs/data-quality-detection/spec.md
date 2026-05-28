# Data Quality Detection Specification

## Purpose

After each import, the system scans all imported entities for null or blank values on monitored
fields and persists a `data_quality` row per gap found. This is the detection engine — it fires
synchronously inside the import flow and provides the data that drives downstream enrichment and
admin review.

## Requirements

### Requirement: Monitored Fields

The system MUST monitor the following fields per entity type:

| Entity Type   | Monitored Fields                            |
|---------------|---------------------------------------------|
| `artist`      | `genre`, `imageUrl`, `website`, `description` |
| `sala`        | `phone`, `website`, `imageUrl`, `address`   |
| `concert`     | `price`, `ticketUrl`, `time`                |

A field is considered missing when its value is `null`, an empty string, or a blank string (whitespace-only).

### Requirement: Detection Runs After Import Upserts

`ImportUseCase` MUST scan all successfully upserted entities for missing monitored fields
immediately after completing all upserts, within the same import operation.

Detection MUST NOT prevent import completion. If detection itself throws an unexpected exception,
the import result MUST still be returned to the caller and the error MUST be logged.

#### Scenario: Import produces missing fields

- GIVEN an import batch contains a `SalaConcierto` with a null `phone` field
- WHEN `importStagingData()` completes upserts
- THEN a `data_quality` row is written with `entity_type='sala'`, the sala's `entity_id`, `field='phone'`, and `status='missing'`
- AND `updated_at` is set to the current timestamp

#### Scenario: Fully populated entity generates no rows

- GIVEN an import batch contains an `Artist` with all monitored fields non-blank
- WHEN `importStagingData()` completes upserts
- THEN no `data_quality` row is written for that artist

#### Scenario: Detection error does not abort import

- GIVEN detection logic throws an uncaught runtime exception
- WHEN `importStagingData()` is processing an import batch
- THEN the import result is returned to the caller with the imported counts
- AND the detection error is logged at ERROR level

### Requirement: Upsert Semantics for Quality Rows

The `data_quality` table has a `UNIQUE(entity_type, entity_id, field)` constraint. The system
MUST upsert: insert if absent, leave existing row unchanged if a row with status `auto_found`,
`approved`, or `rejected` already exists for the same key. A row with status `missing` MAY be
overwritten with a fresh `updated_at`.

#### Scenario: Re-import of still-missing field

- GIVEN a `data_quality` row exists with `status='missing'` for `(sala, id-42, phone)`
- WHEN the same sala is re-imported and `phone` is still blank
- THEN the existing row is updated with a fresh `updated_at`
- AND the row count for that key remains exactly 1

#### Scenario: Re-import after approval must not revert

- GIVEN a `data_quality` row exists with `status='approved'` for `(artist, id-7, genre)`
- WHEN the same artist is re-imported with the same missing `genre`
- THEN the existing `approved` row is left unchanged
- AND no duplicate row is created

### Requirement: DataQuality Domain Record

The `DataQuality` record MUST live in `shared/` with no framework annotations. It MUST carry:
`id`, `entityType`, `entityId`, `field`, `status`, `suggested`, `source`, `updatedAt`.

Status values are exactly: `missing`, `auto_found`, `approved`, `rejected`, `manual`.

#### Scenario: Domain record is a pure Java record

- GIVEN the `DataQuality` class is compiled
- WHEN reflection checks for Spring/Jackson annotations on the class
- THEN none are found

### Requirement: DataQuality Persistence Port

`DataQualityWritePort` MUST expose at minimum: `upsertMissing(DataQuality)`.
`DataQualityRepositoryPort` MUST expose at minimum: `findByStatus(String status)`,
`findById(Long id)`.

`DataQualitySqliteAdapter` MUST implement both ports and use `JdbcTemplate`.

#### Scenario: Adapter stores a detection row

- GIVEN a `DataQuality` record with `status='missing'`
- WHEN `DataQualityWritePort.upsertMissing()` is called
- THEN the row exists in the `data_quality` table with correct values

### Requirement: Concert Fields Detection Only

Concert fields (`price`, `ticketUrl`, `time`) MUST be detected and written as `status='missing'`
rows. The system MUST NOT trigger Tavily enrichment for concert fields. The `DataQualityCheckEvent`
MUST mark concert-entity issues as enrichment-ineligible so downstream enrichment logic skips them.

#### Scenario: Concert missing field is detected but not enriched

- GIVEN a concert is imported with a null `ticketUrl`
- WHEN detection runs and the enrichment event is processed
- THEN a `data_quality` row exists with `entity_type='concert'`, `field='ticketUrl'`, `status='missing'`
- AND no Tavily call is made for that row
