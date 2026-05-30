package com.rubenazo.buscaConciertos.scraper.application.usecases;

import com.rubenazo.buscaConciertos.domain.Artist;
import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;
import com.rubenazo.buscaConciertos.scraper.application.SlugUtils;
import com.rubenazo.buscaConciertos.scraper.application.ports.in.RecurringSyncInputPort;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.DiscrepancyReporterPort;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.ExistingDataReaderPort;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.RunMetadata;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.StagingWriterPort;
import com.rubenazo.buscaConciertos.scraper.domain.Discrepancy;
import com.rubenazo.buscaConciertos.scraper.domain.DiscrepancyType;
import com.rubenazo.buscaConciertos.scraper.domain.ScrapedArtist;
import com.rubenazo.buscaConciertos.scraper.domain.ScrapedConcert;
import com.rubenazo.buscaConciertos.scraper.domain.ScrapedVenue;
import com.rubenazo.buscaConciertos.scraper.domain.Severity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@Profile("recurring")
public class RecurringSyncUseCase implements RecurringSyncInputPort {

    private static final Logger log = LoggerFactory.getLogger(RecurringSyncUseCase.class);

    private final ConcertScraperUseCase concertScraperUseCase;
    private final VenueScraperUseCase venueScraperUseCase;
    private final ArtistEnrichmentUseCase artistEnrichmentUseCase;
    private final ExistingDataReaderPort existingDataReaderPort;
    private final StagingWriterPort stagingWriterPort;
    private final DiscrepancyReporterPort discrepancyReporterPort;
    private final int chunkMonths;
    private final String runMode;

    public RecurringSyncUseCase(ConcertScraperUseCase concertScraperUseCase,
                                 VenueScraperUseCase venueScraperUseCase,
                                 ArtistEnrichmentUseCase artistEnrichmentUseCase,
                                 ExistingDataReaderPort existingDataReaderPort,
                                 StagingWriterPort stagingWriterPort,
                                 DiscrepancyReporterPort discrepancyReporterPort,
                                 @Value("${scraper.chunk-months:1}") int chunkMonths,
                                 @Value("${scraper.run-mode:recurring}") String runMode) {
        this.concertScraperUseCase = concertScraperUseCase;
        this.venueScraperUseCase = venueScraperUseCase;
        this.artistEnrichmentUseCase = artistEnrichmentUseCase;
        this.existingDataReaderPort = existingDataReaderPort;
        this.stagingWriterPort = stagingWriterPort;
        this.discrepancyReporterPort = discrepancyReporterPort;
        this.chunkMonths = chunkMonths;
        this.runMode = runMode;
    }

    @Override
    public void execute() {
        Instant startedAt = Instant.now();
        List<Discrepancy> discrepancies = new ArrayList<>();

        // 1. Read existing IDs from SQLite
        Set<String> existingConcertIds = existingDataReaderPort.existingConcertIds();
        Set<String> existingVenueIds = existingDataReaderPort.existingVenueIds();

        // 2. Scrape concerts
        LocalDate today = LocalDate.now();
        LocalDate end = today.plusMonths(chunkMonths);
        log.info("Scraping concerts from {} to {}", today, end);
        List<ScrapedConcert> scrapedConcerts = concertScraperUseCase.scrape(today, end, discrepancies);
        log.info("Found {} concerts ({} existing)", scrapedConcerts.size(), existingConcertIds.size());

        // 3. Filter new concerts only
        List<ScrapedConcert> newScrapedConcerts = scrapedConcerts.stream()
            .filter(sc -> !existingConcertIds.contains(sc.id()))
            .toList();
        log.info("{} new concerts to process", newScrapedConcerts.size());

        // 4. Extract unique venue URLs from new concerts, skip already-known venues
        List<String> newVenueUrls = newScrapedConcerts.stream()
            .map(ScrapedConcert::venueHref)
            .filter(href -> href != null && !href.isBlank())
            .distinct()
            .filter(href -> {
                String[] parts = href.split("/");
                if (parts.length < 4) return true;
                String venueId = SlugUtils.venueId(parts[1], parts[3]);
                return !existingVenueIds.contains(venueId);
            })
            .toList();
        log.info("Found {} new venues to scrape", newVenueUrls.size());

        // 5. Scrape new venue details
        List<ScrapedVenue> newScrapedVenues = venueScraperUseCase.scrapeByUrls(newVenueUrls, discrepancies);
        log.info("Scraped {} new venue details", newScrapedVenues.size());

        // 6. Build venue ID set (existing + new) for matching
        Set<String> allVenueIds = new HashSet<>(existingVenueIds);
        newScrapedVenues.forEach(v -> allVenueIds.add(v.id()));

        // 7. Resolve sala IDs for new concerts
        Instant now = Instant.now();
        List<Concert> newConcerts = new ArrayList<>();
        List<ScrapedConcert> matchedConcerts = new ArrayList<>();

        for (ScrapedConcert sc : newScrapedConcerts) {
            String venueId = SlugUtils.venueId(sc.venueProvince(), sc.venueName());
            if (!allVenueIds.contains(venueId)) {
                discrepancies.add(new Discrepancy(
                    DiscrepancyType.UNKNOWN_VENUE, Severity.WARNING,
                    "concert", sc.id(), "salaConciertoId",
                    "known venue", venueId,
                    sc.venueName() + " / " + sc.venueProvince(), now
                ));
                continue;
            }
            matchedConcerts.add(sc);
            newConcerts.add(new Concert(sc.id(), venueId, sc.artistSlugs(),
                sc.date(), sc.time(), sc.price(), sc.sourceUrl(), now));
        }
        log.info("Matched {} new concerts to venues ({} unmatched)",
            matchedConcerts.size(), newScrapedConcerts.size() - matchedConcerts.size());

        // 8. Enrich artists: new from matched concerts + re-enrich existing without description
        Set<String> enrichedArtistIds = existingDataReaderPort.enrichedArtistIds();
        List<ScrapedArtist> fromNewConcerts = artistEnrichmentUseCase.enrich(
            matchedConcerts, enrichedArtistIds, discrepancies
        );
        List<ScrapedArtist> reEnrichedArtists = artistEnrichmentUseCase.enrich(
            scrapedConcerts, enrichedArtistIds, discrepancies
        );
        Set<String> seen = new HashSet<>();
        List<ScrapedArtist> newScrapedArtists = new ArrayList<>(fromNewConcerts);
        newScrapedArtists.forEach(a -> seen.add(a.id()));
        reEnrichedArtists.stream()
            .filter(a -> seen.add(a.id()))
            .forEach(newScrapedArtists::add);
        List<Artist> newArtists = newScrapedArtists.stream()
            .map(a -> a.toDomain(now))
            .toList();
        log.info("Enriched {} artists ({} re-enriched)", newArtists.size(), reEnrichedArtists.size());

        // 9. Write staging
        List<SalaConcierto> newSalas = newScrapedVenues.stream()
            .map(v -> v.toDomain(now))
            .toList();
        stagingWriterPort.writeSalas(newSalas);
        stagingWriterPort.writeArtists(newArtists);
        stagingWriterPort.writeConcerts(newConcerts, List.of());

        // 10. Write report
        Instant completedAt = Instant.now();
        discrepancyReporterPort.writeReport(discrepancies,
            new RunMetadata(runMode, startedAt, completedAt,
                newSalas.size() + newConcerts.size()));
    }
}
