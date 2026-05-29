# Concert Field Cleanup Specification

## Purpose

Define the required behavior for fixing the price bug, removing `ticketUrl` from the Concert
entity, and updating every stack layer that references it.

## Requirements

### Requirement: Concert Price Passes Through from Scraper

The system MUST propagate `ScrapedConcert.price()` into the `Concert` domain record.
`InitialLoadUseCase` and `RecurringSyncUseCase` MUST NOT pass `null` for the price field
when constructing `Concert` objects; they MUST use the scraped value directly.

#### Scenario: Scraped concert has a price value

- GIVEN `ConcertListParser` scrapes `span.precio` and produces a non-null price string
- WHEN `InitialLoadUseCase` maps `ScrapedConcert` to `Concert`
- THEN `Concert.price()` equals the scraped price string
- AND the price is stored in SQLite and returned in the GET response

#### Scenario: Scraped concert has no price element

- GIVEN `span.precio` is absent from the listing page
- WHEN `ConcertListParser` processes the entry
- THEN `ScrapedConcert.price()` is `null`
- AND `Concert.price()` is `null`
- AND the GET response omits `price` or includes it as `null`

---

### Requirement: ticketUrl Removed from Concert Everywhere

The system MUST NOT include `ticketUrl` in `Concert` domain records, SQLite schema, API DTOs,
staging DTOs, or frontend models. All code paths that previously read or wrote `ticketUrl` on
a Concert MUST be removed.

The `concerts` SQLite table MUST NOT have a `ticket_url` column after schema migration.
`ConcertDto`, `StagingConcertDataDto`, and all related adapters MUST NOT expose or map `ticketUrl`.

#### Scenario: GET /api/v1/concerts returns concert list

- GIVEN concerts are stored in SQLite
- WHEN a client sends `GET /api/v1/concerts?since={timestamp}`
- THEN the response body MUST NOT contain a `ticketUrl` field on any concert object

#### Scenario: Old staging JSON contains ticketUrl

- GIVEN a staging JSON file includes `ticketUrl` on a concert entry
- WHEN the import adapter reads the file with Jackson
- THEN Jackson ignores the `ticketUrl` field (FAIL_ON_UNKNOWN_PROPERTIES = false)
- AND the import completes without error

#### Scenario: Frontend receives concert without ticketUrl

- GIVEN the API response has no `ticketUrl` field
- WHEN the KMP frontend deserializes the response
- THEN `Concert` domain model has no `ticketUrl` property
- AND the ENTRADAS UI block is not rendered on ConcertDetailScreen
