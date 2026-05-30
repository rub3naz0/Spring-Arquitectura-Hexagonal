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
    String description,
    @JsonAlias("source_url") String sourceUrl,
    @JsonAlias("updated_at") String updatedAt
) {
    public Artist toDomain() {
        return new Artist(id, name, genre, imageUrl, website, sourceUrl, description, Instant.parse(updatedAt));
    }
}
