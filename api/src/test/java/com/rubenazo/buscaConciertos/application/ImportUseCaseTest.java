package com.rubenazo.buscaConciertos.application;

import com.rubenazo.buscaConciertos.application.ports.out.ArtistWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.ConcertWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SalaConciertoWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.StagingDataPort;
import com.rubenazo.buscaConciertos.application.ports.out.SyncMetadataWritePort;
import com.rubenazo.buscaConciertos.domain.Artist;
import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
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

    private ImportUseCase useCase;

    @BeforeEach
    void setUp() {
        useCase = new ImportUseCase(stagingData, salaWriter, artistWriter, concertWriter, syncMetaWriter, FIXED_CLOCK);
    }

    @Test
    void importStagingData_returnsZerosAndErrorWhenNoStagingData() {
        when(stagingData.hasData()).thenReturn(false);

        ImportResult result = useCase.importStagingData();

        assertThat(result.salasImported()).isZero();
        assertThat(result.artistsImported()).isZero();
        assertThat(result.concertsImported()).isZero();
        assertThat(result.concertsMarkedDeleted()).isZero();
        assertThat(result.errors()).containsExactly("No staging data found");
        verifyNoInteractions(salaWriter, artistWriter, concertWriter, syncMetaWriter);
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
}
