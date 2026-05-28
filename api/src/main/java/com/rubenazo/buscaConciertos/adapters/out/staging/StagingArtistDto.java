package com.rubenazo.buscaConciertos.adapters.out.staging;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.rubenazo.buscaConciertos.domain.Artist;

import java.time.Instant;

public record StagingArtistDto(
    String id,
    String name,
    String genre,
    @JsonAlias("image_url") String imageUrl,
    String website,
    @JsonAlias("updated_at") String updatedAt
) {
    public Artist toDomain() {
        return new Artist(id, name, genre, imageUrl, website, null, Instant.parse(updatedAt));
    }
}
