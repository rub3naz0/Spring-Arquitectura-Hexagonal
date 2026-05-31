package com.rubenazo.buscaConciertos.application;

import com.rubenazo.buscaConciertos.application.ports.out.ArtistWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.ConcertWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.DataQualityWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SalaConciertoWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SyncMetadataWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SyncRunPort;
import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.ExistingDataReaderPort;
import com.rubenazo.buscaConciertos.scraper.application.usecases.ArtistEnrichmentUseCase;
import com.rubenazo.buscaConciertos.scraper.application.usecases.ConcertScraperUseCase;
import com.rubenazo.buscaConciertos.scraper.application.usecases.VenueScraperUseCase;
import com.rubenazo.buscaConciertos.scraper.domain.Discrepancy;
import com.rubenazo.buscaConciertos.scraper.domain.ScrapedArtist;
import com.rubenazo.buscaConciertos.scraper.domain.ScrapedConcert;
import com.rubenazo.buscaConciertos.scraper.domain.ScrapedVenue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SyncUseCaseTest {

    @Mock private ExistingDataReaderPort existingDataReaderPort;
    @Mock private ConcertScraperUseCase concertScraperUseCase;
    @Mock private VenueScraperUseCase venueScraperUseCase;
    @Mock private ArtistEnrichmentUseCase artistEnrichmentUseCase;
    @Mock private SalaConciertoWritePort salaWriter;
    @Mock private ArtistWritePort artistWriter;
    @Mock private ConcertWritePort concertWriter;
    @Mock private SyncMetadataWritePort syncMetaWriter;
    @Mock private DataQualityWritePort qualityWriter;
    @Mock private SyncRunPort syncRunPort;
    @Mock private ApplicationEventPublisher eventPublisher;
    @Mock private PlatformTransactionManager txManager;
    @Mock private Clock clock;

    private SyncUseCase syncUseCase;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(Instant.parse("2026-05-30T10:00:00Z"));
        when(clock.getZone()).thenReturn(java.time.ZoneOffset.UTC);
        org.mockito.Mockito.lenient().when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        TransactionTemplate txTemplate = new TransactionTemplate(txManager);
        syncUseCase = new SyncUseCase(
            existingDataReaderPort, concertScraperUseCase, venueScraperUseCase,
            artistEnrichmentUseCase, salaWriter, artistWriter, concertWriter,
            syncMetaWriter, qualityWriter, syncRunPort, eventPublisher, txTemplate, clock, 3
        );
    }

    @Test
    void execute_completesRunOnSuccess() {
        String runId = "run-1";
        setupHappyPath();

        syncUseCase.execute(runId);

        verify(syncRunPort).complete(eq(runId), anyInt(), anyInt(), anyInt(), anyInt(), anyInt());
    }

    @Test
    void execute_upsertsSalasBeforeArtistsBeforeConcerts() {
        String runId = "run-1";
        setupHappyPath();

        syncUseCase.execute(runId);

        InOrder order = inOrder(salaWriter, artistWriter, concertWriter);
        order.verify(salaWriter).upsert(any(SalaConcierto.class));
        order.verify(artistWriter, atLeastOnce()).upsert(any());
        order.verify(concertWriter).upsert(any(Concert.class));
    }

    @Test
    void execute_deletesBeforeDateBeforeUpserts() {
        String runId = "run-1";
        setupHappyPath();

        syncUseCase.execute(runId);

        InOrder order = inOrder(concertWriter, salaWriter);
        order.verify(concertWriter).deleteBeforeDate(any(LocalDate.class));
        order.verify(salaWriter).upsert(any(SalaConcierto.class));
    }

    @Test
    void execute_failsRunOnScraperException() {
        String runId = "run-1";
        when(existingDataReaderPort.existingConcertIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingVenueIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingArtistIds()).thenReturn(Set.of());
        when(existingDataReaderPort.enrichedArtistIds()).thenReturn(Set.of());
        when(concertScraperUseCase.scrape(any(), any(), anyList()))
            .thenThrow(new RuntimeException("Network error"));

        try {
            syncUseCase.execute(runId);
        } catch (RuntimeException ignored) {}

        verify(syncRunPort).fail(eq(runId), anyString());
        verify(syncRunPort, never()).complete(anyString(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt());
    }

    @Test
    void execute_swallowsEnrichmentErrors() {
        String runId = "run-1";
        setupHappyPath();
        when(artistEnrichmentUseCase.enrich(anyList(), anySet(), anyList()))
            .thenThrow(new RuntimeException("Enrichment failed"));

        // Should not throw
        syncUseCase.execute(runId);

        verify(syncRunPort).complete(eq(runId), anyInt(), anyInt(), anyInt(), anyInt(), anyInt());
    }

    // Helper to set up a minimal happy path with one concert, venue, and artist
    private void setupHappyPath() {
        when(existingDataReaderPort.existingConcertIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingVenueIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingArtistIds()).thenReturn(Set.of());
        when(existingDataReaderPort.enrichedArtistIds()).thenReturn(Set.of());
        when(concertWriter.deleteBeforeDate(any())).thenReturn(0);

        ScrapedConcert concert = new ScrapedConcert(
            "concert-1", "sala-1", List.of("artist-1"),
            LocalDate.of(2026, 6, 15), "20:00", "20€",
            "https://example.com/concert-1",
            "Sala One", "madrid", "Artist One", "rock",
            "https://img.jpg", "/madrid/locales/sala-one"
        );
        when(concertScraperUseCase.scrape(any(), any(), anyList()))
            .thenReturn(List.of(concert));

        ScrapedVenue venue = new ScrapedVenue(
            "madrid-sala-one", "Sala One", "Calle Mayor 1",
            "Madrid", "madrid", 40.4, -3.7, null, null,
            "https://example.com/madrid/locales/sala-one"
        );
        when(venueScraperUseCase.scrapeByUrls(anyList(), anyList()))
            .thenReturn(List.of(venue));

        ScrapedArtist artist = new ScrapedArtist(
            "artist-one", "Artist One", "rock", null, null,
            "https://example.com/concert-1", "A great artist"
        );
        when(artistEnrichmentUseCase.enrich(anyList(), anySet(), anyList()))
            .thenReturn(List.of(artist));
    }
}
