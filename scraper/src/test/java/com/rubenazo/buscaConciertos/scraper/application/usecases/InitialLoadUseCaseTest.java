package com.rubenazo.buscaConciertos.scraper.application.usecases;

import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.DiscrepancyReporterPort;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.RunMetadata;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.StagingWriterPort;
import com.rubenazo.buscaConciertos.scraper.domain.ScrapedConcert;
import com.rubenazo.buscaConciertos.scraper.domain.ScrapedVenue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InitialLoadUseCaseTest {

    @Mock VenueScraperUseCase venueScraperUseCase;
    @Mock ConcertScraperUseCase concertScraperUseCase;
    @Mock ArtistEnrichmentUseCase artistEnrichmentUseCase;
    @Mock StagingWriterPort stagingWriterPort;
    @Mock DiscrepancyReporterPort discrepancyReporterPort;

    private InitialLoadUseCase useCase;

    @BeforeEach
    void setUp() {
        useCase = new InitialLoadUseCase(
            venueScraperUseCase, concertScraperUseCase, artistEnrichmentUseCase,
            stagingWriterPort, discrepancyReporterPort,
            1,
            "initial"
        );
    }

    @Test
    void execute_orchestratesInCorrectOrder() {
        when(concertScraperUseCase.scrape(any(LocalDate.class), any(LocalDate.class), anyList())).thenReturn(List.of());
        when(venueScraperUseCase.scrapeByUrls(anyList(), anyList())).thenReturn(List.of());
        when(artistEnrichmentUseCase.enrich(anyList(), any(), anyList())).thenReturn(List.of());

        useCase.execute();

        InOrder inOrder = inOrder(concertScraperUseCase, venueScraperUseCase, artistEnrichmentUseCase,
            stagingWriterPort, discrepancyReporterPort);
        inOrder.verify(concertScraperUseCase).scrape(any(LocalDate.class), any(LocalDate.class), anyList());
        inOrder.verify(venueScraperUseCase).scrapeByUrls(anyList(), anyList());
        inOrder.verify(artistEnrichmentUseCase).enrich(anyList(), any(), anyList());
        inOrder.verify(stagingWriterPort).writeSalas(anyList());
        inOrder.verify(stagingWriterPort).writeArtists(anyList());
        inOrder.verify(stagingWriterPort).writeConcerts(anyList(), anyList());
        inOrder.verify(discrepancyReporterPort).writeReport(anyList(), any(RunMetadata.class));
    }

    @Test
    void execute_allThreeWriteCallsAreMade() {
        when(concertScraperUseCase.scrape(any(LocalDate.class), any(LocalDate.class), anyList())).thenReturn(List.of());
        when(venueScraperUseCase.scrapeByUrls(anyList(), anyList())).thenReturn(List.of());
        when(artistEnrichmentUseCase.enrich(anyList(), any(), anyList())).thenReturn(List.of());

        useCase.execute();

        verify(stagingWriterPort).writeSalas(anyList());
        verify(stagingWriterPort).writeArtists(anyList());
        verify(stagingWriterPort).writeConcerts(anyList(), anyList());
        verify(discrepancyReporterPort).writeReport(anyList(), any(RunMetadata.class));
    }

    @Test
    void execute_passesPriceThroughFromScrapedConcert() {
        // [RED → GREEN] Given a scraped concert with price "12€",
        // the resulting Concert.price() MUST equal "12€" (not null).
        String venueId = "barcelona-sala-apolo";
        ScrapedConcert scraped = new ScrapedConcert(
            "c1", null, List.of("artist-1"),
            LocalDate.of(2026, 6, 15), "21:00", "12€",
            "http://src", "Sala Apolo", "Barcelona",
            "Artist", "Rock", null, "/barcelona/locales/sala-apolo"
        );
        ScrapedVenue venue = new ScrapedVenue(
            venueId, "Sala Apolo", null, "Barcelona", "Barcelona",
            null, null, null, null, "https://conciertos.club/barcelona/locales/sala-apolo"
        );

        when(concertScraperUseCase.scrape(any(LocalDate.class), any(LocalDate.class), anyList()))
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
        assertThat(written.get(0).price()).isEqualTo("12€");
    }
}
