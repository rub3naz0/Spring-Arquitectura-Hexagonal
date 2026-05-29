package com.rubenazo.buscaConciertos.adapters.out.sqlite;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class ConcertSqliteAdapterTest {

    private static final Clock FIXED_CLOCK =
        Clock.fixed(Instant.parse("2026-06-01T00:00:00Z"), ZoneId.of("UTC"));

    private JdbcTemplate jdbcTemplate;
    private ConcertSqliteAdapter adapter;

    @BeforeEach
    void setUp() {
        var ds = new SingleConnectionDataSource("jdbc:sqlite::memory:", true);
        jdbcTemplate = new JdbcTemplate(ds);

        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS salas_concierto (
                id TEXT PRIMARY KEY, name TEXT NOT NULL, address TEXT,
                city TEXT NOT NULL, province TEXT NOT NULL,
                lat REAL, lng REAL, phone TEXT, website TEXT, image_url TEXT,
                source_url TEXT, updated_at TEXT NOT NULL
            )
            """);
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS concerts (
                id TEXT PRIMARY KEY, sala_concierto_id TEXT NOT NULL REFERENCES salas_concierto(id),
                date TEXT NOT NULL, time TEXT, price TEXT, ticket_url TEXT,
                source_url TEXT NOT NULL, updated_at TEXT NOT NULL,
                deleted INTEGER NOT NULL DEFAULT 0
            )
            """);
        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS concert_artists (
                concert_id TEXT NOT NULL REFERENCES concerts(id),
                artist_id TEXT NOT NULL REFERENCES artists(id),
                position INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (concert_id, artist_id)
            )
            """);

        insertSala("sala1");
        adapter = new ConcertSqliteAdapter(jdbcTemplate, FIXED_CLOCK);
    }

    private void insertSala(String id) {
        jdbcTemplate.update(
            "INSERT INTO salas_concierto(id, name, city, province, updated_at) VALUES (?,?,?,?,?)",
            id, "Sala Test", "Madrid", "Madrid", "2026-05-01T00:00:00Z"
        );
    }

    private void insertConcert(String id, String date, String updatedAt, int deleted) {
        jdbcTemplate.update(
            "INSERT INTO concerts(id, sala_concierto_id, date, time, price, ticket_url, source_url, updated_at, deleted) VALUES (?,?,?,?,?,?,?,?,?)",
            id, "sala1", date, "21:00", "25€", "http://ticket", "http://source", updatedAt, deleted
        );
    }

    @Test
    void findAll_returnsOnlyFutureConcerts() {
        insertConcert("c-past", "2026-05-30", "2026-05-01T00:00:00Z", 0);
        insertConcert("c-future", "2026-06-15", "2026-05-01T00:00:00Z", 0);

        var result = adapter.findAll();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo("c-future");
    }

    @Test
    void findAll_excludesDeletedConcerts() {
        insertConcert("c-active", "2026-06-15", "2026-05-01T00:00:00Z", 0);
        insertConcert("c-deleted", "2026-06-20", "2026-05-01T00:00:00Z", 1);

        var result = adapter.findAll();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo("c-active");
    }

    @Test
    void findAll_returnsEmptyWhenNoData() {
        assertThat(adapter.findAll()).isEmpty();
    }

    @Test
    void findAll_includesConcertsOnToday() {
        insertConcert("c-today", "2026-06-01", "2026-05-01T00:00:00Z", 0);

        var result = adapter.findAll();

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo("c-today");
    }

    @Test
    void findModifiedAfter_filtersByDateAndUpdatedAt() {
        insertConcert("c-old-future", "2026-06-15", "2026-05-10T00:00:00Z", 0);
        insertConcert("c-new-future", "2026-06-20", "2026-05-25T00:00:00Z", 0);
        insertConcert("c-new-past", "2026-05-30", "2026-05-25T00:00:00Z", 0);

        Instant since = Instant.parse("2026-05-15T00:00:00Z");
        var result = adapter.findModifiedAfter(since);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo("c-new-future");
    }

    @Test
    void findModifiedAfter_excludesDeletedConcerts() {
        insertConcert("c-active", "2026-06-15", "2026-05-25T00:00:00Z", 0);
        insertConcert("c-deleted", "2026-06-20", "2026-05-25T00:00:00Z", 1);

        Instant since = Instant.parse("2026-05-15T00:00:00Z");
        var result = adapter.findModifiedAfter(since);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).id()).isEqualTo("c-active");
    }

    @Test
    void getDeletedIds_nullSince_returnsAllDeletedIds() {
        insertConcert("c-active1", "2026-06-15", "2026-05-01T00:00:00Z", 0);
        insertConcert("c-active2", "2026-06-20", "2026-05-01T00:00:00Z", 0);
        insertConcert("c-deleted", "2026-06-25", "2026-05-01T00:00:00Z", 1);

        var result = adapter.getDeletedIds(null);

        assertThat(result).containsExactly("c-deleted");
    }

    @Test
    void getDeletedIds_nullSince_returnsEmptyWhenNoneDeleted() {
        insertConcert("c-active", "2026-06-15", "2026-05-01T00:00:00Z", 0);

        assertThat(adapter.getDeletedIds(null)).isEmpty();
    }

    @Test
    void getDeletedIds_withSince_returnsOnlyDeletedAfterSince() {
        insertConcert("c-deleted-old", "2026-06-25", "2026-05-10T00:00:00Z", 1);
        insertConcert("c-deleted-new", "2026-06-26", "2026-05-25T00:00:00Z", 1);

        Instant since = Instant.parse("2026-05-15T00:00:00Z");
        var result = adapter.getDeletedIds(since);

        assertThat(result).containsExactly("c-deleted-new");
    }

    @Test
    void getDeletedIds_withSince_excludesActiveEvenIfUpdatedAfterSince() {
        insertConcert("c-active-new", "2026-06-15", "2026-05-25T00:00:00Z", 0);
        insertConcert("c-deleted-new", "2026-06-20", "2026-05-25T00:00:00Z", 1);

        Instant since = Instant.parse("2026-05-15T00:00:00Z");
        var result = adapter.getDeletedIds(since);

        assertThat(result).containsExactly("c-deleted-new");
    }

    @Test
    void findAll_returnsArtistIdsFromConcertArtistsTable() {
        insertConcert("c1", "2026-06-15", "2026-05-01T00:00:00Z", 0);
        jdbcTemplate.update(
            "INSERT INTO concert_artists(concert_id, artist_id, position) VALUES (?,?,?)",
            "c1", "a1", 0
        );
        jdbcTemplate.update(
            "INSERT INTO concert_artists(concert_id, artist_id, position) VALUES (?,?,?)",
            "c1", "a2", 1
        );

        var result = adapter.findAll();

        assertThat(result).hasSize(1);
        var concert = result.get(0);
        assertThat(concert.artistIds()).containsExactly("a1", "a2");
    }
}
