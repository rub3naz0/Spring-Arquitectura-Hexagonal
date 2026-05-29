package com.rubenazo.buscaConciertos.application;

import com.rubenazo.buscaConciertos.application.ports.in.ImportInputPort;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Service
public class ImportUseCase implements ImportInputPort {

    private static final Logger log = LoggerFactory.getLogger(ImportUseCase.class);

    private static final List<String> ARTIST_MONITORED_FIELDS = List.of("genre", "image_url", "website", "description");
    private static final List<String> SALA_MONITORED_FIELDS = List.of("phone", "website", "image_url", "address");
    private static final List<String> CONCERT_MONITORED_FIELDS = List.of("price", "ticket_url", "time");

    private final StagingDataPort stagingData;
    private final SalaConciertoWritePort salaWriter;
    private final ArtistWritePort artistWriter;
    private final ConcertWritePort concertWriter;
    private final SyncMetadataWritePort syncMetaWriter;
    private final DataQualityWritePort qualityWriter;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public ImportUseCase(
        StagingDataPort stagingData,
        SalaConciertoWritePort salaWriter,
        ArtistWritePort artistWriter,
        ConcertWritePort concertWriter,
        SyncMetadataWritePort syncMetaWriter,
        DataQualityWritePort qualityWriter,
        ApplicationEventPublisher eventPublisher,
        Clock clock
    ) {
        this.stagingData = stagingData;
        this.salaWriter = salaWriter;
        this.artistWriter = artistWriter;
        this.concertWriter = concertWriter;
        this.syncMetaWriter = syncMetaWriter;
        this.qualityWriter = qualityWriter;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    @Override
    @Transactional
    public ImportResult importStagingData() {
        int pastDeleted = concertWriter.deleteBeforeDate(LocalDate.now(clock));
        log.info("Deleted {} past concerts", pastDeleted);

        if (!stagingData.hasData()) {
            return new ImportResult(0, 0, 0, 0, 0, List.of("No staging data found"));
        }

        List<String> errors = new ArrayList<>();
        Instant now = Instant.now(clock);

        List<SalaConcierto> importedSalas = new ArrayList<>();
        int salasCount = 0;
        for (var sala : stagingData.readSalas()) {
            try {
                salaWriter.upsert(sala);
                importedSalas.add(sala);
                salasCount++;
            } catch (Exception e) {
                errors.add("Sala " + sala.id() + ": " + e.getMessage());
            }
        }

        List<Artist> importedArtists = new ArrayList<>();
        int artistsCount = 0;
        for (var artist : stagingData.readArtists()) {
            try {
                artistWriter.upsert(artist);
                importedArtists.add(artist);
                artistsCount++;
            } catch (Exception e) {
                errors.add("Artist " + artist.id() + ": " + e.getMessage());
            }
        }

        List<Concert> importedConcerts = new ArrayList<>();
        int concertsCount = 0;
        for (var concert : stagingData.readConcerts()) {
            try {
                concertWriter.upsert(concert);
                importedConcerts.add(concert);
                concertsCount++;
            } catch (Exception e) {
                errors.add("Concert " + concert.id() + ": " + e.getMessage());
            }
        }

        int deletedCount = 0;
        for (var id : stagingData.readDeletedConcertIds()) {
            int affected = concertWriter.markDeleted(id);
            if (affected > 0) deletedCount++;
        }

        if (salasCount > 0) syncMetaWriter.updateLastModified("salas-concierto", now);
        if (artistsCount > 0) syncMetaWriter.updateLastModified("artists", now);
        if (concertsCount > 0 || deletedCount > 0) syncMetaWriter.updateLastModified("concerts", now);

        int qualityIssuesFound = runDetection(importedSalas, importedArtists, importedConcerts, now);

        return new ImportResult(salasCount, artistsCount, concertsCount, deletedCount, qualityIssuesFound, errors);
    }

    private int runDetection(List<SalaConcierto> salas, List<Artist> artists, List<Concert> concerts, Instant now) {
        try {
            List<DataQuality> issues = new ArrayList<>();

            for (SalaConcierto sala : salas) {
                if (sala.phone() == null || sala.phone().isBlank()) {
                    issues.add(new DataQuality(null, "sala", sala.id(), "phone", "missing", null, null, now));
                }
                if (sala.website() == null || sala.website().isBlank()) {
                    issues.add(new DataQuality(null, "sala", sala.id(), "website", "missing", null, null, now));
                }
                if (sala.imageUrl() == null || sala.imageUrl().isBlank()) {
                    issues.add(new DataQuality(null, "sala", sala.id(), "image_url", "missing", null, null, now));
                }
                if (sala.address() == null || sala.address().isBlank()) {
                    issues.add(new DataQuality(null, "sala", sala.id(), "address", "missing", null, null, now));
                }
            }

            for (Artist artist : artists) {
                if (artist.genre() == null || artist.genre().isBlank()) {
                    issues.add(new DataQuality(null, "artist", artist.id(), "genre", "missing", null, null, now));
                }
                if (artist.imageUrl() == null || artist.imageUrl().isBlank()) {
                    issues.add(new DataQuality(null, "artist", artist.id(), "image_url", "missing", null, null, now));
                }
                if (artist.website() == null || artist.website().isBlank()) {
                    issues.add(new DataQuality(null, "artist", artist.id(), "website", "missing", null, null, now));
                }
                if (artist.description() == null || artist.description().isBlank()) {
                    issues.add(new DataQuality(null, "artist", artist.id(), "description", "missing", null, null, now));
                }
            }

            for (Concert concert : concerts) {
                if (concert.price() == null || concert.price().isBlank()) {
                    issues.add(new DataQuality(null, "concert", concert.id(), "price", "missing", null, null, now));
                }
                if (concert.ticketUrl() == null || concert.ticketUrl().isBlank()) {
                    issues.add(new DataQuality(null, "concert", concert.id(), "ticket_url", "missing", null, null, now));
                }
                if (concert.time() == null || concert.time().isBlank()) {
                    issues.add(new DataQuality(null, "concert", concert.id(), "time", "missing", null, null, now));
                }
            }

            qualityWriter.saveAll(issues);

            List<String> salaIds = salas.stream().map(SalaConcierto::id).toList();
            List<String> artistIds = artists.stream().map(Artist::id).toList();
            if (!salaIds.isEmpty() || !artistIds.isEmpty()) {
                eventPublisher.publishEvent(new DataQualityCheckEvent(salaIds, artistIds));
            }

            return issues.size();
        } catch (Exception e) {
            log.warn("Data quality detection failed, import continues: {}", e.getMessage());
            return 0;
        }
    }
}
