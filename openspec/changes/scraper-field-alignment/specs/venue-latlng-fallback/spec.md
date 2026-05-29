# Venue Lat/Lng Fallback Specification

## Purpose

Define the required behavior for falling back to Stay22 widget script data when Google Maps
iframe lat/lng extraction fails, ensuring venue coordinates are populated more reliably.

## Requirements

### Requirement: VenueDetailParser Falls Back to Stay22 for Lat/Lng

The system MUST attempt to extract latitude and longitude from the Google Maps iframe
`?q=lat,lng` query parameter first. If that extraction fails or produces no result, the
system MUST attempt to extract `lat:` and `lng:` JS variable values from an inline Stay22
widget `<script>` block.

If both methods fail, lat and lng MUST be `null`. The Google Maps method MUST remain the
primary source and MUST NOT be replaced.

#### Scenario: Google Maps iframe present and parseable

- GIVEN the venue page contains a Google Maps iframe with `src="...?q=40.4168,-3.7038..."`
- WHEN `VenueDetailParser` parses the page
- THEN `ScrapedVenue.lat()` is `40.4168` and `ScrapedVenue.lng()` is `-3.7038`
- AND the Stay22 script is not consulted

#### Scenario: Google Maps iframe absent; Stay22 script present

- GIVEN the venue page has no Google Maps iframe
- AND the page contains a `<script>` block with `lat: 40.4168` and `lng: -3.7038`
- WHEN `VenueDetailParser` parses the page
- THEN `ScrapedVenue.lat()` is `40.4168` and `ScrapedVenue.lng()` is `-3.7038`

#### Scenario: Both Google Maps and Stay22 extraction fail

- GIVEN the venue page has no Google Maps iframe
- AND the page has no Stay22 script with recognizable lat/lng variables
- WHEN `VenueDetailParser` parses the page
- THEN `ScrapedVenue.lat()` is `null` and `ScrapedVenue.lng()` is `null`

#### Scenario: Google Maps iframe present but unparseable

- GIVEN the venue page contains a Google Maps iframe whose `src` does not match the
  expected `?q=lat,lng` pattern
- WHEN `VenueDetailParser` parses the page
- THEN the Stay22 fallback is attempted
- AND if Stay22 also fails, lat and lng are `null`
