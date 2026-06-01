package com.rubenazo.buscaConciertos.application;

import com.rubenazo.buscaConciertos.application.ports.out.ArtistWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.ConcertWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.DataQualityWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SalaConciertoWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SyncMetadataWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SyncRunPort;
import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.domain.DataQuality;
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
import org.mockito.ArgumentCaptor;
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

import static org.assertj.core.api.Assertions.assertThat;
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

    // --- Phase 3.1 [RED]: buildQualityIssues assigns severity from FieldSeverity ---

    @Test
    void buildQualityIssues_assignsSeverityFromFieldSeverityMap() {
        String runId = "run-1";
        setupHappyPath();

        // Override: venue returns one with missing address (severe) and image_url (non-severe)
        ScrapedVenue venue = new ScrapedVenue(
            "madrid-sala-one", "Sala One", null,  // address=null -> severe
            "Madrid", "madrid", 40.4, -3.7, null, null,
            "https://example.com/madrid/locales/sala-one"
        );
        when(venueScraperUseCase.scrapeByUrls(anyList(), anyList()))
            .thenReturn(List.of(venue));

        // Artist with genre (enriched) but missing image_url -> image_url is non_severe
        ScrapedArtist artist = new ScrapedArtist(
            "artist-one", "Artist One", "rock", null, null,
            "https://example.com/concert-1", "A great artist"
        );
        when(artistEnrichmentUseCase.enrich(anyList(), anySet(), anyList()))
            .thenReturn(List.of(artist));

        syncUseCase.execute(runId);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<DataQuality>> captor = ArgumentCaptor.forClass(List.class);
        verify(qualityWriter).saveAll(captor.capture());

        List<DataQuality> issues = captor.getValue();
        // sala missing address -> severe
        DataQuality addressIssue = issues.stream()
            .filter(i -> "sala".equals(i.entityType()) && "address".equals(i.field()))
            .findFirst().orElseThrow(() -> new AssertionError("No address issue found"));
        assertThat(addressIssue.severity()).isEqualTo("severe");

        // artist missing image_url -> non_severe
        DataQuality imageIssue = issues.stream()
            .filter(i -> "artist".equals(i.entityType()) && "image_url".equals(i.field()))
            .findFirst().orElseThrow(() -> new AssertionError("No image_url issue found"));
        assertThat(imageIssue.severity()).isEqualTo("non_severe");
    }

    // --- Phase 3.3 [RED]: venue detail failure creates partial sala and concert ---

    @Test
    void venueDetailFailure_createsPartialSalaAndConcert() {
        String runId = "run-1";
        when(existingDataReaderPort.existingConcertIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingVenueIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingArtistIds()).thenReturn(Set.of());
        when(existingDataReaderPort.enrichedArtistIds()).thenReturn(Set.of());
        when(concertWriter.deleteBeforeDate(any())).thenReturn(0);

        ScrapedConcert concert = new ScrapedConcert(
            "concert-1", "madrid-sala-failure", List.of("artist-1"),
            LocalDate.of(2026, 6, 15), "20:00", "20€",
            "https://example.com/concert-1",
            "Sala Failure", "madrid", "Artist One", "rock",
            "https://img.jpg", "/madrid/locales/sala-failure"
        );
        when(concertScraperUseCase.scrape(any(), any(), anyList()))
            .thenReturn(List.of(concert));

        // Venue detail scraping returns empty — simulates failure
        when(venueScraperUseCase.scrapeByUrls(anyList(), anyList()))
            .thenReturn(List.of());

        ScrapedArtist artist = new ScrapedArtist(
            "artist-one", "Artist One", "rock", null, null,
            "https://example.com/concert-1", "A great artist"
        );
        when(artistEnrichmentUseCase.enrich(anyList(), anySet(), anyList()))
            .thenReturn(List.of(artist));

        syncUseCase.execute(runId);

        // Partial sala was upserted
        ArgumentCaptor<SalaConcierto> salaCaptor = ArgumentCaptor.forClass(SalaConcierto.class);
        verify(salaWriter).upsert(salaCaptor.capture());
        SalaConcierto partialSala = salaCaptor.getValue();
        assertThat(partialSala.name()).isEqualTo("Sala Failure");
        assertThat(partialSala.province()).isEqualTo("madrid");
        assertThat(partialSala.address()).isNull();
        assertThat(partialSala.lat()).isNull();
        assertThat(partialSala.lng()).isNull();

        // Severe data quality rows for address, lat, lng
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<DataQuality>> qualityCaptor = ArgumentCaptor.forClass(List.class);
        verify(qualityWriter).saveAll(qualityCaptor.capture());
        List<DataQuality> issues = qualityCaptor.getValue();
        assertThat(issues).anySatisfy(dq ->
            assertThat(dq.entityType()).isEqualTo("sala")
        );
        List<DataQuality> severeIssues = issues.stream()
            .filter(i -> "sala".equals(i.entityType()) && "severe".equals(i.severity()))
            .toList();
        assertThat(severeIssues).extracting(DataQuality::field)
            .contains("address", "lat", "lng");

        // Concert was persisted
        verify(concertWriter).upsert(any(Concert.class));

        // Run completed
        verify(syncRunPort).complete(eq(runId), anyInt(), anyInt(), anyInt(), anyInt(), anyInt());
    }

    // --- Phase 3.5 [RED]: stub artist gets severe data_quality for genre ---

    @Test
    void stubArtist_getsSevereDataQualityForGenre() {
        String runId = "run-1";
        when(existingDataReaderPort.existingConcertIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingVenueIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingArtistIds()).thenReturn(Set.of());
        when(existingDataReaderPort.enrichedArtistIds()).thenReturn(Set.of());
        when(concertWriter.deleteBeforeDate(any())).thenReturn(0);

        ScrapedConcert concert = new ScrapedConcert(
            "concert-1", "sala-1", List.of("banda-x"),
            LocalDate.of(2026, 6, 15), "20:00", "20€",
            "https://example.com/concert-1",
            "Sala One", "madrid", "Banda X", "rock",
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

        // Enrichment fails — banda-x becomes a stub artist
        when(artistEnrichmentUseCase.enrich(anyList(), anySet(), anyList()))
            .thenReturn(List.of());

        syncUseCase.execute(runId);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<DataQuality>> captor = ArgumentCaptor.forClass(List.class);
        verify(qualityWriter).saveAll(captor.capture());
        List<DataQuality> issues = captor.getValue();

        DataQuality genreIssue = issues.stream()
            .filter(i -> "artist".equals(i.entityType()) && "banda-x".equals(i.entityId()) && "genre".equals(i.field()))
            .findFirst().orElseThrow(() -> new AssertionError("No genre issue for banda-x"));
        assertThat(genreIssue.severity()).isEqualTo("severe");
    }

    // --- Phase 3.7 [RED]: sync run counter includes partial sala concerts ---

    @Test
    void syncRunCounter_includesPartialSalaConcerts() {
        String runId = "run-1";
        when(existingDataReaderPort.existingConcertIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingVenueIds()).thenReturn(Set.of());
        when(existingDataReaderPort.existingArtistIds()).thenReturn(Set.of());
        when(existingDataReaderPort.enrichedArtistIds()).thenReturn(Set.of());
        when(concertWriter.deleteBeforeDate(any())).thenReturn(0);

        ScrapedConcert concert = new ScrapedConcert(
            "concert-partial", "madrid-sala-fail", List.of("artist-1"),
            LocalDate.of(2026, 6, 15), "20:00", "20€",
            "https://example.com/concert-partial",
            "Sala Fail", "madrid", "Artist One", "rock",
            "https://img.jpg", "/madrid/locales/sala-fail"
        );
        when(concertScraperUseCase.scrape(any(), any(), anyList()))
            .thenReturn(List.of(concert));

        when(venueScraperUseCase.scrapeByUrls(anyList(), anyList()))
            .thenReturn(List.of());

        ScrapedArtist artist = new ScrapedArtist(
            "artist-one", "Artist One", "rock", null, null,
            "https://example.com/concert-partial", "A great artist"
        );
        when(artistEnrichmentUseCase.enrich(anyList(), anySet(), anyList()))
            .thenReturn(List.of(artist));

        syncUseCase.execute(runId);

        // The count passed to complete() must include the partial sala concert
        ArgumentCaptor<Integer> concertsCountCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(syncRunPort).complete(eq(runId), anyInt(), anyInt(), concertsCountCaptor.capture(), anyInt(), anyInt());
        assertThat(concertsCountCaptor.getValue()).isEqualTo(1);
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
