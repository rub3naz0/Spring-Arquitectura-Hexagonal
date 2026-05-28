package com.rubenazo.buscaConciertos.scraper.application.ports.out;

import com.rubenazo.buscaConciertos.domain.Artist;
import com.rubenazo.buscaConciertos.domain.Concert;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;

import java.util.List;

public interface StagingWriterPort {
    void writeSalas(List<SalaConcierto> salas);
    void writeArtists(List<Artist> artists);
    void writeConcerts(List<Concert> concerts, List<String> deletedIds);
}
