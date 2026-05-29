package com.rubenazo.buscaConciertos.application;

import com.rubenazo.buscaConciertos.application.ports.out.ArtistWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.ConcertWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.DataQualityWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SalaConciertoWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.StagingDataPort;
import com.rubenazo.buscaConciertos.application.ports.out.SyncMetadataWritePort;
import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.domain.DataQuality;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Task 8.3 [RED] Verifies that quality detection does NOT flag
 * phone/website (sala) or ticket_url (concert) — those fields no longer exist.
 * Task 8.4 [GREEN] fixes ImportUseCase to remove those monitored fields.
 */
@ExtendWith(MockitoExtension.class)
class ImportUseCaseQualityFieldAlignmentTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-05-27T12:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_NOW, ZoneId.of("UTC"));

    @Mock private StagingDataPort stagingData;
    @Mock private SalaConciertoWritePort salaWriter;
    @Mock private ArtistWritePort artistWriter;
    @Mock private ConcertWritePort concertWriter;
    @Mock private SyncMetadataWritePort syncMetaWriter;
    @Mock private DataQualityWritePort qualityWriter;
    @Mock private ApplicationEventPublisher eventPublisher;

    private ImportUseCase useCase;

    @BeforeEach
    void setUp() {
        useCase = new ImportUseCase(
            stagingData, salaWriter, artistWriter, concertWriter,
            syncMetaWriter, qualityWriter, eventPublisher, FIXED_CLOCK
        );
    }

    @Test
    void qualityDetection_doesNotFlagPhoneOnSala() {
        // Sala with no phone (field removed) — should NOT trigger a quality issue for phone
        var sala = new SalaConcierto(
            "s1", "Sala Apolo", "Calle X", "Barcelona", "Barcelona",
            41.0, 2.0,
            "https://img.sala-apolo.com/logo.jpg",
            "A great venue",
            "https://sala-apolo.com",
            FIXED_NOW
        );

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of(sala));
        when(stagingData.readArtists()).thenReturn(List.of());
        when(stagingData.readConcerts()).thenReturn(List.of());
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        useCase.importStagingData();

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass(List.class);
        verify(qualityWriter, atMostOnce()).saveAll(captor.capture());
        if (!captor.getAllValues().isEmpty()) {
            List<DataQuality> issues = (List<DataQuality>) captor.getValue();
            assertThat(issues).noneMatch(dq -> dq.entityId().equals("s1") && dq.field().equals("phone"));
        }
    }

    @Test
    void qualityDetection_doesNotFlagWebsiteOnSala() {
        var sala = new SalaConcierto(
            "s1", "Sala Apolo", "Calle X", "Barcelona", "Barcelona",
            41.0, 2.0,
            "https://img.sala-apolo.com/logo.jpg",
            null,
            "https://sala-apolo.com",
            FIXED_NOW
        );

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of(sala));
        when(stagingData.readArtists()).thenReturn(List.of());
        when(stagingData.readConcerts()).thenReturn(List.of());
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        useCase.importStagingData();

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass(List.class);
        verify(qualityWriter, atMostOnce()).saveAll(captor.capture());
        if (!captor.getAllValues().isEmpty()) {
            List<DataQuality> issues = (List<DataQuality>) captor.getValue();
            assertThat(issues).noneMatch(dq -> dq.entityId().equals("s1") && dq.field().equals("website"));
        }
    }

    @Test
    void qualityDetection_doesNotFlagTicketUrlOnConcert() {
        // Concert with null ticket_url (field removed) — should NOT trigger quality issue
        var concert = new Concert(
            "c1", "sala1", List.of("a1"),
            LocalDate.of(2026, 8, 1),
            "21:00", "20€",
            "https://source.test",
            FIXED_NOW
        );

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of());
        when(stagingData.readArtists()).thenReturn(List.of());
        when(stagingData.readConcerts()).thenReturn(List.of(concert));
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        useCase.importStagingData();

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass(List.class);
        verify(qualityWriter, atMostOnce()).saveAll(captor.capture());
        if (!captor.getAllValues().isEmpty()) {
            List<DataQuality> issues = (List<DataQuality>) captor.getValue();
            assertThat(issues).noneMatch(dq -> dq.entityId().equals("c1") && dq.field().equals("ticket_url"));
        }
    }

    @Test
    void qualityDetection_stillFlagsMissingImageUrlOnSala() {
        // Verify that image_url quality check still works (not accidentally removed)
        var sala = new SalaConcierto(
            "s1", "Sala Apolo", "Calle X", "Barcelona", "Barcelona",
            41.0, 2.0,
            null, // imageUrl missing
            null,
            "https://sala-apolo.com",
            FIXED_NOW
        );

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of(sala));
        when(stagingData.readArtists()).thenReturn(List.of());
        when(stagingData.readConcerts()).thenReturn(List.of());
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        useCase.importStagingData();

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass(List.class);
        verify(qualityWriter).saveAll(captor.capture());
        List<DataQuality> issues = (List<DataQuality>) captor.getValue();
        assertThat(issues).anyMatch(dq -> dq.entityId().equals("s1") && dq.field().equals("image_url"));
    }

    @Test
    void qualityDetection_stillFlagsMissingPriceOnConcert() {
        var concert = new Concert(
            "c1", "sala1", List.of("a1"),
            LocalDate.of(2026, 8, 1),
            "21:00",
            null, // price missing
            "https://source.test",
            FIXED_NOW
        );

        when(stagingData.hasData()).thenReturn(true);
        when(stagingData.readSalas()).thenReturn(List.of());
        when(stagingData.readArtists()).thenReturn(List.of());
        when(stagingData.readConcerts()).thenReturn(List.of(concert));
        when(stagingData.readDeletedConcertIds()).thenReturn(List.of());

        useCase.importStagingData();

        ArgumentCaptor<List> captor = ArgumentCaptor.forClass(List.class);
        verify(qualityWriter).saveAll(captor.capture());
        List<DataQuality> issues = (List<DataQuality>) captor.getValue();
        assertThat(issues).anyMatch(dq -> dq.entityId().equals("c1") && dq.field().equals("price"));
    }
}
