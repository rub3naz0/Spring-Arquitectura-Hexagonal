package com.rubenazo.buscaConciertos.adapters.in;

import com.rubenazo.buscaConciertos.adapters.in.dto.ImportResultDto;
import com.rubenazo.buscaConciertos.application.ImportResult;
import com.rubenazo.buscaConciertos.application.ports.in.ImportInputPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminApiTest {

    @Mock
    private ImportInputPort importInputPort;

    private AdminApi api;

    @BeforeEach
    void setUp() {
        api = new AdminApi(importInputPort);
    }

    @Test
    void importData_returns200WithImportResult() {
        ImportResult result = new ImportResult(2, 3, 5, 1, 0, List.of());
        when(importInputPort.importStagingData()).thenReturn(result);

        ResponseEntity<ImportResultDto> response = api.importData();

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().salasImported()).isEqualTo(2);
        assertThat(response.getBody().artistsImported()).isEqualTo(3);
        assertThat(response.getBody().concertsImported()).isEqualTo(5);
        assertThat(response.getBody().concertsMarkedDeleted()).isEqualTo(1);
        assertThat(response.getBody().errors()).isEmpty();
    }

    @Test
    void importData_delegatesToImportInputPort() {
        when(importInputPort.importStagingData()).thenReturn(new ImportResult(0, 0, 0, 0, 0, List.of()));

        api.importData();

        verify(importInputPort).importStagingData();
    }
}
