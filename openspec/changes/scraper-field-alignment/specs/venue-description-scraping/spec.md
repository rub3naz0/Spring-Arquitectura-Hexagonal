# Venue Description Scraping Specification

## Purpose

Define the full-stack behavior for extracting the venue description from `div.texto` on
the venue detail page and propagating it through domain, scraper, API, and frontend layers.
This is a NEW capability — no existing spec exists for this field.

## Requirements

### Requirement: VenueDetailParser Extracts Description

The system MUST extract the text content of `div.texto` from the venue detail page HTML.
If the element is absent or empty, the description MUST be `null`.
`ScrapedVenue` MUST include a `description` field of type `String`.

#### Scenario: Venue page has div.texto with content

- GIVEN the venue detail page HTML contains `<div class="texto">Some description</div>`
- WHEN `VenueDetailParser` parses the page
- THEN `ScrapedVenue.description()` equals the trimmed text content of that element

#### Scenario: Venue page has no div.texto

- GIVEN the venue detail page HTML does not contain `div.texto`
- WHEN `VenueDetailParser` parses the page
- THEN `ScrapedVenue.description()` is `null`

---

### Requirement: SalaConcierto Domain Record Includes Description

The `SalaConcierto` domain record MUST include a `description` field of type `String`.
The value MAY be `null` when no description was scraped or stored.

No framework annotations or Jackson annotations MUST appear on the domain record.

#### Scenario: Domain record with description

- GIVEN `ScrapedVenue.description()` is "Sala con aforo de 500 personas"
- WHEN the use case maps it to `SalaConcierto`
- THEN `SalaConcierto.description()` equals "Sala con aforo de 500 personas"

---

### Requirement: API Returns description on SalaConcierto Responses

`SalaConciertoDto` MUST include a `description` field.
The GET `/api/v1/salas-concierto` response MUST include `description` on each venue object.
The SQLite `salas_concierto` table MUST have a `description` column.

#### Scenario: GET /api/v1/salas-concierto returns venues with description

- GIVEN venues are stored with a description in SQLite
- WHEN a client sends `GET /api/v1/salas-concierto?since={timestamp}`
- THEN each venue object in the response includes a `description` field
- AND the value matches what was scraped

#### Scenario: Venue has no description stored

- GIVEN a venue was stored with `description = null`
- WHEN the client fetches the venue list
- THEN the venue object includes `description: null`

---

### Requirement: Frontend Model Includes description for SalaConcierto

The KMP `SalaConcierto` domain model, `SalaConciertoEntity`, `SalaConciertoDto`, and
`Mappers.kt` MUST all include the `description` field.
The Room schema MUST be updated via a new migration that adds the `description` column.

#### Scenario: Frontend deserializes venue with description

- GIVEN the API returns `{ "description": "Sala de jazz" }` for a venue
- WHEN the frontend deserializes and maps the response
- THEN `SalaConcierto.description` equals "Sala de jazz"

#### Scenario: Room migration runs on existing installation

- GIVEN the app was installed with the previous Room schema (no description column)
- WHEN the app updates and Room applies the migration
- THEN the `salas_concierto` table gains a nullable `description TEXT` column
- AND existing rows have `description = null`
- AND the app does not crash
