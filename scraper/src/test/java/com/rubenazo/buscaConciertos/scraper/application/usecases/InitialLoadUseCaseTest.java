package com.rubenazo.buscaConciertos.scraper.application.usecases;

import com.rubenazo.buscaConciertos.scraper.application.ports.out.DiscrepancyReporterPort;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.RunMetadata;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.StagingWriterPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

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
}
