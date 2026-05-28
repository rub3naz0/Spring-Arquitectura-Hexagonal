package com.rubenazo.buscaConciertos.scraper.application.usecases;

import com.rubenazo.buscaConciertos.domain.Artist;
import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;
import com.rubenazo.buscaConciertos.scraper.application.SlugUtils;
import com.rubenazo.buscaConciertos.scraper.application.ports.in.InitialLoadInputPort;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.DiscrepancyReporterPort;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Profile("initial")
public class InitialLoadUseCase implements InitialLoadInputPort {

    private static final Logger log = LoggerFactory.getLogger(InitialLoadUseCase.class);

    private final VenueScraperUseCase venueScraperUseCase;
    private final ConcertScraperUseCase concertScraperUseCase;
    private final ArtistEnrichmentUseCase artistEnrichmentUseCase;
    private final StagingWriterPort stagingWriterPort;
    private final DiscrepancyReporterPort discrepancyReporterPort;
    private final int chunkMonths;
    private final String runMode;

    public InitialLoadUseCase(VenueScraperUseCase venueScraperUseCase,
                               ConcertScraperUseCase concertScraperUseCase,
                               ArtistEnrichmentUseCase artistEnrichmentUseCase,
                               StagingWriterPort stagingWriterPort,
                               DiscrepancyReporterPort discrepancyReporterPort,
                               @Value("${scraper.chunk-months:1}") int chunkMonths,
                               @Value("${scraper.run-mode:initial}") String runMode) {
        this.venueScraperUseCase = venueScraperUseCase;
        this.concertScraperUseCase = concertScraperUseCase;
        this.artistEnrichmentUseCase = artistEnrichmentUseCase;
        this.stagingWriterPort = stagingWriterPort;
        this.discrepancyReporterPort = discrepancyReporterPort;
        this.chunkMonths = chunkMonths;
        this.runMode = runMode;
    }

    @Override
    public void execute() {
        Instant startedAt = Instant.now();
        List<Discrepancy> discrepancies = new ArrayList<>();

        // 1. Scrape concerts first (today + configured months)
        LocalDate today = LocalDate.now();
        LocalDate end = today.plusMonths(chunkMonths);
        log.info("Scraping concerts from {} to {}", today, end);
        List<ScrapedConcert> scrapedConcerts = concertScraperUseCase.scrape(today, end, discrepancies);
        log.info("Found {} concerts", scrapedConcerts.size());

        // 2. Extract unique venue URLs from concerts
        List<String> uniqueVenueUrls = scrapedConcerts.stream()
            .map(ScrapedConcert::venueHref)
            .filter(href -> href != null && !href.isBlank())
            .distinct()
            .toList();
        log.info("Found {} unique venues from concerts", uniqueVenueUrls.size());

        // 3. Scrape venue details derived from concerts
        List<ScrapedVenue> scrapedVenues = venueScraperUseCase.scrapeByUrls(uniqueVenueUrls, discrepancies);
        log.info("Scraped {} venue details", scrapedVenues.size());

        // 4. Build venue lookup for concert matching
        Map<String, ScrapedVenue> venueBySlug = scrapedVenues.stream()
            .collect(Collectors.toMap(ScrapedVenue::id, v -> v, (a, b) -> a));

        // 5. Resolve sala IDs and build Concert list
        Instant now = Instant.now();
        List<Concert> concerts = new ArrayList<>();
        List<ScrapedConcert> matchedConcerts = new ArrayList<>();

        for (ScrapedConcert sc : scrapedConcerts) {
            String venueId = SlugUtils.venueId(sc.venueProvince(), sc.venueName());
            if (!venueBySlug.containsKey(venueId)) {
                discrepancies.add(new Discrepancy(
                    DiscrepancyType.UNKNOWN_VENUE, Severity.WARNING,
                    "concert", sc.id(), "salaConciertoId",
                    "known venue", venueId,
                    sc.venueName() + " / " + sc.venueProvince(), now
                ));
                continue;
            }
            matchedConcerts.add(sc);
            concerts.add(new Concert(sc.id(), venueId, sc.artistSlugs(),
                sc.date(), sc.time(), null, sc.ticketUrl(), sc.sourceUrl(), now));
        }
        log.info("Matched {} concerts to venues ({} unmatched)",
            matchedConcerts.size(), scrapedConcerts.size() - matchedConcerts.size());

        // 6. Enrich artists from concert detail pages
        List<ScrapedArtist> scrapedArtists = artistEnrichmentUseCase.enrich(
            matchedConcerts, Set.of(), discrepancies
        );
        List<Artist> artists = scrapedArtists.stream()
            .map(a -> a.toDomain(now))
            .toList();
        log.info("Enriched {} artists", artists.size());

        // 7. Write staging
        List<SalaConcierto> salas = scrapedVenues.stream()
            .map(v -> v.toDomain(now))
            .toList();
        stagingWriterPort.writeSalas(salas);
        stagingWriterPort.writeArtists(artists);
        stagingWriterPort.writeConcerts(concerts, List.of());

        // 8. Write report
        Instant completedAt = Instant.now();
        discrepancyReporterPort.writeReport(discrepancies,
            new RunMetadata(runMode, startedAt, completedAt, salas.size() + concerts.size()));
    }
}
