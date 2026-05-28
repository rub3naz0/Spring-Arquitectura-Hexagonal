# Past Concert Cleanup Specification

## Purpose

Define the behavior for hard-deleting concerts whose date is strictly before today,
triggered at the start of each import run, across all three affected SQLite tables.

## Requirements

### Requirement: Hard Delete Past Concerts on Import

The system MUST delete all concerts with `date < today` from the `concerts` table,
together with their dependent rows in `concert_artists` and `data_quality`, each time
an import is triggered.

Deletion MUST occur before any staging data is processed, even when no staging data
is available. The `ConcertWritePort` output port MUST expose this operation as
`deleteBeforeDate(LocalDate cutoff): int`.

#### Scenario: Past concerts exist when import is triggered

- GIVEN concerts with `date < today` exist in the `concerts` table
- AND their related rows exist in `concert_artists` and `data_quality`
- WHEN an import is triggered
- THEN all past-dated concerts are deleted from `concerts`
- AND their orphan rows are deleted from `concert_artists`
- AND their orphan rows are deleted from `data_quality` where `entity_type = 'concert'`
- AND the count of deleted concerts is logged at INFO level

#### Scenario: No past concerts exist when import is triggered

- GIVEN no concert with `date < today` exists in the `concerts` table
- WHEN an import is triggered
- THEN zero rows are deleted from any table
- AND the import proceeds normally with no error

#### Scenario: Import triggered with no staging data available

- GIVEN no staging data is available for processing
- WHEN an import is triggered
- THEN past-concert cleanup still runs before the staging check
- AND zero staging rows are processed
- AND the cleanup result is logged

### Requirement: Delete Ordering Preserves Referential Integrity

The system MUST delete in this order to avoid FK violations:
1. `concert_artists` rows referencing past concerts
2. `data_quality` rows referencing past concerts (`entity_type = 'concert'`)
3. `concerts` rows with `date < cutoff`

The `date < cutoff` predicate MUST use strict less-than (never less-than-or-equal),
so a concert happening today is never deleted.

#### Scenario: Concert date equals today

- GIVEN a concert with `date = today` exists in `concerts`
- WHEN import cleanup runs with `cutoff = today`
- THEN the concert is NOT deleted

#### Scenario: Concert date is one day before today

- GIVEN a concert with `date = today - 1` exists in `concerts`
- WHEN import cleanup runs with `cutoff = today`
- THEN the concert IS deleted along with its dependent rows

### Requirement: Cleanup Is Clock-Injected and Testable

The cutoff date MUST be derived from a `Clock` instance injected into `ImportUseCase`.
The system MUST NOT call `LocalDate.now()` without a `Clock` argument inside production code.

#### Scenario: Unit test verifies cleanup is called with correct date

- GIVEN `ImportUseCase` receives a fixed `Clock` set to 2025-06-01
- WHEN `importStagingData()` is called
- THEN `ConcertWritePort.deleteBeforeDate(LocalDate.of(2025, 6, 1))` is called exactly once
- AND it is called before any other port method

### Requirement: Existing Import Flow Is Unchanged

The `ImportInputPort` contract and `ImportResult` shape MUST remain unchanged.
The cleanup MUST NOT add new fields to `ImportResult` nor alter any existing fields.

#### Scenario: Successful import with past concerts cleaned

- GIVEN past concerts exist and valid staging data is present
- WHEN import runs
- THEN `ImportResult` contains the same fields it would without cleanup
- AND its field values reflect only the newly imported/updated concerts
