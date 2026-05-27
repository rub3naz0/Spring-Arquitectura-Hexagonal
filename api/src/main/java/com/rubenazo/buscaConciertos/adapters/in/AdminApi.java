package com.rubenazo.buscaConciertos.adapters.in;

import com.rubenazo.buscaConciertos.adapters.in.dto.ImportResultDto;
import com.rubenazo.buscaConciertos.application.ports.in.ImportInputPort;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@Tag(name = "Admin")
public class AdminApi {

    private final ImportInputPort importInputPort;

    public AdminApi(ImportInputPort importInputPort) {
        this.importInputPort = importInputPort;
    }

    @Operation(
        summary = "Import staging data",
        description = "Imports all data from the staging directory into the database",
        responses = {
            @ApiResponse(responseCode = "200", description = "Import completed, check errors field for partial failures")
        }
    )
    @PostMapping("/import")
    public ResponseEntity<ImportResultDto> importData() {
        return ResponseEntity.ok(ImportResultDto.from(importInputPort.importStagingData()));
    }
}
