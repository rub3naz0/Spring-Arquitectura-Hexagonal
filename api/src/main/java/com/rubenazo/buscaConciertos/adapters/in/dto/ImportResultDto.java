package com.rubenazo.buscaConciertos.adapters.in.dto;

import com.rubenazo.buscaConciertos.application.ImportResult;

import java.util.List;

public record ImportResultDto(
    int salasImported,
    int artistsImported,
    int concertsImported,
    int concertsMarkedDeleted,
    int qualityIssuesFound,
    List<String> errors
) {
    public static ImportResultDto from(ImportResult result) {
        return new ImportResultDto(
            result.salasImported(),
            result.artistsImported(),
            result.concertsImported(),
            result.concertsMarkedDeleted(),
            result.qualityIssuesFound(),
            result.errors()
        );
    }
}
