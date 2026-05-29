package com.rubenazo.buscaConciertos.adapters.out.staging;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.rubenazo.buscaConciertos.domain.Artist;
import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class StagingFileAdapterTest {

    @TempDir
    Path tempDir;

    private StagingFileAdapter adapter;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.registerModule(new JavaTimeModule());
        objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        adapter = new StagingFileAdapter(tempDir.toString(), objectMapper);
    }

    @Test
    void hasData_returnsFalseWhenDirectoryDoesNotExist() {
        StagingFileAdapter adapterWithMissingDir = new StagingFileAdapter(
            tempDir.resolve("nonexistent").toString(),
            new ObjectMapper()
        );

        assertThat(adapterWithMissingDir.hasData()).isFalse();
    }

    @Test
    void hasData_returnsFalseWhenDirectoryIsEmpty() {
        assertThat(adapter.hasData()).isFalse();
    }

    @Test
    void hasData_returnsTrueWhenJsonFilesExist() throws IOException {
        Files.writeString(tempDir.resolve("salas-concierto.json"), "[]");

        assertThat(adapter.hasData()).isTrue();
    }

    @Test
    void readSalas_parsesSnakeCaseJson() throws IOException {
        String json = """
            [
              {
                "id": "sala1",
                "name": "Sala Test",
                "address": "Calle Test 1",
                "city": "Madrid",
                "province": "Madrid",
                "lat": 40.4,
                "lng": -3.7,
                "phone": "123456789",
                "website": "http://sala.test",
                "image_url": "http://img.test/sala.jpg",
                "updated_at": "2026-05-18T10:00:00Z"
              }
            ]
            """;
        Files.writeString(tempDir.resolve("salas-concierto.json"), json);

        List<SalaConcierto> salas = adapter.readSalas();

        assertThat(salas).hasSize(1);
        SalaConcierto sala = salas.get(0);
        assertThat(sala.id()).isEqualTo("sala1");
        assertThat(sala.name()).isEqualTo("Sala Test");
        assertThat(sala.imageUrl()).isEqualTo("http://img.test/sala.jpg");
        assertThat(sala.updatedAt()).isEqualTo(Instant.parse("2026-05-18T10:00:00Z"));
    }

    @Test
    void readSalas_returnsEmptyListWhenFileDoesNotExist() {
        assertThat(adapter.readSalas()).isEmpty();
    }

    @Test
    void readArtists_parsesSnakeCaseJson() throws IOException {
        String json = """
            [
              {
                "id": "artist1",
                "name": "Vetusta Morla",
                "genre": "Indie Rock",
                "image_url": "http://img.test/artist.jpg",
                "website": "http://artist.test",
                "updated_at": "2026-05-18T10:00:00Z"
              }
            ]
            """;
        Files.writeString(tempDir.resolve("artists.json"), json);

        List<Artist> artists = adapter.readArtists();

        assertThat(artists).hasSize(1);
        Artist artist = artists.get(0);
        assertThat(artist.id()).isEqualTo("artist1");
        assertThat(artist.name()).isEqualTo("Vetusta Morla");
        assertThat(artist.imageUrl()).isEqualTo("http://img.test/artist.jpg");
        assertThat(artist.updatedAt()).isEqualTo(Instant.parse("2026-05-18T10:00:00Z"));
    }

    @Test
    void readConcerts_parsesConcertDataWithArtistIds() throws IOException {
        String json = """
            {
              "data": [
                {
                  "id": "concert1",
                  "sala_concierto_id": "sala1",
                  "artist_ids": ["artist1", "artist2"],
                  "date": "2026-07-15",
                  "time": "21:00",
                  "price": "25€",
                  "ticket_url": "http://tickets.test",
                  "source_url": "http://source.test",
                  "updated_at": "2026-05-18T10:00:00Z"
                }
              ],
              "deleted_ids": []
            }
            """;
        Files.writeString(tempDir.resolve("concerts.json"), json);

        List<Concert> concerts = adapter.readConcerts();

        assertThat(concerts).hasSize(1);
        Concert concert = concerts.get(0);
        assertThat(concert.id()).isEqualTo("concert1");
        assertThat(concert.salaConciertoId()).isEqualTo("sala1");
        assertThat(concert.artistIds()).containsExactly("artist1", "artist2");
        assertThat(concert.date()).isEqualTo(LocalDate.of(2026, 7, 15));
        assertThat(concert.updatedAt()).isEqualTo(Instant.parse("2026-05-18T10:00:00Z"));
    }

    @Test
    void readArtists_returnsEmptyListWhenFileDoesNotExist() {
        assertThat(adapter.readArtists()).isEmpty();
    }

    @Test
    void readConcerts_returnsEmptyListWhenFileDoesNotExist() {
        assertThat(adapter.readConcerts()).isEmpty();
    }

    @Test
    void readDeletedConcertIds_parsesDeletedIds() throws IOException {
        String json = """
            {
              "data": [],
              "deleted_ids": ["concert-old-1", "concert-old-2"]
            }
            """;
        Files.writeString(tempDir.resolve("concerts.json"), json);

        List<String> deletedIds = adapter.readDeletedConcertIds();

        assertThat(deletedIds).containsExactly("concert-old-1", "concert-old-2");
    }

    @Test
    void readDeletedConcertIds_returnsEmptyListWhenNoFile() {
        assertThat(adapter.readDeletedConcertIds()).isEmpty();
    }
}
