package com.rubenazo.buscaConciertos.application.ports.out;

import com.rubenazo.buscaConciertos.domain.SalaConcierto;

import java.time.Instant;
import java.util.List;

public interface SalaConciertoRepositoryPort {
    List<SalaConcierto> findAll();
    List<SalaConcierto> findModifiedAfter(Instant since);
}
