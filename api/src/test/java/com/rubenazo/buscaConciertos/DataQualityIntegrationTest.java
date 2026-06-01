package com.rubenazo.buscaConciertos;

import com.rubenazo.buscaConciertos.application.ports.out.ArtistWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.DataQualityRepositoryPort;
import com.rubenazo.buscaConciertos.application.ports.out.DataQualityWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SalaConciertoWritePort;
import com.rubenazo.buscaConciertos.application.ports.out.SyncMetadataPort;
import com.rubenazo.buscaConciertos.domain.Artist;
import com.rubenazo.buscaConciertos.domain.DataQuality;
import com.rubenazo.buscaConciertos.domain.SalaConcierto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DataQualityIntegrationTest {

    private static final Instant BASE_TIME = Instant.parse("2026-01-01T00:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataQualityWritePort dataQualityWritePort;

    @Autowired
    private DataQualityRepositoryPort dataQualityRepositoryPort;

    @Autowired
    private ArtistWritePort artistWritePort;

    @Autowired
    private SalaConciertoWritePort salaConciertoWritePort;

    @Autowired
    private SyncMetadataPort syncMetadataPort;

    @BeforeEach
    void cleanDb() {
        jdbcTemplate.execute("DELETE FROM data_quality");
        jdbcTemplate.execute("DELETE FROM concert_artists");
        jdbcTemplate.execute("DELETE FROM concerts");
        jdbcTemplate.execute("DELETE FROM artists");
        jdbcTemplate.execute("DELETE FROM salas_concierto");
        jdbcTemplate.execute("UPDATE sync_meta SET last_modified = '2020-01-01T00:00:00Z'");
    }

    // --- Scenario: list all issues returns 200 ---

    @Test
    void listIssues_returns200AndEmptyListWhenNoIssues() throws Exception {
        mockMvc.perform(get("/api/admin/quality"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$").isArray());
    }

    // --- Scenario: detect → list → approve → sync bump (full flow for artist) ---

    @Test
    void approveArtistSuggestion_writesFieldAndBumpsSyncMeta() throws Exception {
        // Insert a real artist with null genre
        Artist artist = new Artist("a1", "Vetusta Morla", null,
                null, null, null, null, BASE_TIME);
        artistWritePort.upsert(artist);

        // Simulate detection: insert a data_quality row manually (as SyncUseCase would)
        DataQuality dq = new DataQuality(null, "artist", "a1", "genre", "auto_found",
                "non_severe", "Indie Rock", "https://tavily.com", BASE_TIME);
        dataQualityWritePort.saveAll(List.of(dq));

        // Verify the row is in the DB
        List<DataQuality> issues = dataQualityRepositoryPort.findByStatus("auto_found");
        assertThat(issues).hasSize(1);
        Long issueId = issues.get(0).id();

        // Record sync_meta before approval
        Instant syncBefore = syncMetadataPort.getLastModified("artists");

        // Call approve endpoint
        mockMvc.perform(post("/api/admin/quality/" + issueId + "/approve"))
            .andExpect(status().isOk());

        // Verify: data_quality row is now 'approved'
        List<DataQuality> afterApprove = dataQualityRepositoryPort.findByStatus("approved");
        assertThat(afterApprove).hasSize(1);
        assertThat(afterApprove.get(0).status()).isEqualTo("approved");

        // Verify: artist genre was written back
        String genre = jdbcTemplate.queryForObject(
            "SELECT genre FROM artists WHERE id = 'a1'", String.class);
        assertThat(genre).isEqualTo("Indie Rock");

        // Verify: sync_meta.last_modified was bumped
        Instant syncAfter = syncMetadataPort.getLastModified("artists");
        assertThat(syncAfter).isAfter(syncBefore);
    }

    // --- Scenario: detect → approve for sala ---

    @Test
    void approveSalaSuggestion_writesFieldAndBumpsSalasSyncMeta() throws Exception {
        // Insert a real sala with null image_url
        SalaConcierto sala = new SalaConcierto("s1", "Sala Apolo", "C/ Nou de la Rambla, 113",
                "Barcelona", "Barcelona", 41.374, 2.168,
                null, null, null, BASE_TIME);
        salaConciertoWritePort.upsert(sala);

        // Insert data_quality row for image_url (phone/website removed from domain)
        DataQuality dq = new DataQuality(null, "sala", "s1", "image_url", "auto_found",
                "non_severe", "https://img.sala-apolo.com/logo.jpg", "https://tavily.com", BASE_TIME);
        dataQualityWritePort.saveAll(List.of(dq));

        List<DataQuality> issues = dataQualityRepositoryPort.findByStatus("auto_found");
        Long issueId = issues.get(0).id();

        Instant syncBefore = syncMetadataPort.getLastModified("salas-concierto");

        mockMvc.perform(post("/api/admin/quality/" + issueId + "/approve"))
            .andExpect(status().isOk());

        // Sala image_url was written back
        String imageUrl = jdbcTemplate.queryForObject(
            "SELECT image_url FROM salas_concierto WHERE id = 's1'", String.class);
        assertThat(imageUrl).isEqualTo("https://img.sala-apolo.com/logo.jpg");

        // sync_meta bumped
        Instant syncAfter = syncMetadataPort.getLastModified("salas-concierto");
        assertThat(syncAfter).isAfter(syncBefore);
    }

    // --- Scenario: reject — no entity write, no sync bump ---

    @Test
    void rejectSuggestion_setsStatusRejectedAndDoesNotBumpSync() throws Exception {
        Artist artist = new Artist("a2", "Sidonie", null,
                null, null, null, null, BASE_TIME);
        artistWritePort.upsert(artist);

        DataQuality dq = new DataQuality(null, "artist", "a2", "genre", "auto_found",
                "non_severe", "Pop Rock", "https://tavily.com", BASE_TIME);
        dataQualityWritePort.saveAll(List.of(dq));

        List<DataQuality> issues = dataQualityRepositoryPort.findByStatus("auto_found");
        Long issueId = issues.get(0).id();

        Instant syncBefore = syncMetadataPort.getLastModified("artists");

        mockMvc.perform(post("/api/admin/quality/" + issueId + "/reject"))
            .andExpect(status().isOk());

        List<DataQuality> rejected = dataQualityRepositoryPort.findByStatus("rejected");
        assertThat(rejected).hasSize(1);

        // artist genre was NOT written
        String genre = jdbcTemplate.queryForObject(
            "SELECT genre FROM artists WHERE id = 'a2'", String.class);
        assertThat(genre).isNull();

        // sync_meta NOT bumped
        Instant syncAfter = syncMetadataPort.getLastModified("artists");
        assertThat(syncAfter).isEqualTo(syncBefore);
    }

    // --- Scenario: approve non-existent row → 404 ---

    @Test
    void approve_returns404ForNonExistentId() throws Exception {
        mockMvc.perform(post("/api/admin/quality/99999/approve"))
            .andExpect(status().isNotFound());
    }

    // --- Scenario: approve already approved row → 409 ---

    @Test
    void approve_returns409WhenAlreadyApproved() throws Exception {
        Artist artist = new Artist("a3", "M Clan", null,
                null, null, null, null, BASE_TIME);
        artistWritePort.upsert(artist);

        DataQuality dq = new DataQuality(null, "artist", "a3", "genre", "approved",
                "non_severe", "Rock", "https://tavily.com", BASE_TIME);
        dataQualityWritePort.saveAll(List.of(dq));

        List<DataQuality> issues = dataQualityRepositoryPort.findByStatus("approved");
        Long issueId = issues.get(0).id();

        mockMvc.perform(post("/api/admin/quality/" + issueId + "/approve"))
            .andExpect(status().isConflict());
    }

    // --- Scenario: filter by status ---

    @Test
    void listIssues_filtersByStatus() throws Exception {
        DataQuality dq1 = new DataQuality(null, "artist", "a1", "genre", "auto_found",
                "non_severe", "Rock", "https://tavily.com", BASE_TIME);
        DataQuality dq2 = new DataQuality(null, "sala", "s1", "phone", "missing",
                "non_severe", null, null, BASE_TIME);
        dataQualityWritePort.saveAll(List.of(dq1, dq2));

        mockMvc.perform(get("/api/admin/quality?status=auto_found"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].status").value("auto_found"));
    }

    // --- Scenario: unknown status → 400 ---

    @Test
    void listIssues_returns400ForUnknownStatus() throws Exception {
        mockMvc.perform(get("/api/admin/quality?status=invalid_value"))
            .andExpect(status().isBadRequest());
    }
}
