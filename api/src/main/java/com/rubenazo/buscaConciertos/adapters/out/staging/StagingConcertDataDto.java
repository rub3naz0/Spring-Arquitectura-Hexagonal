package com.rubenazo.buscaConciertos.adapters.out.staging;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.rubenazo.buscaConciertos.domain.Concert;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record StagingConcertDataDto(
    List<StagingConcertDto> data,
    @JsonAlias("deleted_ids") List<String> deletedIds
) {
    public record StagingConcertDto(
        String id,
        @JsonAlias("sala_concierto_id") String salaConciertoId,
        @JsonAlias("artist_ids") List<String> artistIds,
        String date,
        String time,
        Double price,
        @JsonAlias("ticket_url") String ticketUrl,
        @JsonAlias("source_url") String sourceUrl,
        @JsonAlias("updated_at") String updatedAt
    ) {
        public Concert toDomain() {
            return new Concert(id, salaConciertoId, artistIds,
                LocalDate.parse(date), time, price, ticketUrl, sourceUrl,
                Instant.parse(updatedAt));
        }
    }
}
