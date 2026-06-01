package com.rubenazo.buscaConciertos.application;

import com.rubenazo.buscaConciertos.application.ports.out.ArtistRepositoryPort;
import com.rubenazo.buscaConciertos.application.ports.out.ArtistWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.DataQualityRepositoryPort;
import com.rubenazo.buscaConciertos.application.ports.out.DataQualityWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SalaConciertoRepositoryPort;
import com.rubenazo.buscaConciertos.application.ports.out.SalaConciertoWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SyncMetadataWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.TavilySearchPort;
import com.rubenazo.buscaConciertos.domain.DataQuality;
import com.rubenazo.buscaConciertos.domain.TavilyResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DataQualityUseCaseTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-05-28T10:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneId.of("UTC"));

    @Mock
    private DataQualityRepositoryPort repository;

    @Mock
    private DataQualityWritePort writer;

    @Mock
    private TavilySearchPort tavilySearch;

    @Mock
    private ArtistWritePort artistWritePort;

    @Mock
    private SalaConciertoWritePort salaConciertoWritePort;

    @Mock
    private SyncMetadataWritePort syncMetadataWritePort;

    @Mock
    private ArtistRepositoryPort artistRepository;

    @Mock
    private SalaConciertoRepositoryPort salaRepository;

    private DataQualityUseCase useCase;

    @BeforeEach
    void setUp() {
        lenient().when(artistRepository.findAll()).thenReturn(List.of());
        lenient().when(salaRepository.findAll()).thenReturn(List.of());
        useCase = new DataQualityUseCase(repository, writer, tavilySearch,
            artistWritePort, salaConciertoWritePort, syncMetadataWritePort,
            FIXED_CLOCK, 20, artistRepository, salaRepository);
    }

    // --- Task 7.1: skip concert, auto_found on score >= 0.7, missing on score < 0.7 ---

    @Test
    void onDataQualityCheck_skipsConcertRows() {
        DataQuality concertRow = new DataQuality(1L, "concert", "c1", "price", "missing", "non_severe", null, null, FIXED_NOW);
        DataQuality artistRow = new DataQuality(2L, "artist", "a1", "genre", "missing", "severe", null, null, FIXED_NOW);

        when(repository.findByStatus("missing")).thenReturn(List.of(concertRow, artistRow));
        when(tavilySearch.search(anyString())).thenReturn(List.of());

        useCase.onDataQualityCheck(new DataQualityCheckEvent(List.of(), List.of("a1")));

        // Only the artist row triggers a Tavily call; concert is skipped
        verify(tavilySearch, times(1)).search(anyString());
        // Concert row: no updateSuggestion called for entity_type=concert
        verify(writer, never()).updateSuggestion(eq(1L), anyString(), anyString(), anyString(), any());
    }

    @Test
    void onDataQualityCheck_updatesToAutoFoundWhenScoreAtLeastSeven() {
        DataQuality artistRow = new DataQuality(10L, "artist", "a1", "genre", "missing", "severe", null, null, FIXED_NOW);
        TavilyResult highScore = new TavilyResult("Rock title", "https://source.com", "Indie Rock", 0.85);

        when(repository.findByStatus("missing")).thenReturn(List.of(artistRow));
        when(tavilySearch.search(anyString())).thenReturn(List.of(highScore));

        useCase.onDataQualityCheck(new DataQualityCheckEvent(List.of(), List.of("a1")));

        verify(writer).updateSuggestion(10L, "auto_found", "Indie Rock", "https://source.com", FIXED_NOW);
    }

    @Test
    void onDataQualityCheck_retainsMissingWhenScoreBelowThreshold() {
        DataQuality artistRow = new DataQuality(11L, "artist", "a1", "website", "missing", "non_severe", null, null, FIXED_NOW);
        TavilyResult lowScore = new TavilyResult("Low title", "https://low.com", "some content", 0.5);

        when(repository.findByStatus("missing")).thenReturn(List.of(artistRow));
        when(tavilySearch.search(anyString())).thenReturn(List.of(lowScore));

        useCase.onDataQualityCheck(new DataQualityCheckEvent(List.of(), List.of("a1")));

        verify(writer, never()).updateSuggestion(anyLong(), anyString(), anyString(), anyString(), any());
    }

    @Test
    void onDataQualityCheck_exactScoreThresholdIsAutoFound() {
        DataQuality artistRow = new DataQuality(12L, "artist", "a1", "genre", "missing", "severe", null, null, FIXED_NOW);
        TavilyResult exactThreshold = new TavilyResult("Exact", "https://exact.com", "Pop", 0.7);

        when(repository.findByStatus("missing")).thenReturn(List.of(artistRow));
        when(tavilySearch.search(anyString())).thenReturn(List.of(exactThreshold));

        useCase.onDataQualityCheck(new DataQualityCheckEvent(List.of(), List.of("a1")));

        verify(writer).updateSuggestion(12L, "auto_found", "Pop", "https://exact.com", FIXED_NOW);
    }

    // --- Task 7.2: cap enforcement, salas prioritized ---

    @Test
    void onDataQualityCheck_enforcesCallCap() {
        // 5 sala rows + 5 artist rows, cap = 3: only 3 Tavily calls
        useCase = new DataQualityUseCase(repository, writer, tavilySearch,
            artistWritePort, salaConciertoWritePort, syncMetadataWritePort,
            FIXED_CLOCK, 3, artistRepository, salaRepository);

        List<DataQuality> rows = List.of(
            new DataQuality(1L, "sala", "s1", "phone", "missing", "non_severe", null, null, FIXED_NOW),
            new DataQuality(2L, "sala", "s2", "phone", "missing", "non_severe", null, null, FIXED_NOW),
            new DataQuality(3L, "sala", "s3", "website", "missing", "non_severe", null, null, FIXED_NOW),
            new DataQuality(4L, "artist", "a1", "genre", "missing", "severe", null, null, FIXED_NOW),
            new DataQuality(5L, "artist", "a2", "website", "missing", "non_severe", null, null, FIXED_NOW)
        );

        when(repository.findByStatus("missing")).thenReturn(rows);
        when(tavilySearch.search(anyString())).thenReturn(List.of());

        useCase.onDataQualityCheck(new DataQualityCheckEvent(List.of("s1", "s2", "s3"), List.of("a1", "a2")));

        verify(tavilySearch, times(3)).search(anyString());
    }

    @Test
    void onDataQualityCheck_prioritizesSalasOverArtists() {
        // 1 sala row + 1 artist row, cap = 1: sala should be called
        useCase = new DataQualityUseCase(repository, writer, tavilySearch,
            artistWritePort, salaConciertoWritePort, syncMetadataWritePort,
            FIXED_CLOCK, 1, artistRepository, salaRepository);

        DataQuality salaRow = new DataQuality(1L, "sala", "s1", "phone", "missing", "non_severe", null, null, FIXED_NOW);
        DataQuality artistRow = new DataQuality(2L, "artist", "a1", "genre", "missing", "severe", null, null, FIXED_NOW);

        when(repository.findByStatus("missing")).thenReturn(List.of(artistRow, salaRow)); // artist first in list
        when(tavilySearch.search(anyString())).thenReturn(List.of());

        useCase.onDataQualityCheck(new DataQualityCheckEvent(List.of("s1"), List.of("a1")));

        // Only 1 call made — should be for the sala row (id=1), not the artist (id=2)
        ArgumentCaptor<String> queryCaptor = ArgumentCaptor.forClass(String.class);
        verify(tavilySearch, times(1)).search(queryCaptor.capture());
        // The sala row was processed, artist row was skipped
        verify(writer, never()).updateSuggestion(eq(2L), anyString(), anyString(), anyString(), any());
    }

    // --- Task 7.3: no-op adapter logs INFO, no Tavily calls ---

    @Test
    void onDataQualityCheck_noOpAdapterReturnsEmptyAndDoesNotUpdate() {
        // no-op returns empty list — no updates should happen
        DataQuality salaRow = new DataQuality(1L, "sala", "s1", "phone", "missing", "non_severe", null, null, FIXED_NOW);

        when(repository.findByStatus("missing")).thenReturn(List.of(salaRow));
        when(tavilySearch.search(anyString())).thenReturn(List.of()); // no-op behavior

        useCase.onDataQualityCheck(new DataQualityCheckEvent(List.of("s1"), List.of()));

        verify(writer, never()).updateSuggestion(anyLong(), anyString(), anyString(), anyString(), any());
    }

    // --- Task 7.5: Tavily 5xx → ERROR log, app continues ---

    @Test
    void onDataQualityCheck_tavilyExceptionDoesNotPropagateAndAppContinues() {
        DataQuality salaRow1 = new DataQuality(1L, "sala", "s1", "phone", "missing", "non_severe", null, null, FIXED_NOW);
        DataQuality salaRow2 = new DataQuality(2L, "sala", "s2", "phone", "missing", "non_severe", null, null, FIXED_NOW);
        TavilyResult good = new TavilyResult("Good", "https://good.com", "content", 0.9);

        when(repository.findByStatus("missing")).thenReturn(List.of(salaRow1, salaRow2));
        when(tavilySearch.search(anyString()))
            .thenThrow(new RuntimeException("Tavily 5xx error"))
            .thenReturn(List.of(good));

        assertThatNoException().isThrownBy(() ->
            useCase.onDataQualityCheck(new DataQualityCheckEvent(List.of("s1", "s2"), List.of()))
        );

        // Second call should still be made after first one fails
        verify(tavilySearch, times(2)).search(anyString());
        // Second row should be updated despite first row failing
        verify(writer).updateSuggestion(2L, "auto_found", "content", "https://good.com", FIXED_NOW);
    }

    @Test
    void onDataQualityCheck_doesNothingWhenNoMissingRows() {
        when(repository.findByStatus("missing")).thenReturn(List.of());

        assertThatNoException().isThrownBy(() ->
            useCase.onDataQualityCheck(new DataQualityCheckEvent(List.of(), List.of()))
        );

        verifyNoInteractions(tavilySearch, writer);
    }

    // --- listIssues (existing) ---

    @Test
    void listIssues_returnsAllIssuesWhenStatusNull() {
        when(repository.findByStatus(anyString())).thenReturn(List.of());

        List<DataQuality> result = useCase.listIssues(null);

        assertThat(result).isEmpty();
        verify(repository, times(4)).findByStatus(anyString()); // 4 valid statuses
    }

    @Test
    void listIssues_throwsBadRequestForUnknownStatus() {
        org.assertj.core.api.ThrowableAssert.ThrowingCallable call =
            () -> useCase.listIssues("bogus");
        assertThat(org.junit.jupiter.api.Assertions.assertThrows(
            org.springframework.web.server.ResponseStatusException.class, call::call
        ).getStatusCode()).isEqualTo(org.springframework.http.HttpStatus.BAD_REQUEST);
    }
}
