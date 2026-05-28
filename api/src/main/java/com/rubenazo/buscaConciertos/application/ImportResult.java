package com.rubenazo.buscaConciertos.application;

import java.util.List;

public record ImportResult(
    int salasImported,
    int artistsImported,
    int concertsImported,
    int concertsMarkedDeleted,
    int qualityIssuesFound,
    List<String> errors
) {}
