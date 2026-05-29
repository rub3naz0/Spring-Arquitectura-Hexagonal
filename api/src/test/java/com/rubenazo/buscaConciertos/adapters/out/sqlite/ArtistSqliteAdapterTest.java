package com.rubenazo.buscaConciertos.adapters.out.sqlite;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ArtistSqliteAdapterTest {

    private JdbcTemplate jdbcTemplate;
    private ArtistSqliteAdapter adapter;

    @BeforeEach
    void setUp() {
        var ds = new SingleConnectionDataSource("jdbc:sqlite::memory:", true);
        jdbcTemplate = new JdbcTemplate(ds);

        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS artists (
                id TEXT PRIMARY KEY, name TEXT NOT NULL, genre TEXT,
                image_url TEXT, website TEXT, description TEXT, source_url TEXT, updated_at TEXT NOT NULL
            )
            """);

        adapter = new ArtistSqliteAdapter(jdbcTemplate);
    }

    @Test
    void findAll_returnsAllArtists() {
        jdbcTemplate.update(
            "INSERT INTO artists(id, name, genre, image_url, website, updated_at) VALUES (?,?,?,?,?,?)",
            "a1", "Vetusta Morla", "Indie Rock", "http://img1.jpg", "http://web1.com",
            "2026-05-20T15:30:00Z"
        );
        jdbcTemplate.update(
            "INSERT INTO artists(id, name, genre, image_url, website, updated_at) VALUES (?,?,?,?,?,?)",
            "a2", "Supersubmarina", "Rock", "http://img2.jpg", "http://web2.com",
            "2026-05-21T10:00:00Z"
        );

        var result = adapter.findAll();

        assertThat(result).hasSize(2);
        assertThat(result).extracting("id").containsExactlyInAnyOrder("a1", "a2");
    }

    @Test
    void findAll_returnsEmptyWhenNoData() {
        assertThat(adapter.findAll()).isEmpty();
    }

    @Test
    void findModifiedAfter_returnsOnlyModifiedSince() {
        jdbcTemplate.update(
            "INSERT INTO artists(id, name, genre, image_url, website, updated_at) VALUES (?,?,?,?,?,?)",
            "a1", "Old Artist", "Pop", null, null, "2026-05-17T00:00:00Z"
        );
        jdbcTemplate.update(
            "INSERT INTO artists(id, name, genre, image_url, website, updated_at) VALUES (?,?,?,?,?,?)",
            "a2", "New Artist", "Rock", null, null, "2026-05-19T00:00:00Z"
        );

        Instant since = Instant.parse("2026-05-18T00:00:00Z");
        var result = adapter.findModifiedAfter(since);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo("a2");
    }

    @Test
    void findModifiedAfter_includesExactTimestamp() {
        Instant since = Instant.parse("2026-05-18T00:00:00Z");
        jdbcTemplate.update(
            "INSERT INTO artists(id, name, genre, image_url, website, updated_at) VALUES (?,?,?,?,?,?)",
            "a1", "Exact Artist", "Jazz", null, null, since.toString()
        );

        var result = adapter.findModifiedAfter(since);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo("a1");
    }
}
