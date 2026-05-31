package com.rubenazo.buscaConciertos.application.ports.out;

import com.rubenazo.buscaConciertos.domain.Artist;

import java.time.Instant;

public interface ArtistWritePort {
    void upsert(Artist artist);
    void updateField(String id, String field, String value, Instant updatedAt);
    void touchUpdatedAt(String id, Instant updatedAt);
}
