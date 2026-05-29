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

    private static final List<String> VALID_STATUSES = List.of("missing", "auto_found", "approved", "rejected");
    private static final double SCORE_THRESHOLD = 0.7;

    // Enrichable fields per entity type — concerts are never enriched
    private static final Set<String> SALA_ENRICHABLE_FIELDS = Set.of("phone", "website", "address", "image_url");
    private static final Set<String> ARTIST_ENRICHABLE_FIELDS = Set.of("website", "genre");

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
        SalaConciertoRepositoryPort salaRepository
    ) {
        this.repository = repository;
        this.writer = writer;
        this.tavilySearch = tavilySearch;
        this.artistWritePort = artistWritePort;
        this.salaConciertoWritePort = salaConciertoWritePort;
        this.syncMetadataWritePort = syncMetadataWritePort;
        this.clock = clock;
        this.maxCallsPerImport = maxCallsPerImport;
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

        // Partition: salas first (prioritized), then artists; skip concerts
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
                    .ifPresent(best ->
                        writer.updateSuggestion(row.id(), "auto_found", best.content(), best.url(), now)
                    );
            } catch (Exception ex) {
                callCount++;
                log.error("Tavily search failed for entity_type={} entity_id={} field={}: {}",
                    row.entityType(), row.entityId(), row.field(), ex.getMessage(), ex);
            }
        }
    }

    private String buildQuery(DataQuality row, Map<String, String> namesBySlug) {
        String name = namesBySlug.getOrDefault(row.entityId(), row.entityId());
        return name + " " + row.field();
    }

    @Override
    public List<DataQuality> listIssues(String status) {
        if (status != null && !VALID_STATUSES.contains(status)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown status: " + status);
        }
        if (status == null) {
            return VALID_STATUSES.stream()
                .flatMap(s -> repository.findByStatus(s).stream())
                .toList();
        }
        return repository.findByStatus(status);
    }

    @Override
    public void approve(Long id) {
        DataQuality dq = findOrThrow(id);
        guardNotTerminal(dq);

        Instant now = Instant.now(clock);

        if ("artist".equals(dq.entityType())) {
            artistWritePort.updateField(dq.entityId(), dq.field(), dq.suggested(), now);
            syncMetadataWritePort.updateLastModified(RESOURCE_ARTISTS, now);
        } else if ("sala".equals(dq.entityType())) {
            salaConciertoWritePort.updateField(dq.entityId(), dq.field(), dq.suggested(), now);
            syncMetadataWritePort.updateLastModified(RESOURCE_SALAS, now);
        }

        writer.updateStatus(id, "approved", now);
    }

    @Override
    public void reject(Long id) {
        DataQuality dq = findOrThrow(id);
        guardNotTerminal(dq);

        Instant now = Instant.now(clock);
        writer.updateStatus(id, "rejected", now);
    }

    private DataQuality findOrThrow(Long id) {
        return repository.findById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                "Data quality issue not found: " + id));
    }

    private void guardNotTerminal(DataQuality dq) {
        if ("approved".equals(dq.status()) || "rejected".equals(dq.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "Cannot transition from status '" + dq.status() + "'");
        }
    }
}
