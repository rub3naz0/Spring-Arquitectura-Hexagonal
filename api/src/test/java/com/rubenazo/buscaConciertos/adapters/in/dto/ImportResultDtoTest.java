package com.rubenazo.buscaConciertos.adapters.in.dto;

import com.rubenazo.buscaConciertos.application.ImportResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ImportResultDtoTest {

    @Test
    void from_mapsAllFieldsCorrectly() {
        ImportResult result = new ImportResult(3, 5, 10, 2, 4, List.of("error1", "error2"));

        ImportResultDto dto = ImportResultDto.from(result);

        assertThat(dto.salasImported()).isEqualTo(3);
        assertThat(dto.artistsImported()).isEqualTo(5);
        assertThat(dto.concertsImported()).isEqualTo(10);
        assertThat(dto.concertsMarkedDeleted()).isEqualTo(2);
        assertThat(dto.qualityIssuesFound()).isEqualTo(4);
        assertThat(dto.errors()).containsExactly("error1", "error2");
    }
}
