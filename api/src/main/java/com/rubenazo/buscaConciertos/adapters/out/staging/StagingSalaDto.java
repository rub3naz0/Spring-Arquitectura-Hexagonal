package com.rubenazo.buscaConciertos.adapters.out.staging;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;

import java.time.Instant;

public record StagingSalaDto(
    String id,
    String name,
    String address,
    String city,
    String province,
    Double lat,
    Double lng,
    @JsonAlias("image_url") String imageUrl,
    String description,
    @JsonAlias("source_url") String sourceUrl,
    @JsonAlias("updated_at") String updatedAt
) {
    public SalaConcierto toDomain() {
        return new SalaConcierto(id, name, address, city, province, lat, lng,
            imageUrl, description, sourceUrl, Instant.parse(updatedAt));
    }
}
