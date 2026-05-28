package com.rubenazo.buscaConciertos.adapters.in;

import com.rubenazo.buscaConciertos.adapters.in.dto.DataQualityIssueDto;
import com.rubenazo.buscaConciertos.application.ports.in.DataQualityInputPort;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin/quality")
@Tag(name = "Admin — Data Quality")
public class DataQualityAdminApi {

    private final DataQualityInputPort dataQualityInputPort;

    public DataQualityAdminApi(DataQualityInputPort dataQualityInputPort) {
        this.dataQualityInputPort = dataQualityInputPort;
    }

    @Operation(
        summary = "List data quality issues",
        description = "Returns all data quality issues. Optionally filter by status."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Issues returned"),
        @ApiResponse(responseCode = "400", description = "Unknown status value")
    })
    @GetMapping
    public ResponseEntity<List<DataQualityIssueDto>> listIssues(
            @RequestParam(required = false) String status) {
        List<DataQualityIssueDto> dtos = dataQualityInputPort.listIssues(status)
                .stream()
                .map(DataQualityIssueDto::from)
                .toList();
        return ResponseEntity.ok(dtos);
    }

    @Operation(
        summary = "Approve a data quality suggestion",
        description = "Approves the suggestion, writes the value back to the entity, and bumps sync metadata."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Suggestion approved"),
        @ApiResponse(responseCode = "404", description = "Issue not found"),
        @ApiResponse(responseCode = "409", description = "Issue already approved or rejected")
    })
    @PostMapping("/{id}/approve")
    public ResponseEntity<Void> approve(@PathVariable Long id) {
        dataQualityInputPort.approve(id);
        return ResponseEntity.ok().build();
    }

    @Operation(
        summary = "Reject a data quality suggestion",
        description = "Rejects the suggestion. The source entity is not modified."
    )
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Suggestion rejected"),
        @ApiResponse(responseCode = "404", description = "Issue not found"),
        @ApiResponse(responseCode = "409", description = "Issue already approved or rejected")
    })
    @PostMapping("/{id}/reject")
    public ResponseEntity<Void> reject(@PathVariable Long id) {
        dataQualityInputPort.reject(id);
        return ResponseEntity.ok().build();
    }
}
