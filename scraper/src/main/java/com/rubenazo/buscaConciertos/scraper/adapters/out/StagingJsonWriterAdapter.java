package com.rubenazo.buscaConciertos.scraper.adapters.out;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rubenazo.buscaConciertos.domain.Artist;
import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;
import com.rubenazo.buscaConciertos.scraper.application.ports.out.StagingWriterPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@Component
public class StagingJsonWriterAdapter implements StagingWriterPort {

    private static final Logger log = LoggerFactory.getLogger(StagingJsonWriterAdapter.class);

    private final ObjectMapper objectMapper;
    private final String outputDir;

    public StagingJsonWriterAdapter(ObjectMapper objectMapper,
                                    @Value("${scraper.output-dir}") String outputDir) {
        this.objectMapper = objectMapper;
        this.outputDir = outputDir;
    }

    @Override
    public void writeSalas(List<SalaConcierto> salas) {
        write("salas-concierto.json", salas.stream().map(this::salaToMap).toList());
    }

    @Override
    public void writeArtists(List<Artist> artists) {
        write("artists.json", artists.stream().map(this::artistToMap).toList());
    }

    @Override
    public void writeConcerts(List<Concert> concerts, List<String> deletedIds) {
        Map<String, Object> payload = Map.of(
            "data", concerts.stream().map(this::concertToMap).toList(),
            "deletedIds", deletedIds
        );
        write("concerts.json", payload);
    }

    private void write(String filename, Object payload) {
        try {
            Path dir = Path.of(outputDir);
            Files.createDirectories(dir);
            Path target = dir.resolve(filename);
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(target.toFile(), payload);
            log.info("Written staging file: {}", target);
        } catch (IOException e) {
            throw new RuntimeException("Failed to write staging file: " + filename + " to " + outputDir, e);
        }
    }

    private Map<String, Object> salaToMap(SalaConcierto s) {
        return Map.ofEntries(
            Map.entry("id", s.id()),
            Map.entry("name", s.name()),
            Map.entry("address", s.address() != null ? s.address() : ""),
            Map.entry("city", s.city()),
            Map.entry("province", s.province()),
            Map.entry("lat", s.lat() != null ? s.lat() : ""),
            Map.entry("lng", s.lng() != null ? s.lng() : ""),
            Map.entry("phone", s.phone() != null ? s.phone() : ""),
            Map.entry("website", s.website() != null ? s.website() : ""),
            Map.entry("imageUrl", s.imageUrl() != null ? s.imageUrl() : ""),
            Map.entry("updatedAt", s.updatedAt().toString())
        );
    }

    private Map<String, Object> artistToMap(Artist a) {
        return Map.ofEntries(
            Map.entry("id", a.id()),
            Map.entry("name", a.name()),
            Map.entry("genre", a.genre() != null ? a.genre() : ""),
            Map.entry("imageUrl", a.imageUrl() != null ? a.imageUrl() : ""),
            Map.entry("website", a.website() != null ? a.website() : ""),
            Map.entry("description", a.description() != null ? a.description() : ""),
            Map.entry("updatedAt", a.updatedAt().toString())
        );
    }

    private Map<String, Object> concertToMap(Concert c) {
        return Map.ofEntries(
            Map.entry("id", c.id()),
            Map.entry("salaConciertoId", c.salaConciertoId()),
            Map.entry("artistIds", c.artistIds()),
            Map.entry("date", c.date().toString()),
            Map.entry("time", c.time() != null ? c.time() : ""),
            Map.entry("price", c.price() != null ? c.price() : ""),
            Map.entry("ticketUrl", c.ticketUrl() != null ? c.ticketUrl() : ""),
            Map.entry("sourceUrl", c.sourceUrl()),
            Map.entry("updatedAt", c.updatedAt().toString())
        );
    }
}
