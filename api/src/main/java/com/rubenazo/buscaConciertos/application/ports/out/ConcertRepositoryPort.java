package com.rubenazo.buscaConciertos.application.ports.out;

import com.rubenazo.buscaConciertos.domain.Concert;

import java.time.Instant;
import java.util.List;

public interface ConcertRepositoryPort {
    List<Concert> findAll();
    List<Concert> findModifiedAfter(Instant since);
    List<String> getDeletedIds(Instant since);
}
