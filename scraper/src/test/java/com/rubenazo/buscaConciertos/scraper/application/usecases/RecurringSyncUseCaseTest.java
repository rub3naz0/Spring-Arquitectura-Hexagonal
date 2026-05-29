package com.rubenazo.buscaConciertos.scraper.application.usecases;

import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.DiscrepancyReporterPort;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.ExistingDataReaderPort;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.RunMetadata;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.StagingWriterPort;
import com.rubenazo.buscaConciertos.scraper.domain.ScrapedConcert;
import com.rubenazo.buscaConciertos.scraper.domain.ScrapedVenue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RecurringSyncUseCaseTest {

    @Mock ConcertScraperUseCase concertScraperUseCase;
    @Mock VenueScraperUseCase venueScraperUseCase;
    @Mock ArtistEnrichmentUseCase artistEnrichmentUseCase;
    @Mock ExistingDataReaderPort existingDataReaderPort;
    @Mock StagingWriterPort stagingWriterPort;
    @Mock DiscrepancyReporterPort discrepancyReporterPort;

    private RecurringSyncUseCase useCase;

    @BeforeEach
    void setUp() {
        useCase = new RecurringSyncUseCase(
            concertScraperUseCase, venueScraperUseCase, artistEnrichmentUseCase,
            existingDataReaderPort, stagingWriterPort, discrepancyReporterPort,
            1, "recurring"
        );
    }

    /** Concert at a known venue (venueHref maps to an existing venue ID). */
    private ScrapedConcert concertAtKnownVenue(String id) {
        // venueHref: /{province}/locales/{slug} — SlugUtils.venueId("barcelona","sala-1") = "barcelona-sala-1"
        return new ScrapedConcert(id, null, List.of("artist-1"),
            LocalDate.of(2026, 7, 1), "21:00", "25", "http://src",
            "sala-1", "barcelona",
            "Artist", null, null, "/barcelona/locales/sala-1");
    }

    /** Concert at a brand-new venue. */
    private ScrapedConcert concertAtNewVenue(String id, String venueSlug, String province) {
        return new ScrapedConcert(id, null, List.of("artist-new"),
            LocalDate.of(2026, 8, 1), "20:00", null, "http://src",
            venueSlug, province,
            "Artist New", null, null, "/" + province + "/locales/" + venueSlug);
    }

    private ScrapedVenue venue(String id) {
        return new ScrapedVenue(id, "Venue Name", null, "City", "Province",
            null, null, null, null, "http://url");
    }

    @Test
    void execute_knownConcertsAreSkipped() {
        when(existingDataReaderPort.existingConcertIds()).thenReturn(Set.of("existing-id"));
        when(existingDataReaderPort.existingArtistIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingVenueIds()).thenReturn(Set.of("barcelona-sala-1"));
        when(concertScraperUseCase.scrape(any(), any(), anyList()))
            .thenReturn(List.of(concertAtKnownVenue("existing-id"), concertAtKnownVenue("new-id")));
        when(venueScraperUseCase.scrapeByUrls(anyList(), anyList())).thenReturn(List.of());
        when(artistEnrichmentUseCase.enrich(anyList(), any(), anyList())).thenReturn(List.of());

        useCase.execute();

        // Only new-id should be written
        verify(stagingWriterPort).writeConcerts(argThat(list -> list.size() == 1), anyList());
    }

    @Test
    void execute_knownVenuesAreNotScrapedAgain() {
        when(existingDataReaderPort.existingConcertIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingArtistIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingVenueIds()).thenReturn(Set.of("barcelona-sala-1"));
        when(concertScraperUseCase.scrape(any(), any(), anyList()))
            .thenReturn(List.of(concertAtKnownVenue("c1")));
        when(venueScraperUseCase.scrapeByUrls(anyList(), anyList())).thenReturn(List.of());
        when(artistEnrichmentUseCase.enrich(anyList(), any(), anyList())).thenReturn(List.of());

        useCase.execute();

        // Venue is already known — scrapeByUrls must be called with an empty list
        verify(venueScraperUseCase).scrapeByUrls(argThat(List::isEmpty), anyList());
    }

    @Test
    void execute_newVenueIsScrapedAndWritten() {
        String newVenueId = "madrid-remo";
        when(existingDataReaderPort.existingConcertIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingArtistIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingVenueIds()).thenReturn(Set.of());
        when(concertScraperUseCase.scrape(any(), any(), anyList()))
            .thenReturn(List.of(concertAtNewVenue("c-new", "remo", "madrid")));
        when(venueScraperUseCase.scrapeByUrls(anyList(), anyList()))
            .thenReturn(List.of(venue(newVenueId)));
        when(artistEnrichmentUseCase.enrich(anyList(), any(), anyList())).thenReturn(List.of());

        useCase.execute();

        // scrapeByUrls called with the new venue URL
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> urlsCaptor = ArgumentCaptor.forClass(List.class);
        verify(venueScraperUseCase).scrapeByUrls(urlsCaptor.capture(), anyList());
        assertThat(urlsCaptor.getValue()).containsExactly("/madrid/locales/remo");

        // New sala written to staging
        verify(stagingWriterPort).writeSalas(argThat(list -> list.size() == 1));
        // New concert written to staging
        verify(stagingWriterPort).writeConcerts(argThat(list -> list.size() == 1), anyList());
    }

    @Test
    void execute_onlyNewArtistSlugsAreEnriched() {
        when(existingDataReaderPort.existingConcertIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingArtistIds()).thenReturn(Set.of("known-artist"));
        when(existingDataReaderPort.existingVenueIds()).thenReturn(Set.of("barcelona-sala-1"));
        when(concertScraperUseCase.scrape(any(), any(), anyList()))
            .thenReturn(List.of(concertAtKnownVenue("c1")));
        when(venueScraperUseCase.scrapeByUrls(anyList(), anyList())).thenReturn(List.of());
        when(artistEnrichmentUseCase.enrich(anyList(), any(), anyList())).thenReturn(List.of());

        useCase.execute();

        verify(artistEnrichmentUseCase).enrich(
            argThat(list -> list.size() == 1),
            eq(Set.of("known-artist")),
            anyList()
        );
    }

    @Test
    void execute_alwaysWritesReport() {
        when(existingDataReaderPort.existingConcertIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingArtistIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingVenueIds()).thenReturn(Set.of());
        when(concertScraperUseCase.scrape(any(), any(), anyList())).thenReturn(List.of());
        when(venueScraperUseCase.scrapeByUrls(anyList(), anyList())).thenReturn(List.of());
        when(artistEnrichmentUseCase.enrich(anyList(), any(), anyList())).thenReturn(List.of());

        useCase.execute();

        verify(discrepancyReporterPort).writeReport(anyList(), any(RunMetadata.class));
    }

    @Test
    void execute_passesPriceThroughFromScrapedConcert() {
        // [RED → GREEN] Given a new scraped concert with price "15€",
        // the resulting Concert.price() MUST equal "15€" (not null).
        String venueId = "madrid-remo";
        ScrapedConcert scraped = new ScrapedConcert(
            "c-new", null, List.of("artist-new"),
            LocalDate.of(2026, 8, 1), "21:00", "15€",
            "http://src", "remo", "madrid",
            "Artist New", null, null, "/madrid/locales/remo"
        );
        ScrapedVenue venue = new ScrapedVenue(
            venueId, "Sala Remo", null, "Madrid", "Madrid",
            null, null, null, null, "https://conciertos.club/madrid/locales/remo"
        );

        when(existingDataReaderPort.existingConcertIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingArtistIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingVenueIds()).thenReturn(Set.of());
        when(concertScraperUseCase.scrape(any(), any(), anyList()))
            .thenReturn(List.of(scraped));
        when(venueScraperUseCase.scrapeByUrls(anyList(), anyList()))
            .thenReturn(List.of(venue));
        when(artistEnrichmentUseCase.enrich(anyList(), any(), anyList())).thenReturn(List.of());

        useCase.execute();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Concert>> concertCaptor = ArgumentCaptor.forClass(List.class);
        verify(stagingWriterPort).writeConcerts(concertCaptor.capture(), anyList());

        List<Concert> written = concertCaptor.getValue();
        assertThat(written).hasSize(1);
        assertThat(written.get(0).price()).isEqualTo("15€");
    }
}
