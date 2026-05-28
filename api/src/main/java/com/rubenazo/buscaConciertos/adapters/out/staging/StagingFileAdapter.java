package com.rubenazo.buscaConciertos.adapters.out.staging;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rubenazo.buscaConciertos.application.ports.out.StagingDataPort;
import com.rubenazo.buscaConciertos.domain.Artist;
import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

@Component
public class StagingFileAdapter implements StagingDataPort {

    private final Path stagingPath;
    private final ObjectMapper objectMapper;

    public StagingFileAdapter(
        @Value("${app.staging.path:data/staging}") String stagingPath,
        ObjectMapper objectMapper
    ) {
        this.stagingPath = Path.of(stagingPath);
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean hasData() {
        if (!Files.isDirectory(stagingPath)) return false;
        return Files.exists(stagingPath.resolve("salas-concierto.json"))
            || Files.exists(stagingPath.resolve("artists.json"))
            || Files.exists(stagingPath.resolve("concerts.json"));
    }

    @Override
    public List<SalaConcierto> readSalas() {
        Path file = stagingPath.resolve("salas-concierto.json");
        if (!Files.exists(file)) return List.of();
        try {
            List<StagingSalaDto> dtos = objectMapper.readValue(file.toFile(),
                new TypeReference<List<StagingSalaDto>>() {});
            return dtos.stream().map(StagingSalaDto::toDomain).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public List<Artist> readArtists() {
        Path file = stagingPath.resolve("artists.json");
        if (!Files.exists(file)) return List.of();
        try {
            List<StagingArtistDto> dtos = objectMapper.readValue(file.toFile(),
                new TypeReference<List<StagingArtistDto>>() {});
            return dtos.stream().map(StagingArtistDto::toDomain).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public List<Concert> readConcerts() {
        Path file = stagingPath.resolve("concerts.json");
        if (!Files.exists(file)) return List.of();
        try {
            StagingConcertDataDto wrapper = objectMapper.readValue(file.toFile(), StagingConcertDataDto.class);
            return wrapper.data().stream().map(StagingConcertDataDto.StagingConcertDto::toDomain).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public List<String> readDeletedConcertIds() {
        Path file = stagingPath.resolve("concerts.json");
        if (!Files.exists(file)) return List.of();
        try {
            StagingConcertDataDto wrapper = objectMapper.readValue(file.toFile(), StagingConcertDataDto.class);
            List<String> deletedIds = wrapper.deletedIds();
            return deletedIds != null ? deletedIds : List.of();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
