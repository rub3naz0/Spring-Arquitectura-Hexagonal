# Artist Photo Source Specification

## Purpose

Define the required behavior for extracting artist photos from the detail page instead of
the listing thumbnail, ensuring photos are higher quality and match the scraping instructions.

## Requirements

### Requirement: ArtistDetailParser Extracts Photo from Detail Page

The system MUST extract the artist photo URL from the `img[itemprop="image"]` selector on
the artist/concert detail page. `ArtistEnrichmentUseCase` MUST use this detail-page image URL
for `Artist.imageUrl`, not the listing thumbnail.

The listing thumbnail (path pattern `/doc/ap/`) MUST NOT be used as the stored artist image.
The detail page image (path pattern `/doc/a/`) MUST be used instead.

#### Scenario: Detail page has img[itemprop="image"]

- GIVEN an artist detail page contains `<img itemprop="image" src="/doc/a/2023/a_russianred.jpg">`
- WHEN `ArtistDetailParser` parses the page
- THEN the returned image URL is `/doc/a/2023/a_russianred.jpg`
- AND `ArtistEnrichmentUseCase` stores this URL as `Artist.imageUrl`

#### Scenario: Detail page has no img[itemprop="image"]

- GIVEN an artist detail page does not contain an element with `itemprop="image"`
- WHEN `ArtistDetailParser` parses the page
- THEN the image URL is `null`
- AND `Artist.imageUrl` is `null`

#### Scenario: Listing thumbnail is never stored as artist image

- GIVEN a concert listing contains a thumbnail at `/doc/ap/2023/a_russianred_p.jpg`
- WHEN the scraper runs the full enrichment flow
- THEN no `Artist` record in the output uses a URL matching the path pattern `/doc/ap/`
