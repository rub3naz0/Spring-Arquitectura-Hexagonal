package com.rubenazo.buscaConciertos.adapters.in;

import com.rubenazo.buscaConciertos.adapters.in.dto.DataQualityIssueDto;
import com.rubenazo.buscaConciertos.application.ports.in.DataQualityInputPort;
import com.rubenazo.buscaConciertos.domain.DataQuality;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DataQualityAdminApiTest {

    private static final Instant FIXED = Instant.parse("2026-05-28T10:00:00Z");

    @Mock
    private DataQualityInputPort dataQualityInputPort;

    private DataQualityAdminApi api;

    @BeforeEach
    void setUp() {
        api = new DataQualityAdminApi(dataQualityInputPort);
    }

    // --- Scenario: list all issues (no filter) ---

    @Test
    void listIssues_returns200WithAllIssuesWhenNoFilter() {
        List<DataQuality> issues = List.of(
            new DataQuality(1L, "sala", "s1", "phone", "auto_found", "non_severe", "+34 91 000", "https://src.com", FIXED),
            new DataQuality(2L, "artist", "a1", "genre", "missing", "severe", null, null, FIXED)
        );
        when(dataQualityInputPort.listIssues(null)).thenReturn(issues);

        ResponseEntity<List<DataQualityIssueDto>> response = api.listIssues(null);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).hasSize(2);
    }

    // --- Scenario: filter by status ---

    @Test
    void listIssues_returns200WithFilteredIssuesWhenStatusProvided() {
        DataQuality dq = new DataQuality(1L, "sala", "s1", "phone", "auto_found",
                "non_severe", "+34 91 000", "https://src.com", FIXED);
        when(dataQualityInputPort.listIssues("auto_found")).thenReturn(List.of(dq));

        ResponseEntity<List<DataQualityIssueDto>> response = api.listIssues("auto_found");

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).hasSize(1);
        assertThat(response.getBody().get(0).status()).isEqualTo("auto_found");
    }

    // --- Scenario: unknown status → 400 ---

    @Test
    void listIssues_propagates400WhenInputPortThrowsBadRequest() {
        when(dataQualityInputPort.listIssues("invalid_value"))
            .thenThrow(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown status: invalid_value"));

        assertThatThrownBy(() -> api.listIssues("invalid_value"))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST));
    }

    // --- Scenario: approve — 200 on valid transition ---

    @Test
    void approve_returns200WhenApprovalSucceeds() {
        doNothing().when(dataQualityInputPort).approve(1L);

        ResponseEntity<Void> response = api.approve(1L);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        verify(dataQualityInputPort).approve(1L);
    }

    // --- Scenario: approve — 404 on missing id ---

    @Test
    void approve_propagates404WhenIdNotFound() {
        doThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found"))
            .when(dataQualityInputPort).approve(999L);

        assertThatThrownBy(() -> api.approve(999L))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND));
    }

    // --- Scenario: approve — 409 on invalid state transition ---

    @Test
    void approve_propagates409WhenAlreadyApproved() {
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Already approved"))
            .when(dataQualityInputPort).approve(2L);

        assertThatThrownBy(() -> api.approve(2L))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT));
    }

    // --- Scenario: reject — 200 on valid transition ---

    @Test
    void reject_returns200WhenRejectionSucceeds() {
        doNothing().when(dataQualityInputPort).reject(3L);

        ResponseEntity<Void> response = api.reject(3L);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        verify(dataQualityInputPort).reject(3L);
    }

    // --- Scenario: reject — 404 on missing id ---

    @Test
    void reject_propagates404WhenIdNotFound() {
        doThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found"))
            .when(dataQualityInputPort).reject(888L);

        assertThatThrownBy(() -> api.reject(888L))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND));
    }

    // --- Scenario: reject — 409 on invalid state transition ---

    @Test
    void reject_propagates409WhenAlreadyRejected() {
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT, "Already rejected"))
            .when(dataQualityInputPort).reject(5L);

        assertThatThrownBy(() -> api.reject(5L))
            .isInstanceOf(ResponseStatusException.class)
            .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT));
    }

    // --- Scenario: DTO mapping — from(DataQuality) is called for each item ---

    @Test
    void listIssues_mapsDomainToDto() {
        DataQuality dq = new DataQuality(7L, "artist", "a2", "website", "auto_found",
                "non_severe", "https://artist.com", "https://tavily.com", FIXED);
        when(dataQualityInputPort.listIssues(null)).thenReturn(List.of(dq));

        ResponseEntity<List<DataQualityIssueDto>> response = api.listIssues(null);

        DataQualityIssueDto dto = response.getBody().get(0);
        assertThat(dto.id()).isEqualTo(7L);
        assertThat(dto.entityType()).isEqualTo("artist");
        assertThat(dto.entityId()).isEqualTo("a2");
        assertThat(dto.field()).isEqualTo("website");
        assertThat(dto.suggested()).isEqualTo("https://artist.com");
        assertThat(dto.source()).isEqualTo("https://tavily.com");
        assertThat(dto.updatedAt()).isEqualTo(FIXED);
    }

    // --- Scenario: sync bump fires — confirmed by approve delegating to port ---

    @Test
    void approve_delegatesToInputPortWhichHandlesSyncBump() {
        doNothing().when(dataQualityInputPort).approve(10L);

        api.approve(10L);

        // The controller delegates; the sync bump is the port's responsibility
        verify(dataQualityInputPort, times(1)).approve(10L);
    }
}
