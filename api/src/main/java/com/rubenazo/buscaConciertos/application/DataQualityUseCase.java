package com.rubenazo.buscaConciertos.application;

import com.rubenazo.buscaConciertos.application.ports.in.DataQualityInputPort;
import com.rubenazo.buscaConciertos.application.ports.out.ArtistRepositoryPort;
import com.rubenazo.buscaConciertos.application.ports.out.ArtistWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.DataQualityRepositoryPort;
import com.rubenazo.buscaConciertos.application.ports.out.DataQualityWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SalaConciertoRepositoryPort;
import com.rubenazo.buscaConciertos.application.ports.out.SalaConciertoWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SyncMetadataWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.TavilySearchPort;
import com.rubenazo.buscaConciertos.domain.DataQuality;
import com.rubenazo.buscaConciertos.domain.TavilyResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class DataQualityUseCase implements DataQualityInputPort {

    private static final Logger log = LoggerFactory.getLogger(DataQualityUseCase.class);

    private static final List<String> VALID_STATUSES = List.of(
        "missing", "auto_found", "approved", "auto_approved", "rejected"
    );
    private static final double SCORE_THRESHOLD = 0.7;

    // Enrichable fields per entity type — concerts are never enriched
    // Only fields that physically exist on the target table are listed here
    private static final Set<String> SALA_ENRICHABLE_FIELDS = Set.of("address", "description", "image_url");
    private static final Set<String> ARTIST_ENRICHABLE_FIELDS = Set.of("genre", "website", "description", "image_url");

    private static final String RESOURCE_ARTISTS = "artists";
    private static final String RESOURCE_SALAS = "salas-concierto";

    private final DataQualityRepositoryPort repository;
    private final DataQualityWritePort writer;
    private final TavilySearchPort tavilySearch;
    private final ArtistWritePort artistWritePort;
    private final SalaConciertoWritePort salaConciertoWritePort;
    private final SyncMetadataWritePort syncMetadataWritePort;
    private final Clock clock;
    private final int maxCallsPerImport;
    private final double autoFillThreshold;
    private final ArtistRepositoryPort artistRepository;
    private final SalaConciertoRepositoryPort salaRepository;

    public DataQualityUseCase(
        DataQualityRepositoryPort repository,
        DataQualityWritePort writer,
        TavilySearchPort tavilySearch,
        ArtistWritePort artistWritePort,
        SalaConciertoWritePort salaConciertoWritePort,
        SyncMetadataWritePort syncMetadataWritePort,
        Clock clock,
        @Value("${app.tavily.max-calls-per-import:20}") int maxCallsPerImport,
        ArtistRepositoryPort artistRepository,
        SalaConciertoRepositoryPort salaRepository,
        @Value("${app.tavily.auto-fill-threshold:0.8}") double autoFillThreshold
    ) {
        this.repository = repository;
        this.writer = writer;
        this.tavilySearch = tavilySearch;
        this.artistWritePort = artistWritePort;
        this.salaConciertoWritePort = salaConciertoWritePort;
        this.syncMetadataWritePort = syncMetadataWritePort;
        this.clock = clock;
        this.maxCallsPerImport = maxCallsPerImport;
        this.autoFillThreshold = autoFillThreshold;
        this.artistRepository = artistRepository;
        this.salaRepository = salaRepository;
    }

    @Async
    @EventListener
    public void onDataQualityCheck(DataQualityCheckEvent event) {
        List<DataQuality> missingRows = repository.findByStatus("missing");
        if (missingRows.isEmpty()) {
            return;
        }

        // Build slug→name lookup for natural-language Tavily queries
        Map<String, String> namesBySlug = new HashMap<>();
        artistRepository.findAll().forEach(a -> namesBySlug.put(a.id(), a.name()));
        salaRepository.findAll().forEach(s -> namesBySlug.put(s.id(), s.name()));

        // Partition: salas first (prioritized), then artists; skip concerts and non-enrichable fields
        List<DataQuality> salas = new ArrayList<>();
        List<DataQuality> artists = new ArrayList<>();
        for (DataQuality row : missingRows) {
            if ("sala".equals(row.entityType()) && SALA_ENRICHABLE_FIELDS.contains(row.field())) {
                salas.add(row);
            } else if ("artist".equals(row.entityType()) && ARTIST_ENRICHABLE_FIELDS.contains(row.field())) {
                artists.add(row);
            }
            // concerts and non-enrichable fields are skipped
        }

        List<DataQuality> ordered = new ArrayList<>(salas);
        ordered.addAll(artists);

        Instant now = Instant.now(clock);
        int callCount = 0;

        for (DataQuality row : ordered) {
            if (callCount >= maxCallsPerImport) {
                break;
            }
            String query = buildQuery(row, namesBySlug);
            try {
                List<TavilyResult> results = tavilySearch.search(query);
                callCount++;
                results.stream()
                    .filter(r -> r.score() >= SCORE_THRESHOLD)
                    .findFirst()
                    .ifPresent(best -> {
                        boolean isSevere = isSevereField(row.entityType(), row.field());
                        boolean autoFillable = !isSevere && best.score() >= autoFillThreshold;
                        if (autoFillable) {
                            applyResolution(row.entityType(), row.entityId(), row.field(), best.content(), now);
                            writer.updateSuggestion(row.id(), "auto_approved", best.content(), best.url(), best.score(), now);
                        } else {
                            writer.updateSuggestion(row.id(), "auto_found", best.content(), best.url(), best.score(), now);
                        }
                    });
            } catch (Exception ex) {
                callCount++;
                log.error("Tavily search failed for entity_type={} entity_id={} field={}: {}",
                    row.entityType(), row.entityId(), row.field(), ex.getMessage(), ex);
            }
        }
    }

    private boolean isSevereField(String entityType, String field) {
        if ("sala".equals(entityType)) {
            return "address".equals(field);
        }
        if ("artist".equals(entityType)) {
            return "genre".equals(field);
        }
        return false;
    }

    private String buildQuery(DataQuality row, Map<String, String> namesBySlug) {
        String name = namesBySlug.getOrDefault(row.entityId(), row.entityId());
        return name + " " + row.field();
    }

    /**
     * Shared write path for both manual approve and auto-fill.
     * Writes the field value to the entity and bumps sync_meta.last_modified.
     */
    private void applyResolution(String entityType, String entityId, String field, String value, Instant now) {
        if ("artist".equals(entityType)) {
            artistWritePort.updateField(entityId, field, value, now);
            syncMetadataWritePort.updateLastModified(RESOURCE_ARTISTS, now);
        } else if ("sala".equals(entityType)) {
            salaConciertoWritePort.updateField(entityId, field, value, now);
            syncMetadataWritePort.updateLastModified(RESOURCE_SALAS, now);
        }
    }

    @Override
    public List<DataQuality> listIssues(String status) {
        return listIssues(status, null);
    }

    @Override
    public List<DataQuality> listIssues(String status, Double minScore) {
        if (status != null && !VALID_STATUSES.contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown status: " + status);
        }
        List<DataQuality> rows;
        if (status == null) {
            rows = VALID_STATUSES.stream()
                .flatMap(s -> repository.findByStatus(s).stream())
                .toList();
        } else {
            rows = repository.findByStatus(status);
        }
        if (minScore != null) {
            double threshold = minScore;
            rows = rows.stream()
                .filter(dq -> dq.score() != null && dq.score() >= threshold)
                .toList();
        }
        return rows;
    }

    @Override
    public void approve(Long id) {
        DataQuality dq = findOrThrow(id);
        guardNotTerminal(dq);

        Instant now = Instant.now(clock);
        applyResolution(dq.entityType(), dq.entityId(), dq.field(), dq.suggested(), now);
        writer.updateStatus(id, "approved", now);
    }

    @Override
    public void reject(Long id) {
        DataQuality dq = findOrThrow(id);
        guardNotTerminal(dq);

        Instant now = Instant.now(clock);
        writer.updateStatus(id, "rejected", now);
    }

    @Override
    public int approveAll(double minScore, String severityFilter) {
        List<DataQuality> candidates = repository.findByStatusAndScore("auto_found", minScore, severityFilter);
        Instant now = Instant.now(clock);
        int count = 0;
        for (DataQuality dq : candidates) {
            applyResolution(dq.entityType(), dq.entityId(), dq.field(), dq.suggested(), now);
            writer.updateStatus(dq.id(), "approved", now);
            count++;
        }
        return count;
    }

    private DataQuality findOrThrow(Long id) {
        return repository.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                "Data quality issue not found: " + id));
    }

    private void guardNotTerminal(DataQuality dq) {
        if ("approved".equals(dq.status()) || "rejected".equals(dq.status()) || "auto_approved".equals(dq.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Cannot transition from status '" + dq.status() + "'");
        }
    }
}
