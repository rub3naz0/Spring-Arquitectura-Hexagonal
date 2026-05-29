package com.rubenazo.buscaConciertos.adapters.out.staging;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Task 7.6 [RED] Backwards compatibility test:
 * Old staging JSON with ticketUrl/phone/website deserializes without error.
 * The updated DTOs should silently ignore those unknown fields.
 */
class StagingFileAdapterBackwardsCompatTest {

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
    void readSalas_oldJsonWithPhoneAndWebsite_deserializesWithoutError() throws IOException {
        // Old staging JSON still has phone and website fields
        String oldJson = """
            [
              {
                "id": "sala1",
                "name": "Sala Apolo",
                "address": "Carrer de la Nou de la Rambla, 113",
                "city": "Barcelona",
                "province": "Barcelona",
                "lat": 41.374,
                "lng": 2.169,
                "phone": "+34 934 41 40 01",
                "website": "https://sala-apolo.com",
                "image_url": "https://img.sala-apolo.com/logo.jpg",
                "source_url": "https://sala-apolo.com",
                "updated_at": "2026-05-18T10:00:00Z"
              }
            ]
            """;
        Files.writeString(tempDir.resolve("salas-concierto.json"), oldJson);

        assertThatCode(() -> {
            List<SalaConcierto> salas = adapter.readSalas();
            assertThat(salas).hasSize(1);
            assertThat(salas.get(0).id()).isEqualTo("sala1");
            assertThat(salas.get(0).name()).isEqualTo("Sala Apolo");
        }).doesNotThrowAnyException();
    }

    @Test
    void readConcerts_oldJsonWithTicketUrl_deserializesWithoutError() throws IOException {
        // Old staging JSON still has ticket_url field
        String oldJson = """
            {
              "data": [
                {
                  "id": "concert1",
                  "sala_concierto_id": "sala1",
                  "artist_ids": ["artist1"],
                  "date": "2026-07-15",
                  "time": "21:00",
                  "price": "25€",
                  "ticket_url": "https://tickets.test/concert1",
                  "source_url": "https://source.test",
                  "updated_at": "2026-05-18T10:00:00Z"
                }
              ],
              "deleted_ids": []
            }
            """;
        Files.writeString(tempDir.resolve("concerts.json"), oldJson);

        assertThatCode(() -> {
            List<Concert> concerts = adapter.readConcerts();
            assertThat(concerts).hasSize(1);
            assertThat(concerts.get(0).id()).isEqualTo("concert1");
            assertThat(concerts.get(0).price()).isEqualTo("25€");
        }).doesNotThrowAnyException();
    }

    @Test
    void readSalas_newJsonWithDescription_deserializesCorrectly() throws IOException {
        // New staging JSON has description instead of phone/website
        String newJson = """
            [
              {
                "id": "sala1",
                "name": "Sala Apolo",
                "city": "Barcelona",
                "province": "Barcelona",
                "image_url": "https://img.sala-apolo.com/logo.jpg",
                "description": "Historic concert venue in Barcelona",
                "source_url": "https://sala-apolo.com",
                "updated_at": "2026-05-18T10:00:00Z"
              }
            ]
            """;
        Files.writeString(tempDir.resolve("salas-concierto.json"), newJson);

        List<SalaConcierto> salas = adapter.readSalas();

        assertThat(salas).hasSize(1);
        assertThat(salas.get(0).description()).isEqualTo("Historic concert venue in Barcelona");
    }
}
