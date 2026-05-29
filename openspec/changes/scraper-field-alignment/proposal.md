# Proposal: Scraper Field Alignment

## Intent

The scraper diverges from the scraping instructions document in 6 concrete ways: a bug drops the price field, artist photos come from the wrong source, venue descriptions are not extracted, there is no lat/lng fallback, and two field groups (`ticketUrl` on Concert, `phone`/`website` on SalaConcierto) should be removed. Aligning these keeps the backend truthful to its data source and removes dead fields that inflate payloads and frontend code.

## Scope

### In Scope
- Fix price bug in `InitialLoadUseCase` and `RecurringSyncUseCase`
- Extract artist photo from detail page (`img[itemprop="image"]`) instead of listing thumbnail
- Add venue `description` field (scrape `div.texto`, propagate through all layers)
- Add Stay22 lat/lng fallback in `VenueDetailParser`
- Remove `ticketUrl` from Concert through entire stack including frontend
- Remove `phone` and `website` from SalaConcierto through entire stack including frontend
- Frontend Room migration for dropped/added columns

### Out of Scope
- Changing `Artist.website` (kept as-is, no changes)
- New frontend UI for venue description (field added to model only)
- Scraping new data sources beyond conciertos.club
- API versioning or backwards-compatible endpoint aliases

## Capabilities

### New Capabilities
- `venue-description-scraping`: Extract and propagate venue description from `div.texto` through domain, adapters, DTOs, and schema

### Modified Capabilities
- `past-concert-cleanup`: No spec changes (unaffected)

## Approach

1. **Domain-first**: Modify `shared` records (`Concert`, `SalaConcierto`, `ScrapedConcert`, `ScrapedVenue`) and `TestFixtures` first
2. **Scraper parsers**: Fix `ConcertListParser`, `ArtistDetailParser`, `VenueDetailParser` (add description + Stay22 fallback)
3. **Use cases**: Fix price passthrough, update field mappings in `InitialLoadUseCase`, `RecurringSyncUseCase`, `ArtistEnrichmentUseCase`
4. **API layer**: Update `schema.sql`, SQLite adapters, DTOs, staging DTOs
5. **Frontend**: Update KMP models, mappers, DAOs, Room migration, remove ENTRADAS UI block
6. **Strict TDD**: Tests written before production code at each layer

## Affected Areas

| Area | Impact | Layers |
|------|--------|--------|
| `shared/domain` | Modified | Domain records |
| `scraper/parsers` | Modified | Adapters (out) |
| `scraper/usecases` | Modified | Application |
| `api/schema.sql` | Modified | Adapter (out) |
| `api/adapters` | Modified | Adapters (in/out) |
| `api/dto` | Modified | Adapters (in) |
| `frontend/models+dao` | Modified | All frontend layers |
| `frontend/ui` | Modified | ConcertDetailScreen |

## Risks

| Risk | Likelihood | Mitigation |
|------|------------|------------|
| Room migration crash on update | High if missed | Include migration in same PR slice as API changes |
| Old staging JSON has removed fields | Med | Ensure Jackson ignores unknown properties (`FAIL_ON_UNKNOWN_PROPERTIES = false`) |
| Stay22 script format changes | Low | Fallback only; primary Google Maps method unchanged |
| Large change set (~40+ files) | High | Split into chained PRs by logical slice |

## Rollback Plan

Each PR slice is independently revertable. If the full set must roll back: revert commits in reverse order. Domain record changes revert cleanly because records are value types with no migration state. Frontend Room migration requires a follow-up migration to undo column changes.

## Dependencies

- Frontend repo must be updated in lockstep with API field removals
- Room migration version must be coordinated with current schema version

## Success Criteria

- [ ] `./gradlew build` passes with all new and existing tests green
- [ ] Price appears in Concert responses from staging data
- [ ] Artist photos use detail-page URLs (path pattern `/doc/a/` not `/doc/ap/`)
- [ ] Venue responses include `description` field
- [ ] `ticketUrl` absent from Concert API responses and frontend models
- [ ] `phone`/`website` absent from SalaConcierto API responses and frontend models
- [ ] Frontend compiles and Room migration runs without crash
