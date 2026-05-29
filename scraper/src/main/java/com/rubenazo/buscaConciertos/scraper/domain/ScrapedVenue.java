package com.rubenazo.buscaConciertos.scraper.domain;

import com.rubenazo.buscaConciertos.domain.SalaConcierto;

import java.time.Instant;

public record ScrapedVenue(
    String id,
    String name,
    String address,
    String city,
    String province,
    Double lat,
    Double lng,
    String phone,
    String website,
    String imageUrl,
    String sourceUrl
) {
    public SalaConcierto toDomain(Instant updatedAt) {
        return new SalaConcierto(id, name, address, city, province,
            lat, lng, phone, website, imageUrl, sourceUrl, updatedAt);
    }
}
