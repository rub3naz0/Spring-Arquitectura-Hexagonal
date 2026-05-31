package com.rubenazo.buscaConciertos.adapters.out.sqlite;

import com.rubenazo.buscaConciertos.domain.SyncRun;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class SyncRunSqliteAdapterTest {

    private JdbcTemplate jdbcTemplate;
    private SyncRunSqliteAdapter adapter;

    @BeforeEach
    void setUp() {
        var ds = new SingleConnectionDataSource("jdbc:sqlite::memory:", true);
        jdbcTemplate = new JdbcTemplate(ds);

        jdbcTemplate.execute("""
            CREATE TABLE IF NOT EXISTS sync_runs (
                id TEXT PRIMARY KEY,
                status TEXT NOT NULL DEFAULT 'RUNNING',
                started_at TEXT NOT NULL,
                completed_at TEXT,
                salas_count INTEGER NOT NULL DEFAULT 0,
                artists_count INTEGER NOT NULL DEFAULT 0,
                concerts_count INTEGER NOT NULL DEFAULT 0,
                errors_count INTEGER NOT NULL DEFAULT 0,
                discrepancies_count INTEGER NOT NULL DEFAULT 0,
                error_message TEXT,
                created_at TEXT NOT NULL
            )
            """);

        var txTemplate = new TransactionTemplate(new DataSourceTransactionManager(ds));
        adapter = new SyncRunSqliteAdapter(jdbcTemplate, txTemplate);
    }

    @Test
    void start_insertsRunningRowAndReturnsId() {
        String runId = adapter.start();

        assertThat(runId).isNotBlank();
        Integer count = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sync_runs WHERE id = ? AND status = 'running'",
            Integer.class, runId
        );
        assertThat(count).isEqualTo(1);
    }

    @Test
    void complete_updatesStatusAndCounts() {
        String runId = adapter.start();

        adapter.complete(runId, 5, 10, 20, 2, 3);

        SyncRun run = adapter.findById(runId).orElseThrow();
        assertThat(run.status()).isEqualTo("completed");
        assertThat(run.completedAt()).isNotNull();
        assertThat(run.salasCount()).isEqualTo(5);
        assertThat(run.artistsCount()).isEqualTo(10);
        assertThat(run.concertsCount()).isEqualTo(20);
        assertThat(run.errorsCount()).isEqualTo(2);
        assertThat(run.discrepanciesCount()).isEqualTo(3);
    }

    @Test
    void fail_updatesStatusAndErrorMessage() {
        String runId = adapter.start();

        adapter.fail(runId, "Scraper timed out");

        SyncRun run = adapter.findById(runId).orElseThrow();
        assertThat(run.status()).isEqualTo("failed");
        assertThat(run.completedAt()).isNotNull();
        assertThat(run.errorMessage()).isEqualTo("Scraper timed out");
    }

    @Test
    void findLatest_returnsEmptyWhenNoRuns() {
        Optional<SyncRun> result = adapter.findLatest();

        assertThat(result).isEmpty();
    }

    @Test
    void findLatest_returnsMostRecentRun() {
        String firstId = adapter.start();
        adapter.complete(firstId, 1, 1, 1, 0, 0);
        String secondId = adapter.start();
        adapter.complete(secondId, 2, 2, 2, 0, 0);

        Optional<SyncRun> result = adapter.findLatest();

        assertThat(result).isPresent();
        assertThat(result.get().id()).isEqualTo(secondId);
    }

    @Test
    void findById_returnsEmptyWhenNotFound() {
        Optional<SyncRun> result = adapter.findById("nonexistent-id");

        assertThat(result).isEmpty();
    }

    @Test
    void isRunning_returnsFalseWhenNoActiveRun() {
        assertThat(adapter.isRunning()).isFalse();
    }

    @Test
    void isRunning_returnsTrueWhenRunExists() {
        adapter.start();

        assertThat(adapter.isRunning()).isTrue();
    }

    @Test
    void isRunning_returnsFalseAfterRunCompletes() {
        String runId = adapter.start();
        adapter.complete(runId, 0, 0, 0, 0, 0);

        assertThat(adapter.isRunning()).isFalse();
    }
}
