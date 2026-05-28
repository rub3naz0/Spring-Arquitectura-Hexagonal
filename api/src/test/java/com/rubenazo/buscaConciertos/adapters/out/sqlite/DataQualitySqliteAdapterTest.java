package com.rubenazo.buscaConciertos.adapters.out.sqlite;

import com.rubenazo.buscaConciertos.domain.DataQuality;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class DataQualitySqliteAdapterTest {

    private JdbcTemplate jdbcTemplate;
    private DataQualitySqliteAdapter adapter;

    private static final Instant NOW = Instant.parse("2026-05-28T10:00:00Z");
    private static final Instant LATER = Instant.parse("2026-05-28T11:00:00Z");

    @BeforeEach
    void setUp() {
        var ds = new SingleConnectionDataSource("jdbc:sqlite::memory:", true);
        jdbcTemplate = new JdbcTemplate(ds);

        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS data_quality (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                entity_type TEXT NOT NULL, entity_id TEXT NOT NULL,
                field TEXT NOT NULL, status TEXT NOT NULL,
                suggested TEXT, source TEXT, updated_at TEXT NOT NULL,
                UNIQUE(entity_type, entity_id, field)
            )
            """);

        adapter = new DataQualitySqliteAdapter(jdbcTemplate);
    }

    // --- saveAll (upsert) ---

    @Test
    void saveAll_insertsNewRows() {
        DataQuality dq = new DataQuality(null, "artist", "a1", "genre", "missing", null, null, NOW);

        adapter.saveAll(List.of(dq));

        List<DataQuality> found = adapter.findByStatus("missing");
        assertThat(found).hasSize(1);
        assertThat(found.get(0).entityType()).isEqualTo("artist");
        assertThat(found.get(0).entityId()).isEqualTo("a1");
        assertThat(found.get(0).field()).isEqualTo("genre");
        assertThat(found.get(0).status()).isEqualTo("missing");
        assertThat(found.get(0).id()).isNotNull();
    }

    @Test
    void saveAll_doesNotOverwriteApprovedRow() {
        // Insert an approved row
        jdbcTemplate.update(
            "INSERT INTO data_quality(entity_type, entity_id, field, status, updated_at) VALUES (?,?,?,?,?)",
            "artist", "a1", "genre", "approved", NOW.toString()
        );

        // Try to saveAll with missing status for same unique key
        DataQuality dq = new DataQuality(null, "artist", "a1", "genre", "missing", null, null, LATER);
        adapter.saveAll(List.of(dq));

        // Should still be approved
        List<DataQuality> results = adapter.findByStatus("approved");
        assertThat(results).hasSize(1);
        assertThat(results.get(0).status()).isEqualTo("approved");

        List<DataQuality> missing = adapter.findByStatus("missing");
        assertThat(missing).isEmpty();
    }

    @Test
    void saveAll_doesNotOverwriteRejectedRow() {
        jdbcTemplate.update(
            "INSERT INTO data_quality(entity_type, entity_id, field, status, updated_at) VALUES (?,?,?,?,?)",
            "sala", "s1", "phone", "rejected", NOW.toString()
        );

        DataQuality dq = new DataQuality(null, "sala", "s1", "phone", "missing", null, null, LATER);
        adapter.saveAll(List.of(dq));

        List<DataQuality> results = adapter.findByStatus("rejected");
        assertThat(results).hasSize(1);
        assertThat(results.get(0).status()).isEqualTo("rejected");
    }

    @Test
    void saveAll_updatesExistingMissingRow() {
        jdbcTemplate.update(
            "INSERT INTO data_quality(entity_type, entity_id, field, status, updated_at) VALUES (?,?,?,?,?)",
            "artist", "a1", "genre", "missing", NOW.toString()
        );

        DataQuality dq = new DataQuality(null, "artist", "a1", "genre", "missing", null, null, LATER);
        adapter.saveAll(List.of(dq));

        List<DataQuality> results = adapter.findByStatus("missing");
        assertThat(results).hasSize(1);
    }

    @Test
    void saveAll_handlesMultipleRows() {
        List<DataQuality> issues = List.of(
            new DataQuality(null, "artist", "a1", "genre", "missing", null, null, NOW),
            new DataQuality(null, "artist", "a1", "imageUrl", "missing", null, null, NOW),
            new DataQuality(null, "sala", "s1", "phone", "missing", null, null, NOW)
        );

        adapter.saveAll(issues);

        assertThat(adapter.findByStatus("missing")).hasSize(3);
    }

    // --- findByStatus ---

    @Test
    void findByStatus_returnsOnlyMatchingStatus() {
        jdbcTemplate.update(
            "INSERT INTO data_quality(entity_type, entity_id, field, status, updated_at) VALUES (?,?,?,?,?)",
            "artist", "a1", "genre", "missing", NOW.toString()
        );
        jdbcTemplate.update(
            "INSERT INTO data_quality(entity_type, entity_id, field, status, updated_at) VALUES (?,?,?,?,?)",
            "artist", "a2", "genre", "approved", NOW.toString()
        );

        List<DataQuality> missing = adapter.findByStatus("missing");
        assertThat(missing).hasSize(1);
        assertThat(missing.get(0).entityId()).isEqualTo("a1");
    }

    @Test
    void findByStatus_returnsEmptyWhenNoneMatch() {
        assertThat(adapter.findByStatus("auto_found")).isEmpty();
    }

    // --- findByEntityTypeAndStatus ---

    @Test
    void findByEntityTypeAndStatus_filtersCorrectly() {
        jdbcTemplate.update(
            "INSERT INTO data_quality(entity_type, entity_id, field, status, updated_at) VALUES (?,?,?,?,?)",
            "artist", "a1", "genre", "missing", NOW.toString()
        );
        jdbcTemplate.update(
            "INSERT INTO data_quality(entity_type, entity_id, field, status, updated_at) VALUES (?,?,?,?,?)",
            "sala", "s1", "phone", "missing", NOW.toString()
        );

        List<DataQuality> artistMissing = adapter.findByEntityTypeAndStatus("artist", "missing");
        assertThat(artistMissing).hasSize(1);
        assertThat(artistMissing.get(0).entityType()).isEqualTo("artist");
    }

    // --- findById ---

    @Test
    void findById_returnsExistingRow() {
        jdbcTemplate.update(
            "INSERT INTO data_quality(entity_type, entity_id, field, status, updated_at) VALUES (?,?,?,?,?)",
            "artist", "a1", "genre", "missing", NOW.toString()
        );
        Long id = jdbcTemplate.queryForObject("SELECT id FROM data_quality", Long.class);

        Optional<DataQuality> result = adapter.findById(id);

        assertThat(result).isPresent();
        assertThat(result.get().entityId()).isEqualTo("a1");
    }

    @Test
    void findById_returnsEmptyForMissingId() {
        Optional<DataQuality> result = adapter.findById(999L);
        assertThat(result).isEmpty();
    }

    // --- updateSuggestion ---

    @Test
    void updateSuggestion_updatesStatusAndFields() {
        jdbcTemplate.update(
            "INSERT INTO data_quality(entity_type, entity_id, field, status, updated_at) VALUES (?,?,?,?,?)",
            "artist", "a1", "genre", "missing", NOW.toString()
        );
        Long id = jdbcTemplate.queryForObject("SELECT id FROM data_quality", Long.class);

        adapter.updateSuggestion(id, "auto_found", "Indie Rock", "https://tavily.com/result", LATER);

        Optional<DataQuality> updated = adapter.findById(id);
        assertThat(updated).isPresent();
        assertThat(updated.get().status()).isEqualTo("auto_found");
        assertThat(updated.get().suggested()).isEqualTo("Indie Rock");
        assertThat(updated.get().source()).isEqualTo("https://tavily.com/result");
        assertThat(updated.get().updatedAt()).isEqualTo(LATER);
    }

    // --- updateStatus ---

    @Test
    void updateStatus_updatesOnlyStatusAndTimestamp() {
        jdbcTemplate.update(
            "INSERT INTO data_quality(entity_type, entity_id, field, status, suggested, updated_at) VALUES (?,?,?,?,?,?)",
            "artist", "a1", "genre", "auto_found", "Indie Rock", NOW.toString()
        );
        Long id = jdbcTemplate.queryForObject("SELECT id FROM data_quality", Long.class);

        adapter.updateStatus(id, "approved", LATER);

        Optional<DataQuality> updated = adapter.findById(id);
        assertThat(updated).isPresent();
        assertThat(updated.get().status()).isEqualTo("approved");
        assertThat(updated.get().suggested()).isEqualTo("Indie Rock");
        assertThat(updated.get().updatedAt()).isEqualTo(LATER);
    }
}
