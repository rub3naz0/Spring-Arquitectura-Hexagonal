package com.rubenazo.buscaConciertos.application.ports.out;

import com.rubenazo.buscaConciertos.domain.SalaConcierto;

import java.time.Instant;

public interface SalaConciertoWritePort {
    void upsert(SalaConcierto sala);
    void updateField(String id, String field, String value, Instant updatedAt);
}
