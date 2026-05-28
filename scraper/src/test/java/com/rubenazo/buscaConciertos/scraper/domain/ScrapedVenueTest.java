package com.rubenazo.buscaConciertos.scraper.domain;

import com.rubenazo.buscaConciertos.domain.SalaConcierto;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class ScrapedVenueTest {

    @Test
    void toDomain_mapsAllFields() {
        ScrapedVenue venue = new ScrapedVenue(
            "barcelona-sala-apolo", "Sala Apolo", "C/ Nou de la Rambla 113",
            "Barcelona", "Barcelona", 41.3735, 2.1700,
            "933441001", "http://sala.com", "http://img.jpg", "https://conciertos.club/barcelona/locales/sala-apolo"
        );
        Instant now = Instant.parse("2026-05-27T12:00:00Z");

        SalaConcierto domain = venue.toDomain(now);

        assertThat(domain.id()).isEqualTo("barcelona-sala-apolo");
        assertThat(domain.name()).isEqualTo("Sala Apolo");
        assertThat(domain.city()).isEqualTo("Barcelona");
        assertThat(domain.province()).isEqualTo("Barcelona");
        assertThat(domain.updatedAt()).isEqualTo(now);
    }

    @Test
    void toDomain_withNullOptionals_mapsWithNulls() {
        ScrapedVenue venue = new ScrapedVenue(
            "madrid-venue", "Venue", null, "Madrid", "Madrid",
            null, null, null, null, null, "https://conciertos.club/madrid/locales/venue"
        );
        SalaConcierto domain = venue.toDomain(Instant.now());

        assertThat(domain.address()).isNull();
        assertThat(domain.lat()).isNull();
        assertThat(domain.lng()).isNull();
    }
}
