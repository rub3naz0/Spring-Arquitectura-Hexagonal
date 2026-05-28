package com.rubenazo.buscaConciertos.scraper.adapters.out;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rubenazo.buscaConciertos.TestFixtures;
import com.rubenazo.buscaConciertos.domain.Artist;
import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class StagingJsonWriterAdapterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void writeSalas_producesFlatArrayWithCamelCaseKeys(@TempDir Path tempDir) throws Exception {
        StagingJsonWriterAdapter adapter = new StagingJsonWriterAdapter(objectMapper, tempDir.toString());
        SalaConcierto sala = TestFixtures.aSala();

        adapter.writeSalas(List.of(sala));

        File file = tempDir.resolve("salas-concierto.json").toFile();
        assertThat(file).exists();
        JsonNode root = objectMapper.readTree(file);
        assertThat(root.isArray()).isTrue();
        assertThat(root).hasSize(1);
        JsonNode node = root.get(0);
        assertThat(node.has("id")).isTrue();
        assertThat(node.has("imageUrl")).isTrue();
        assertThat(node.has("updatedAt")).isTrue();
        // Must NOT have snake_case keys
        assertThat(node.has("image_url")).isFalse();
        assertThat(node.has("updated_at")).isFalse();
    }

    @Test
    void writeArtists_producesFlatArrayWithCamelCaseKeys(@TempDir Path tempDir) throws Exception {
        StagingJsonWriterAdapter adapter = new StagingJsonWriterAdapter(objectMapper, tempDir.toString());
        Artist artist = TestFixtures.anArtist();

        adapter.writeArtists(List.of(artist));

        File file = tempDir.resolve("artists.json").toFile();
        assertThat(file).exists();
        JsonNode root = objectMapper.readTree(file);
        assertThat(root.isArray()).isTrue();
        assertThat(root.get(0).has("imageUrl")).isTrue();
        assertThat(root.get(0).has("image_url")).isFalse();
    }

    @Test
    void writeConcerts_producesDataAndDeletedIdsStructure(@TempDir Path tempDir) throws Exception {
        StagingJsonWriterAdapter adapter = new StagingJsonWriterAdapter(objectMapper, tempDir.toString());
        Concert concert = TestFixtures.aConcert();

        adapter.writeConcerts(List.of(concert), List.of("deleted-1"));

        File file = tempDir.resolve("concerts.json").toFile();
        assertThat(file).exists();
        JsonNode root = objectMapper.readTree(file);
        assertThat(root.has("data")).isTrue();
        assertThat(root.has("deletedIds")).isTrue();
        assertThat(root.get("data").isArray()).isTrue();
        assertThat(root.get("data")).hasSize(1);
        assertThat(root.get("deletedIds")).hasSize(1);
        assertThat(root.get("deletedIds").get(0).asText()).isEqualTo("deleted-1");
        // camelCase check
        JsonNode concertNode = root.get("data").get(0);
        assertThat(concertNode.has("salaConciertoId")).isTrue();
        assertThat(concertNode.has("artistIds")).isTrue();
        assertThat(concertNode.has("sala_concierto_id")).isFalse();
    }
}
