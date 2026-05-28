package com.rubenazo.buscaConciertos.application.ports.out;

import com.rubenazo.buscaConciertos.domain.Artist;
import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;

import java.util.List;

public interface StagingDataPort {
    boolean hasData();
    List<SalaConcierto> readSalas();
    List<Artist> readArtists();
    List<Concert> readConcerts();
    List<String> readDeletedConcertIds();
}
