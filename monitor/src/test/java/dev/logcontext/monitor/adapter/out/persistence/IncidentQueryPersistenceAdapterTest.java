package dev.logcontext.monitor.adapter.out.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.logcontext.monitor.core.model.EventOrigin;
import dev.logcontext.monitor.core.model.IncidentQuery;
import dev.logcontext.monitor.core.model.IncidentStatus;
import dev.logcontext.monitor.core.model.LogSeverity;
import dev.logcontext.monitor.application.incident.IncidentDashboardRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class IncidentQueryPersistenceAdapterTest {
    @Test void searchIsBoundedStableFilteredAndOriginAware() {
        JdbcTemplate jdbc = db();
        IncidentQueryPersistenceAdapter adapter = new IncidentQueryPersistenceAdapter(jdbc, new ObjectMapper());
        UUID fileApp = application(jdbc, "file-app", false);
        UUID starterApp = application(jdbc, "starter-app", true);
        Instant sameTime = Instant.parse("2026-01-02T00:00:00Z");
        UUID first = incident(jdbc, fileApp, EventOrigin.FILES, LogSeverity.ERROR, IncidentStatus.OPEN, sameTime);
        UUID second = incident(jdbc, fileApp, EventOrigin.FILES, LogSeverity.WARN, IncidentStatus.RESOLVED, sameTime);
        incident(jdbc, fileApp, EventOrigin.FILES, LogSeverity.ERROR, IncidentStatus.OPEN, sameTime.minus(1, ChronoUnit.DAYS));
        incident(jdbc, starterApp, EventOrigin.STARTER, LogSeverity.FATAL, IncidentStatus.OPEN, sameTime);

        var result = adapter.search(new IncidentQuery(fileApp, LogSeverity.ERROR, IncidentStatus.OPEN,
                sameTime.minus(1, ChronoUnit.DAYS), sameTime.plus(1, ChronoUnit.DAYS), 0, 1));
        assertEquals(2, result.filteredTotal());
        assertEquals(3, result.applicationTotal());
        assertEquals(1, result.incidents().size());
        assertEquals(first, result.incidents().getFirst().id());
        assertEquals(EventOrigin.FILES, result.incidents().getFirst().origin());
        assertEquals(first, adapter.findDetail(first).orElseThrow().incident().id());
        assertEquals("file-app", adapter.findDetail(first).orElseThrow().applicationName());
        assertEquals(EventOrigin.STARTER, adapter.applicationChoices().stream()
                .filter(choice -> choice.id().equals(starterApp)).findFirst().orElseThrow().origin());
        assertNotEquals(first, second);
    }

    @Test void statusUpdateRequiresStatusAndOccurrenceSnapshotAndChangesOnlyStatus() {
        JdbcTemplate jdbc = db();
        IncidentQueryPersistenceAdapter adapter = new IncidentQueryPersistenceAdapter(jdbc, new ObjectMapper());
        UUID app = application(jdbc, "status-app", false);
        UUID id = incident(jdbc, app, EventOrigin.FILES, LogSeverity.ERROR, IncidentStatus.OPEN,
                Instant.parse("2026-01-02T00:00:00Z"));
        Instant snapshot = Instant.parse("2026-01-02T00:00:00Z");
        assertTrue(adapter.changeStatus(id, IncidentStatus.OPEN, 1, snapshot, IncidentStatus.IN_PROGRESS));
        assertFalse(adapter.changeStatus(id, IncidentStatus.OPEN, 1, snapshot, IncidentStatus.RESOLVED));
        assertEquals("IN_PROGRESS", jdbc.queryForObject("SELECT status FROM incident WHERE id=?", String.class, id));
        assertEquals(1L, jdbc.queryForObject("SELECT occurrence_count FROM incident WHERE id=?", Long.class, id));
        assertEquals("{}", jdbc.queryForObject("SELECT last_sample FROM incident WHERE id=?", String.class, id));
    }

    @Test void occurrenceAfterSnapshotPreventsStaleStatusUpdateWithoutChangingNewOccurrence() {
        JdbcTemplate jdbc = db();
        IncidentQueryPersistenceAdapter adapter = new IncidentQueryPersistenceAdapter(jdbc, new ObjectMapper());
        UUID app = application(jdbc, "stale-status-app", false);
        Instant snapshot = Instant.parse("2026-01-02T00:00:00Z");
        Instant newer = snapshot.plusSeconds(1);
        UUID id = incident(jdbc, app, EventOrigin.FILES, LogSeverity.ERROR, IncidentStatus.OPEN, snapshot);
        jdbc.update("UPDATE incident SET occurrence_count=2,last_seen=?,last_sample=? WHERE id=?", newer, "new-sample", id);

        assertFalse(adapter.changeStatus(id, IncidentStatus.OPEN, 1, snapshot, IncidentStatus.RESOLVED));

        assertEquals("OPEN", jdbc.queryForObject("SELECT status FROM incident WHERE id=?", String.class, id));
        assertEquals(2L, jdbc.queryForObject("SELECT occurrence_count FROM incident WHERE id=?", Long.class, id));
        assertEquals(newer, jdbc.queryForObject("SELECT last_seen FROM incident WHERE id=?", Timestamp.class, id).toInstant());
        assertEquals("new-sample", jdbc.queryForObject("SELECT last_sample FROM incident WHERE id=?", String.class, id));
    }

    @Test void searchMapsSanitizedSampleAndFallsBackToFirstWhenLastSampleIsInvalid() {
        JdbcTemplate jdbc = db();
        IncidentQueryPersistenceAdapter adapter = new IncidentQueryPersistenceAdapter(jdbc, new ObjectMapper());
        UUID app = application(jdbc, "sample-app", false);
        UUID id = incident(jdbc, app, EventOrigin.FILES, LogSeverity.ERROR, IncidentStatus.OPEN,
                Instant.parse("2026-01-02T00:00:00Z"));
        jdbc.update("UPDATE incident SET first_sample=?,last_sample=? WHERE id=?",
                "{\"origin\":\"FILES\",\"severity\":\"ERROR\",\"causes\":[],\"flags\":[\"SOURCE_GAP\"],"
                        + "\"suppressionReasons\":[],\"policyId\":\"rule-based\",\"policyVersion\":\"detailed-v1\"}",
                "not-json", id);

        var page = adapter.search(new IncidentQuery(app, null, null, null, null, 0, 100));

        assertEquals(1, page.incidents().size());
        assertNotNull(page.incidents().getFirst().firstSample());
        assertNull(page.incidents().getFirst().lastSample());
        assertFalse(page.incidents().getFirst().fingerprint().lowConfidence());
    }

    @Test void lowConfidenceProjectionUsesPersistedStructuralFieldAbsence() {
        JdbcTemplate jdbc = db();
        IncidentQueryPersistenceAdapter adapter = new IncidentQueryPersistenceAdapter(jdbc, new ObjectMapper());
        UUID app = application(jdbc, "low-confidence-app", false);
        UUID missingRoot = incident(jdbc, app, EventOrigin.FILES, LogSeverity.ERROR, IncidentStatus.OPEN, Instant.EPOCH);
        UUID missingFrame = incident(jdbc, app, EventOrigin.FILES, LogSeverity.ERROR, IncidentStatus.OPEN,
                Instant.EPOCH.plusSeconds(1));
        jdbc.update("UPDATE incident SET root_exception_class=NULL WHERE id=?", missingRoot);
        jdbc.update("UPDATE incident SET application_frame_class=NULL WHERE id=?", missingFrame);

        var page = adapter.search(new IncidentQuery(app, null, null, null, null, 0, 25));

        assertTrue(page.incidents().stream().filter(item -> item.id().equals(missingRoot)).findFirst()
                .orElseThrow().fingerprint().lowConfidence());
        assertTrue(page.incidents().stream().filter(item -> item.id().equals(missingFrame)).findFirst()
                .orElseThrow().fingerprint().lowConfidence());
    }

    @Test void fileSourcesSummaryOnlyReturnsConfiguredSourceStates() {
        JdbcTemplate jdbc = db();
        IncidentQueryPersistenceAdapter adapter = new IncidentQueryPersistenceAdapter(jdbc, new ObjectMapper());
        UUID app = application(jdbc, "sources-app", false);
        UUID sourceId = UUID.randomUUID();
        jdbc.update("INSERT INTO log_source(id,application_id,source_type,root_id,relative_path,initial_position,state,configured,revision) VALUES (?,?,?,?,?,?,?,?,?)",
                sourceId, app, "FILE", "root", "service.log", "END", "WAITING_FILE", true, 1);
        IncidentDashboardRepository.SourceSummary summary = adapter.sourceSummary(app, EventOrigin.FILES);
        assertEquals(1, summary.files().size());
        assertEquals(sourceId, summary.files().getFirst().id());
        assertEquals("WAITING_FILE", summary.files().getFirst().state());
    }

    @Test void starterGapIncludesIntermediateOccurrenceAndIsScopedToApplication() {
        JdbcTemplate jdbc = db();
        IncidentQueryPersistenceAdapter adapter = new IncidentQueryPersistenceAdapter(jdbc, new ObjectMapper());
        UUID app = application(jdbc, "starter-gap-app", true);
        UUID otherApp = application(jdbc, "other-starter-gap-app", true);
        UUID id = UUID.randomUUID();
        Instant now = Instant.parse("2026-01-02T00:00:00Z");
        jdbc.update("INSERT INTO incident(id,application_id,application_origin,integrated_application_id,fingerprint_version,fingerprint,severity,status,occurrence_count,first_seen,last_seen,first_sample,last_sample) VALUES (?,?, 'STARTER', ?,1,?,'ERROR','OPEN',1,?,?,?,?)",
                id, app, app, "f".repeat(64), now, now, "{}", "{}");
        occurrence(jdbc, app, id, UUID.randomUUID(), 1, "{\"flags\":[]}");
        occurrence(jdbc, app, id, UUID.randomUUID(), 2, "{\"flags\":[\"SOURCE_GAP\"]}");
        occurrence(jdbc, app, id, UUID.randomUUID(), 3, "{\"flags\":[]}");

        UUID otherId = UUID.randomUUID();
        jdbc.update("INSERT INTO incident(id,application_id,application_origin,integrated_application_id,fingerprint_version,fingerprint,severity,status,occurrence_count,first_seen,last_seen,first_sample,last_sample) VALUES (?,?, 'STARTER', ?,1,?,'ERROR','OPEN',1,?,?,?,?)",
                otherId, otherApp, otherApp, "e".repeat(64), now, now, "{}", "{}");
        occurrence(jdbc, otherApp, otherId, UUID.randomUUID(), 1, "{\"flags\":[\"SOURCE_GAP\"]}");

        var summary = adapter.sourceSummary(app, EventOrigin.STARTER);
        assertTrue(summary.starterGap());
        assertFalse(adapter.sourceSummary(application(jdbc, "clean-starter-app", true), EventOrigin.STARTER).starterGap());
        assertEquals(0, summary.starterInstanceCount());
        assertNull(summary.starterLastReceivedAt());
    }

    private void occurrence(JdbcTemplate jdbc, UUID app, UUID incidentId, UUID instanceId, long sequence, String sample) {
        jdbc.update("INSERT INTO incident_occurrence(id,incident_id,replay_key,origin,starter_application_id,instance_id,sequence,occurred_at,ingested_at,sanitized_sample) VALUES (?,?,?,'STARTER',?,?,?,?,?,?)",
                UUID.randomUUID(), incidentId, UUID.randomUUID().toString().replace("-", "").repeat(2), app,
                instanceId, sequence, Instant.EPOCH, Instant.EPOCH, sample);
    }

    private JdbcTemplate db() {
        DriverManagerDataSource data = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        data.setDriverClassName("org.h2.Driver");
        Flyway.configure().dataSource(data).locations("classpath:db/migration").load().migrate();
        return new JdbcTemplate(data);
    }

    private UUID application(JdbcTemplate jdbc, String name, boolean starter) {
        UUID id = UUID.randomUUID();
        if (starter) {
            jdbc.update("INSERT INTO integrated_application(id,application_key,name,base_package,parser_id,enabled,created_at,updated_at,version) VALUES (?,?,?,?,?,?,?,?,?)",
                    id, name, name, "org.example", "java-spring", true, Instant.EPOCH, Instant.EPOCH, 0);
        } else {
            jdbc.update("INSERT INTO monitored_application(id,name,base_package,parser_id,enabled,created_at,updated_at,version,configuration_revision) VALUES (?,?,?,?,?,?,?,?,?)",
                    id, name, "org.example", "java-spring", true, Instant.EPOCH, Instant.EPOCH, 0, 1);
        }
        return id;
    }

    private UUID incident(JdbcTemplate jdbc, UUID app, EventOrigin origin, LogSeverity severity,
                          IncidentStatus status, Instant lastSeen) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO incident(id,application_id,application_origin,monitored_application_id,integrated_application_id,fingerprint_version,fingerprint,root_exception_class,application_frame_class,application_frame_method,severity,status,occurrence_count,first_seen,last_seen,first_sample,last_sample) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, app, origin.name(), origin == EventOrigin.FILES ? app : null,
                origin == EventOrigin.STARTER ? app : null, 1, UUID.randomUUID().toString().replace("-", "").repeat(2),
                "org.example.Failure", "org.example.Service", "run", severity.name(), status.name(), 1,
                lastSeen, lastSeen, "{}", "{}");
        return id;
    }
}
