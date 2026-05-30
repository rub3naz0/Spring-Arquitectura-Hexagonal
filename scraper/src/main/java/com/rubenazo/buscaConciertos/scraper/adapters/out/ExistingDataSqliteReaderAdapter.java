package com.rubenazo.buscaConciertos.scraper.adapters.out;

import com.rubenazo.buscaConciertos.scraper.application.ports.out.ExistingDataReaderPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import org.springframework.beans.factory.annotation.Autowired;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;

@Component
@Profile("recurring")
public class ExistingDataSqliteReaderAdapter implements ExistingDataReaderPort {

    private static final Logger log = LoggerFactory.getLogger(ExistingDataSqliteReaderAdapter.class);

    private final Supplier<Connection> connectionSupplier;
    private final Connection testConnectionRef;

    @Autowired
    public ExistingDataSqliteReaderAdapter(@Value("${scraper.db-path}") String dbPath) {
        String jdbcUrl = "jdbc:sqlite:" + dbPath;
        this.connectionSupplier = () -> {
            try {
                return DriverManager.getConnection(jdbcUrl);
            } catch (SQLException e) {
                throw new RuntimeException("Cannot open SQLite DB at " + jdbcUrl, e);
            }
        };
        this.testConnectionRef = null;
    }

    // Package-private constructor for test injection with a fixed connection
    ExistingDataSqliteReaderAdapter(String ignored, Connection testConnection) {
        this.connectionSupplier = null;
        this.testConnectionRef = testConnection;
    }

    @Override
    public Set<String> existingConcertIds() {
        return queryIds("SELECT id FROM concerts WHERE deleted = 0");
    }

    @Override
    public Set<String> existingArtistIds() {
        return queryIds("SELECT id FROM artists");
    }

    @Override
    public Set<String> enrichedArtistIds() {
        return queryIds("SELECT id FROM artists WHERE description IS NOT NULL AND description != ''");
    }

    @Override
    public Set<String> existingVenueIds() {
        return queryIds("SELECT id FROM salas_concierto");
    }

    private Set<String> queryIds(String sql) {
        Set<String> ids = new HashSet<>();
        if (testConnectionRef != null) {
            // Test path — use shared connection, do not close it
            try (Statement stmt = testConnectionRef.createStatement();
                 ResultSet rs = stmt.executeQuery(sql)) {
                while (rs.next()) {
                    ids.add(rs.getString(1));
                }
            } catch (SQLException e) {
                throw new RuntimeException("SQLite read failed", e);
            }
        } else {
            // Production path — open + close connection per query
            try (Connection conn = connectionSupplier.get();
                 Statement stmt = conn.createStatement();
                 ResultSet rs = stmt.executeQuery(sql)) {
                while (rs.next()) {
                    ids.add(rs.getString(1));
                }
            } catch (SQLException e) {
                log.error("Failed to query SQLite: {}", e.getMessage());
                throw new RuntimeException("SQLite read failed", e);
            }
        }
        return ids;
    }
}
