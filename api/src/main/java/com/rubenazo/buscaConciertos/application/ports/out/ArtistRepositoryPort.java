package com.rubenazo.buscaConciertos.application.ports.out;

import com.rubenazo.buscaConciertos.domain.Artist;

import java.time.Instant;
import java.util.List;

public interface ArtistRepositoryPort {
    List<Artist> findAll();
    List<Artist> findModifiedAfter(Instant since);
}
