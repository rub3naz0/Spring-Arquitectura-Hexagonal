# SalaConcierto Field Cleanup Specification

## Purpose

Define the required behavior for removing `phone` and `website` from `SalaConcierto`
across every stack layer. These fields are not displayed in the frontend and add unnecessary
payload weight.

## Requirements

### Requirement: phone and website Removed from SalaConcierto Everywhere

The system MUST NOT include `phone` or `website` in `SalaConcierto` domain records,
`ScrapedVenue`, SQLite schema, API DTOs, staging DTOs, or frontend models.
The `salas_concierto` SQLite table MUST NOT have `phone` or `website` columns after
schema migration.

`VenueDetailParser` MUST NOT attempt to scrape or produce `phone` or `website` values.

#### Scenario: GET /api/v1/salas-concierto returns venue list

- GIVEN venues are stored in SQLite
- WHEN a client sends `GET /api/v1/salas-concierto?since={timestamp}`
- THEN the response body MUST NOT contain `phone` or `website` fields on any venue object

#### Scenario: Old staging JSON contains phone or website

- GIVEN a staging JSON file includes `phone` and/or `website` on a venue entry
- WHEN the import adapter reads the file with Jackson
- THEN Jackson ignores those fields (FAIL_ON_UNKNOWN_PROPERTIES = false)
- AND the import completes without error

#### Scenario: Frontend receives venue without phone or website

- GIVEN the API response has no `phone` or `website` fields
- WHEN the KMP frontend deserializes the response
- THEN `SalaConcierto` domain model has no `phone` or `website` properties
- AND the frontend compiles without reference to those fields

---

### Requirement: Room Migration Drops Obsolete Columns

A new Room migration MUST alter the `salas_concierto` table to drop the `phone` and
`website` columns. The migration MUST run without crashing on devices with an existing
schema that includes those columns.

#### Scenario: Room migration on existing install with old schema

- GIVEN the app was installed with a schema that includes `phone TEXT` and `website TEXT`
  on `salas_concierto`
- WHEN the app updates and Room applies the new migration
- THEN `phone` and `website` columns are removed from `salas_concierto`
- AND existing app data is preserved for all other columns
- AND the app does not crash
