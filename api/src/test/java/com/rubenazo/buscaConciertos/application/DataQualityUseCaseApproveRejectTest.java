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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DataQualityUseCaseApproveRejectTest {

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
        useCase = new DataQualityUseCase(
            repository, writer, tavilySearch,
            artistWritePort, salaConciertoWritePort, syncMetadataWritePort,
            FIXED_CLOCK, 20, artistRepository, salaRepository
        );
    }

    // --- approve: 404 when not found ---

    @Test
    void approve_throws404WhenIdNotFound() {
        when(repository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> useCase.approve(999L))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND));
    }

    // --- approve: 409 when already approved ---

    @Test
    void approve_throws409WhenAlreadyApproved() {
        DataQuality dq = new DataQuality(2L, "sala", "s1", "phone", "approved",
                "non_severe", "+34 91 000", "https://src.com", FIXED_NOW);
        when(repository.findById(2L)).thenReturn(Optional.of(dq));

        assertThatThrownBy(() -> useCase.approve(2L))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT));
    }

    // --- approve: 409 when already rejected ---

    @Test
    void approve_throws409WhenAlreadyRejected() {
        DataQuality dq = new DataQuality(3L, "artist", "a1", "genre", "rejected",
                "severe", null, null, FIXED_NOW);
        when(repository.findById(3L)).thenReturn(Optional.of(dq));

        assertThatThrownBy(() -> useCase.approve(3L))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT));
    }

    // --- approve: sala phone — writes field + bumps sync ---

    @Test
    void approve_salaPhone_writesFieldAndBumpsSyncMeta() {
        DataQuality dq = new DataQuality(1L, "sala", "s1", "phone", "auto_found",
                "non_severe", "+34 91 123 4567", "https://src.com", FIXED_NOW);
        when(repository.findById(1L)).thenReturn(Optional.of(dq));

        useCase.approve(1L);

        verify(salaConciertoWritePort).updateField("s1", "phone", "+34 91 123 4567", FIXED_NOW);
        verify(writer).updateStatus(1L, "approved", FIXED_NOW);
        verify(syncMetadataWritePort).updateLastModified(eq("salas-concierto"), eq(FIXED_NOW));
        verifyNoInteractions(artistWritePort);
    }

    // --- approve: artist genre — writes field + bumps sync ---

    @Test
    void approve_artistGenre_writesFieldAndBumpsSyncMeta() {
        DataQuality dq = new DataQuality(5L, "artist", "a1", "genre", "auto_found",
                "severe", "Indie Rock", "https://src.com", FIXED_NOW);
        when(repository.findById(5L)).thenReturn(Optional.of(dq));

        useCase.approve(5L);

        verify(artistWritePort).updateField("a1", "genre", "Indie Rock", FIXED_NOW);
        verify(writer).updateStatus(5L, "approved", FIXED_NOW);
        verify(syncMetadataWritePort).updateLastModified(eq("artists"), eq(FIXED_NOW));
        verifyNoInteractions(salaConciertoWritePort);
    }

    // --- approve: sync bump fires even if value was already equal ---

    @Test
    void approve_alwaysBumpsSyncEvenIfValueUnchanged() {
        DataQuality dq = new DataQuality(6L, "sala", "s2", "phone", "missing",
                "non_severe", "+34 91 000 0000", "https://src.com", FIXED_NOW);
        when(repository.findById(6L)).thenReturn(Optional.of(dq));

        useCase.approve(6L);

        verify(syncMetadataWritePort).updateLastModified(eq("salas-concierto"), any(Instant.class));
    }

    // --- reject: 404 when not found ---

    @Test
    void reject_throws404WhenIdNotFound() {
        when(repository.findById(888L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> useCase.reject(888L))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND));
    }

    // --- reject: 409 when already approved ---

    @Test
    void reject_throws409WhenAlreadyApproved() {
        DataQuality dq = new DataQuality(7L, "sala", "s1", "phone", "approved",
                "non_severe", "+34 91 000", "https://src.com", FIXED_NOW);
        when(repository.findById(7L)).thenReturn(Optional.of(dq));

        assertThatThrownBy(() -> useCase.reject(7L))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT));
    }

    // --- reject: 409 when already rejected ---

    @Test
    void reject_throws409WhenAlreadyRejected() {
        DataQuality dq = new DataQuality(8L, "artist", "a1", "genre", "rejected",
                "severe", null, null, FIXED_NOW);
        when(repository.findById(8L)).thenReturn(Optional.of(dq));

        assertThatThrownBy(() -> useCase.reject(8L))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT));
    }

    // --- reject: happy path — only updateStatus, NO entity write, NO sync bump ---

    @Test
    void reject_updatesStatusOnlyAndDoesNotTouchEntityOrSync() {
        DataQuality dq = new DataQuality(3L, "sala", "s1", "phone", "auto_found",
                "non_severe", "+34 91 000", "https://src.com", FIXED_NOW);
        when(repository.findById(3L)).thenReturn(Optional.of(dq));

        useCase.reject(3L);

        verify(writer).updateStatus(3L, "rejected", FIXED_NOW);
        verifyNoInteractions(salaConciertoWritePort, artistWritePort, syncMetadataWritePort);
    }
}
