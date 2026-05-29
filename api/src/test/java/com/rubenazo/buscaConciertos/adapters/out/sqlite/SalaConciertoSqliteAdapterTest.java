package com.rubenazo.buscaConciertos.adapters.out.sqlite;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class SalaConciertoSqliteAdapterTest {

    private JdbcTemplate jdbcTemplate;
    private SalaConciertoSqliteAdapter adapter;

    @BeforeEach
    void setUp() {
        var ds = new SingleConnectionDataSource("jdbc:sqlite::memory:", true);
        jdbcTemplate = new JdbcTemplate(ds);

        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS salas_concierto (
                id TEXT PRIMARY KEY, name TEXT NOT NULL, address TEXT,
                city TEXT NOT NULL, province TEXT NOT NULL,
                lat REAL, lng REAL, description TEXT, image_url TEXT,
                source_url TEXT, updated_at TEXT NOT NULL
            )
            """);

        adapter = new SalaConciertoSqliteAdapter(jdbcTemplate);
    }

    @Test
    void findAll_returnsAllSalas() {
        jdbcTemplate.update(
            "INSERT INTO salas_concierto(id, name, city, province, updated_at) VALUES (?,?,?,?,?)",
            "s1", "Sala Apolo", "Barcelona", "Barcelona", "2026-05-20T15:30:00Z"
        );
        jdbcTemplate.update(
            "INSERT INTO salas_concierto(id, name, city, province, updated_at) VALUES (?,?,?,?,?)",
            "s2", "La Riviera", "Madrid", "Madrid", "2026-05-21T10:00:00Z"
        );

        var result = adapter.findAll();

        assertThat(result).hasSize(2);
        assertThat(result).extracting("id").containsExactlyInAnyOrder("s1", "s2");
    }

    @Test
    void findAll_returnsEmptyWhenNoData() {
        assertThat(adapter.findAll()).isEmpty();
    }

    @Test
    void findModifiedAfter_returnsOnlyModifiedSince() {
        jdbcTemplate.update(
            "INSERT INTO salas_concierto(id, name, city, province, updated_at) VALUES (?,?,?,?,?)",
            "s1", "Old Sala", "Valencia", "Valencia", "2026-05-17T00:00:00Z"
        );
        jdbcTemplate.update(
            "INSERT INTO salas_concierto(id, name, city, province, updated_at) VALUES (?,?,?,?,?)",
            "s2", "New Sala", "Sevilla", "Sevilla", "2026-05-19T00:00:00Z"
        );

        Instant since = Instant.parse("2026-05-18T00:00:00Z");
        var result = adapter.findModifiedAfter(since);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo("s2");
    }

    @Test
    void findModifiedAfter_includesExactTimestamp() {
        Instant since = Instant.parse("2026-05-18T00:00:00Z");
        jdbcTemplate.update(
            "INSERT INTO salas_concierto(id, name, city, province, updated_at) VALUES (?,?,?,?,?)",
            "s1", "Exact Sala", "Bilbao", "Vizcaya", since.toString()
        );

        var result = adapter.findModifiedAfter(since);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo("s1");
    }

    @Test
    void findAll_returnsDescriptionField() {
        jdbcTemplate.update(
            "INSERT INTO salas_concierto(id, name, city, province, description, updated_at) VALUES (?,?,?,?,?,?)",
            "s1", "Sala Apolo", "Barcelona", "Barcelona", "A historic venue", "2026-05-20T15:30:00Z"
        );

        var result = adapter.findAll();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).description()).isEqualTo("A historic venue");
    }
}
