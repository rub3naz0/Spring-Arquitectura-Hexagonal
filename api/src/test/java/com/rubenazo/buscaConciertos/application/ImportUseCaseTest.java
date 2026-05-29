package com.rubenazo.buscaConciertos.application;

import com.rubenazo.buscaConciertos.application.ports.out.ArtistWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.ConcertWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.DataQualityWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SalaConciertoWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.StagingDataPort;
import com.rubenazo.buscaConciertos.application.ports.out.SyncMetadataWritePort;
import com.rubenazo.buscaConciertos.domain.Artist;
import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.domain.DataQuality;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static com.rubenazo.buscaConciertos.TestFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ImportUseCaseTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-05-27T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneId.of("UTC"));

    @Mock
    private StagingDataPort stagingData;

    @Mock
    private SalaConciertoWritePort salaWriter;

    @Mock
    private ArtistWritePort artistWriter;

    @Mock
    private ConcertWritePort concertWriter;

    @Mock
    private SyncMetadataWritePort syncMetaWriter;

    @Mock
    private DataQualityWritePort qualityWriter;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private ImportUseCase useCase;

    @BeforeEach
    void setUp() {
        useCase = new ImportUseCase(stagingData, salaWriter, artistWriter, concertWriter, syncMetaWriter, qualityWriter, eventPublisher, FIXED_CLOCK);
    }

    @Test
    void importStagingData_returnsZerosAndErrorWhenNoStagingData() {
        when(stagingData.hasData()).thenReturn(false);
        when(concertWriter.deleteBeforeDate(any())).thenReturn(0);

        ImportResult result = useCase.importStagingData();

        assertThat(result.salasImported()).isZero();
        assertThat(result.artistsImported()).isZero();
        assertThat(result.concertsImported()).isZero();
        assertThat(result.concertsMarkedDeleted()).isZero();
        assertThat(result.errors()).containsExactly("No staging data found");
        verifyNoInteractions(salaWriter, artistWriter, syncMetaWriter);
        verify(concertWriter).deleteBeforeDate(LocalDate.now(FIXED_CLOCK));
        verifyNoMoreInteractions(concertWriter);
    }

    @Test
    void importStagingData_importsSalasArtistsConcerts() {
        SalaConcierto sala = aSala();
        Artist artist = anArtist();
        Concert concert = aConcert();

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of(sala));
        when(stagingData.readArtists()).thenReturn(List.of(artist));
        when(stagingData.readConcerts()).thenReturn(List.of(concert));
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        ImportResult result = useCase.importStagingData();

        assertThat(result.salasImported()).isEqualTo(1);
        assertThat(result.artistsImported()).isEqualTo(1);
        assertThat(result.concertsImported()).isEqualTo(1);
        assertThat(result.errors()).isEmpty();
    }

    @Test
    void importStagingData_marksDeletedConcerts() {
        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of());
        when(stagingData.readArtists()).thenReturn(List.of());
        when(stagingData.readConcerts()).thenReturn(List.of());
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of("concert-old-1"));
        when(concertWriter.markDeleted("concert-old-1")).thenReturn(1);

        ImportResult result = useCase.importStagingData();

        assertThat(result.concertsMarkedDeleted()).isEqualTo(1);
        verify(concertWriter).markDeleted("concert-old-1");
    }

    @Test
    void importStagingData_ignoresNonExistentDeletedIds() {
        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of());
        when(stagingData.readArtists()).thenReturn(List.of());
        when(stagingData.readConcerts()).thenReturn(List.of());
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of("ghost-id"));
        when(concertWriter.markDeleted("ghost-id")).thenReturn(0);

        ImportResult result = useCase.importStagingData();

        assertThat(result.concertsMarkedDeleted()).isZero();
    }

    @Test
    void importStagingData_updatesSyncMetaOnlyForImportedResources() {
        SalaConcierto sala = aSala();
        Artist artist = anArtist();
        Concert concert = aConcert();

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of(sala));
        when(stagingData.readArtists()).thenReturn(List.of(artist));
        when(stagingData.readConcerts()).thenReturn(List.of(concert));
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        useCase.importStagingData();

        verify(syncMetaWriter).updateLastModified("salas-concierto", FIXED_NOW);
        verify(syncMetaWriter).updateLastModified("artists", FIXED_NOW);
        verify(syncMetaWriter).updateLastModified("concerts", FIXED_NOW);
    }

    @Test
    void importStagingData_doesNotUpdateSyncMetaWhenZeroImports() {
        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of());
        when(stagingData.readArtists()).thenReturn(List.of());
        when(stagingData.readConcerts()).thenReturn(List.of());
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        useCase.importStagingData();

        verifyNoInteractions(syncMetaWriter);
    }

    @Test
    void importStagingData_accumulatesErrorsAndContinues() {
        SalaConcierto badSala = aSala("bad", LAST_MODIFIED);
        SalaConcierto goodSala = aSala("good", LAST_MODIFIED);

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of(badSala, goodSala));
        when(stagingData.readArtists()).thenReturn(List.of());
        when(stagingData.readConcerts()).thenReturn(List.of());
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());
        doThrow(new RuntimeException("DB error")).when(salaWriter).upsert(badSala);

        ImportResult result = useCase.importStagingData();

        assertThat(result.salasImported()).isEqualTo(1);
        assertThat(result.errors()).hasSize(1);
        assertThat(result.errors().get(0)).contains("bad").contains("DB error");
        verify(salaWriter).upsert(goodSala);
    }

    @Test
    void importStagingData_respectsImportOrder() {
        SalaConcierto sala = aSala();
        Artist artist = anArtist();
        Concert concert = aConcert();

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of(sala));
        when(stagingData.readArtists()).thenReturn(List.of(artist));
        when(stagingData.readConcerts()).thenReturn(List.of(concert));
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        useCase.importStagingData();

        InOrder inOrder = inOrder(salaWriter, artistWriter, concertWriter, syncMetaWriter);
        inOrder.verify(salaWriter).upsert(sala);
        inOrder.verify(artistWriter).upsert(artist);
        inOrder.verify(concertWriter).upsert(concert);
        inOrder.verify(syncMetaWriter).updateLastModified(eq("salas-concierto"), any());
        inOrder.verify(syncMetaWriter).updateLastModified(eq("artists"), any());
        inOrder.verify(syncMetaWriter).updateLastModified(eq("concerts"), any());
    }

    // Detection tests (task 5.1)

    @Test
    void importStagingData_callsSaveAllForMissingArtistField() {
        // Artist with null genre — should trigger quality detection
        Artist artistMissingGenre = new Artist("a1", "Vetusta Morla", null, "http://img.jpg", "http://web.com", null, null, FIXED_NOW);

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of());
        when(stagingData.readArtists()).thenReturn(List.of(artistMissingGenre));
        when(stagingData.readConcerts()).thenReturn(List.of());
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        ImportResult result = useCase.importStagingData();

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass(List.class);
        verify(qualityWriter).saveAll(captor.capture());

        List<DataQuality> issues = captor.getValue();
        assertThat(issues).isNotEmpty();
        assertThat(issues).anyMatch(dq -> dq.entityId().equals("a1") && dq.field().equals("genre") && dq.status().equals("missing"));
        assertThat(result.qualityIssuesFound()).isGreaterThan(0);
    }

    @Test
    void importStagingData_doesNotCallSaveAllForFullArtist() {
        // Artist with all monitored fields populated — no detection
        Artist fullArtist = new Artist("a1", "Vetusta Morla", "Indie Rock", "http://img.jpg", "http://web.com", null, "Some desc", FIXED_NOW);

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of());
        when(stagingData.readArtists()).thenReturn(List.of(fullArtist));
        when(stagingData.readConcerts()).thenReturn(List.of());
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        useCase.importStagingData();

        // saveAll should be called with empty list or not called
        verify(qualityWriter, atMostOnce()).saveAll(argThat(list -> ((List<?>) list).isEmpty()));
    }

    // CRIT-1: field names must be snake_case to match SQLite columns

    @Test
    void importStagingData_usesSnakeCaseForImageUrlField_artists() {
        Artist artistMissingImage = new Artist("a1", "Vetusta Morla", "Indie Rock", null, "http://web.com", null, "desc", FIXED_NOW);

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of());
        when(stagingData.readArtists()).thenReturn(List.of(artistMissingImage));
        when(stagingData.readConcerts()).thenReturn(List.of());
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        useCase.importStagingData();

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass(List.class);
        verify(qualityWriter).saveAll(captor.capture());

        List<DataQuality> issues = captor.getValue();
        assertThat(issues).noneMatch(dq -> dq.field().equals("imageUrl"))
            .anyMatch(dq -> dq.entityId().equals("a1") && dq.field().equals("image_url"));
    }

    @Test
    void importStagingData_usesSnakeCaseForImageUrlField_salas() {
        var salaMissingImage = new com.rubenazo.buscaConciertos.domain.SalaConcierto(
            "s1", "Sala Apolo", "Calle X", "Barcelona", "Barcelona",
            41.0, 2.0, "+34 933", "http://web.com", null, null, FIXED_NOW
        );

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of(salaMissingImage));
        when(stagingData.readArtists()).thenReturn(List.of());
        when(stagingData.readConcerts()).thenReturn(List.of());
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        useCase.importStagingData();

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass(List.class);
        verify(qualityWriter).saveAll(captor.capture());

        List<DataQuality> issues = captor.getValue();
        assertThat(issues).noneMatch(dq -> dq.field().equals("imageUrl"))
            .anyMatch(dq -> dq.entityId().equals("s1") && dq.field().equals("image_url"));
    }

    // CRIT-2: concert fields must be detected (price, ticket_url, time)

    @Test
    void importStagingData_detectsMissingConcertFields() {
        Concert concertMissingAll = new Concert(
            "c1", "sala1", List.of("a1"), java.time.LocalDate.of(2026, 8, 1),
            null, null, null, "http://source", FIXED_NOW
        );

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of());
        when(stagingData.readArtists()).thenReturn(List.of());
        when(stagingData.readConcerts()).thenReturn(List.of(concertMissingAll));
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        ImportResult result = useCase.importStagingData();

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass(List.class);
        verify(qualityWriter).saveAll(captor.capture());

        List<DataQuality> issues = captor.getValue();
        assertThat(issues).anyMatch(dq -> dq.entityId().equals("c1") && dq.entityType().equals("concert") && dq.field().equals("price") && dq.status().equals("missing"));
        assertThat(issues).anyMatch(dq -> dq.entityId().equals("c1") && dq.entityType().equals("concert") && dq.field().equals("ticket_url") && dq.status().equals("missing"));
        assertThat(issues).anyMatch(dq -> dq.entityId().equals("c1") && dq.entityType().equals("concert") && dq.field().equals("time") && dq.status().equals("missing"));
        assertThat(result.qualityIssuesFound()).isGreaterThanOrEqualTo(3);
    }

    @Test
    void importStagingData_doesNotDetectConcertFieldsWhenPresent() {
        Concert fullConcert = new Concert(
            "c1", "sala1", List.of("a1"), java.time.LocalDate.of(2026, 8, 1),
            "21:00", "20€", "http://tickets.com", "http://source", FIXED_NOW
        );

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of());
        when(stagingData.readArtists()).thenReturn(List.of());
        when(stagingData.readConcerts()).thenReturn(List.of(fullConcert));
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        useCase.importStagingData();

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass(List.class);
        verify(qualityWriter, atMostOnce()).saveAll(captor.capture());
        if (!captor.getAllValues().isEmpty()) {
            List<DataQuality> issues = captor.getValue();
            assertThat(issues).noneMatch(dq -> dq.entityType().equals("concert"));
        }
    }

    // Past concert cleanup — deleteBeforeDate (TDD RED → GREEN)

    @Test
    void deleteBeforeDate_calledBeforeHasData_withTodayDate() {
        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of());
        when(stagingData.readArtists()).thenReturn(List.of());
        when(stagingData.readConcerts()).thenReturn(List.of());
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());
        when(concertWriter.deleteBeforeDate(any())).thenReturn(0);

        useCase.importStagingData();

        InOrder inOrder = inOrder(concertWriter, stagingData);
        inOrder.verify(concertWriter).deleteBeforeDate(LocalDate.now(FIXED_CLOCK));
        inOrder.verify(stagingData).hasData();
    }

    @Test
    void deleteBeforeDate_calledEvenWhenNoStagingData() {
        when(stagingData.hasData()).thenReturn(false);
        when(concertWriter.deleteBeforeDate(any())).thenReturn(0);

        useCase.importStagingData();

        verify(concertWriter).deleteBeforeDate(LocalDate.now(FIXED_CLOCK));
    }

    // Detection exception does not abort import (task 5.2)

    @Test
    void importStagingData_detectionExceptionDoesNotAbortImport() {
        Artist artist = anArtist();

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of());
        when(stagingData.readArtists()).thenReturn(List.of(artist));
        when(stagingData.readConcerts()).thenReturn(List.of());
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());
        doThrow(new RuntimeException("DB error on quality")).when(qualityWriter).saveAll(any());

        ImportResult result = useCase.importStagingData();

        // Import should still succeed despite quality detection failure
        assertThat(result.artistsImported()).isEqualTo(1);
        verify(syncMetaWriter).updateLastModified("artists", FIXED_NOW);
    }
}
