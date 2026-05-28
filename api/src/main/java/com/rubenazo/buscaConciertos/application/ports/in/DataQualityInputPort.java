package com.rubenazo.buscaConciertos.application.ports.in;

import com.rubenazo.buscaConciertos.domain.DataQuality;

import java.util.List;

public interface DataQualityInputPort {
    List<DataQuality> listIssues(String status);
    void approve(Long id);
    void reject(Long id);
}
