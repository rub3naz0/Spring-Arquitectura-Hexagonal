package com.rubenazo.buscaConciertos.application.ports.out;

import com.rubenazo.buscaConciertos.domain.DataQuality;

import java.time.Instant;
import java.util.List;

public interface DataQualityWritePort {
    void saveAll(List<DataQuality> issues);
    void updateSuggestion(Long id, String status, String suggested, String source, Double score, Instant updatedAt);
    void updateStatus(Long id, String status, Instant updatedAt);
}
