package com.rubenazo.buscaConciertos.application;

import com.rubenazo.buscaConciertos.application.ports.in.ImportInputPort;
import com.rubenazo.buscaConciertos.application.ports.out.ArtistWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.ConcertWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SalaConciertoWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.StagingDataPort;
import com.rubenazo.buscaConciertos.application.ports.out.SyncMetadataWritePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
public class ImportUseCase implements ImportInputPort {

    private final StagingDataPort stagingData;
    private final SalaConciertoWritePort salaWriter;
    private final ArtistWritePort artistWriter;
    private final ConcertWritePort concertWriter;
    private final SyncMetadataWritePort syncMetaWriter;
    private final Clock clock;

    public ImportUseCase(
        StagingDataPort stagingData,
        SalaConciertoWritePort salaWriter,
        ArtistWritePort artistWriter,
        ConcertWritePort concertWriter,
        SyncMetadataWritePort syncMetaWriter,
        Clock clock
    ) {
        this.stagingData = stagingData;
        this.salaWriter = salaWriter;
        this.artistWriter = artistWriter;
        this.concertWriter = concertWriter;
        this.syncMetaWriter = syncMetaWriter;
        this.clock = clock;
    }

    @Override
    @Transactional
    public ImportResult importStagingData() {
        if (!stagingData.hasData()) {
            return new ImportResult(0, 0, 0, 0, List.of("No staging data found"));
        }

        List<String> errors = new ArrayList<>();
        Instant now = Instant.now(clock);

        int salasCount = 0;
        for (var sala : stagingData.readSalas()) {
            try {
                salaWriter.upsert(sala);
                salasCount++;
            } catch (Exception e) {
                errors.add("Sala " + sala.id() + ": " + e.getMessage());
            }
        }

        int artistsCount = 0;
        for (var artist : stagingData.readArtists()) {
            try {
                artistWriter.upsert(artist);
                artistsCount++;
            } catch (Exception e) {
                errors.add("Artist " + artist.id() + ": " + e.getMessage());
            }
        }

        int concertsCount = 0;
        for (var concert : stagingData.readConcerts()) {
            try {
                concertWriter.upsert(concert);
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

        return new ImportResult(salasCount, artistsCount, concertsCount, deletedCount, errors);
    }
}
