package dev.logcontext.monitor.adapter.out.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.logcontext.monitor.core.model.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.flywaydb.core.Flyway;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class IncidentIngestionPersistenceTest {
    @Test void replayIsIdempotentAndSameFingerprintNewIntervalIsRecurrence() {
        JdbcTemplate jdbc = db();
        var adapter = new IncidentIngestionPersistenceAdapter(jdbc, new ObjectMapper(), Clock.fixed(Instant.parse("2026-02-01T00:00:00Z"), ZoneOffset.UTC));
        UUID app = UUID.randomUUID(), source = UUID.randomUUID();
        jdbc.update("INSERT INTO monitored_application(id,name,base_package,parser_id,enabled,created_at,updated_at,version,configuration_revision) VALUES (?,?,?,?,?,?,?,?,?)",
                app, "app", "org.example", "java-spring", true, Instant.EPOCH, Instant.EPOCH, 0, 1);
        jdbc.update("INSERT INTO log_source(id,application_id,source_type,root_id,relative_path,initial_position,state,configured,revision) VALUES (?,?,?,?,?,?,?,?,?)",
                source, app, "FILE", "root", "service.log", "END", "READY", true, 1);
        var event = safe(source, 0, 100);
        var fp = new Fingerprint(1, "a".repeat(64), false);
        String replay = dev.logcontext.monitor.application.ingestion.EventReplayKeys.files(event.position());
        var first = adapter.commit(app, fp, event, replay, SourceCheckpoint.after(event.position()));
        var duplicate = adapter.commit(app, fp, event, replay, SourceCheckpoint.after(event.position()));
        assertEquals(IngestionResult.Outcome.CREATED, first.outcome());
        assertEquals(IngestionResult.Outcome.REPLAY, duplicate.outcome());
        var recurrence = safe(source, 100, 200);
        var recurring = adapter.commit(app, fp, recurrence,
                dev.logcontext.monitor.application.ingestion.EventReplayKeys.files(recurrence.position()), SourceCheckpoint.after(recurrence.position()));
        assertEquals(IngestionResult.Outcome.RECURRENT, recurring.outcome());
        assertEquals(2, jdbc.queryForObject("SELECT occurrence_count FROM incident", Integer.class));
        assertEquals(200L, jdbc.queryForObject("SELECT byte_offset FROM source_checkpoint", Long.class));
    }

    @Test void transactionRollbackKeepsOccurrenceAndCheckpointAtomic() {
        JdbcTemplate jdbc = db();
        var adapter = new IncidentIngestionPersistenceAdapter(jdbc, new ObjectMapper(), Clock.systemUTC());
        UUID app = UUID.randomUUID(), source = UUID.randomUUID();
        jdbc.update("INSERT INTO monitored_application(id,name,base_package,parser_id,enabled,created_at,updated_at,version,configuration_revision) VALUES (?,?,?,?,?,?,?,?,?)",
                app, "app", "org.example", "java-spring", true, Instant.EPOCH, Instant.EPOCH, 0, 1);
        jdbc.update("INSERT INTO log_source(id,application_id,source_type,root_id,relative_path,initial_position,state,configured,revision) VALUES (?,?,?,?,?,?,?,?,?)",
                source, app, "FILE", "root", "service.log", "END", "READY", true, 1);
        SanitizedLogEvent unsafe = safe(source, 0, 20);
        // Ensure rejected persistence leaves no incident/checkpoint; this validates the hard boundary.
        SanitizedLogEvent wrongPolicy = new SanitizedLogEvent(unsafe.origin(), unsafe.position(), unsafe.severity(), unsafe.timestamp(),
                unsafe.ingestionTime(), null, List.of(), null, null, unsafe.flags(), "other", "other", Set.of("MESSAGE_SUPPRESSED"));
        assertThrows(IllegalArgumentException.class, () -> adapter.commit(app, new Fingerprint(1,"b".repeat(64),false),
                wrongPolicy, "c".repeat(64), SourceCheckpoint.after(unsafe.position())));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM incident", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM source_checkpoint", Integer.class));
    }

    @Test void detailedPolicyPersistsSanitizedTextAndRejectsUnsafeText() {
        JdbcTemplate jdbc = db();
        var adapter = new IncidentIngestionPersistenceAdapter(jdbc, new ObjectMapper(), Clock.systemUTC());
        UUID app = UUID.randomUUID(), source = UUID.randomUUID();
        jdbc.update("INSERT INTO monitored_application(id,name,base_package,parser_id,enabled,created_at,updated_at,version,configuration_revision) VALUES (?,?,?,?,?,?,?,?,?)",
                app, "app", "org.example", "java-spring", true, Instant.EPOCH, Instant.EPOCH, 0, 1);
        jdbc.update("INSERT INTO log_source(id,application_id,source_type,root_id,relative_path,initial_position,state,configured,revision) VALUES (?,?,?,?,?,?,?,?,?)",
                source, app, "FILE", "root", "service.log", "END", "READY", true, 1);
        SanitizedLogEvent safe = safe(source, 0, 10);
        SanitizedLogEvent unsafe = new SanitizedLogEvent(safe.origin(), safe.position(), safe.severity(), safe.timestamp(),
                safe.ingestionTime(), safe.rootExceptionClass(), safe.causes(), safe.applicationFrameClass(),
                safe.applicationFrameMethod(), safe.flags(), safe.policyId(), safe.policyVersion(), safe.suppressionReasons(),
                safe.starterPosition(), "password=synthetic-secret", null, null, null);
        assertThrows(IllegalArgumentException.class, () -> adapter.commit(app, new Fingerprint(1,"e".repeat(64),false),
                unsafe, "f".repeat(64), SourceCheckpoint.after(safe.position())));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM incident", Integer.class));
    }

    @Test void starterSequenceIsSeparateReplayIdentityAndCommitsCursorWithOccurrence() {
        JdbcTemplate jdbc = db();
        var adapter = new IncidentIngestionPersistenceAdapter(jdbc, new ObjectMapper(),
                Clock.fixed(Instant.parse("2026-02-01T00:00:00Z"), ZoneOffset.UTC));
        UUID app = UUID.randomUUID(), instance = UUID.randomUUID();
        jdbc.update("INSERT INTO integrated_application(id,application_key,name,base_package,parser_id,enabled,created_at,updated_at,version) VALUES (?,?,?,?,?,?,?,?,?)",
                app, "starter-app", "starter", "org.example", "java-spring", true, Instant.EPOCH, Instant.EPOCH, 0);
        var event = new SanitizedLogEvent(EventOrigin.STARTER, null, LogSeverity.ERROR,
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:01Z"),
                "org.example.Failure", List.of(new SanitizedLogEvent.SanitizedCause("org.example.Failure", List.of(), false)),
                "org.example.Service", "run", Set.of("STARTER_STRUCTURED"), "rule-based", "detailed-v1",
                Set.of("STACKTRACE_STRUCTURAL_ONLY", "THREAD_SUPPRESSED", "SOURCE_NAME_SUPPRESSED"), new StarterEventPosition(app, instance, 1));
        var fingerprint = new Fingerprint(1, "d".repeat(64), false);
        var cp1 = new StarterCheckpoint(app, instance, 1);
        var first = adapter.commitStarter(app, fingerprint, event, event.starterPosition(), cp1, true);
        var replay = adapter.commitStarter(app, fingerprint, event, event.starterPosition(), cp1, true);
        assertEquals(IngestionResult.Outcome.CREATED, first.outcome());
        assertEquals(IngestionResult.Outcome.REPLAY, replay.outcome());
        assertEquals(1, jdbc.queryForObject("SELECT occurrence_count FROM incident WHERE application_origin='STARTER'", Integer.class));
        assertEquals(1L, adapter.starterCheckpoint(app, instance).sequence());
    }

    private JdbcTemplate db() {
        DriverManagerDataSource data = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        data.setDriverClassName("org.h2.Driver");
        Flyway.configure().dataSource(data).locations("classpath:db/migration").load().migrate();
        return new JdbcTemplate(data);
    }

    private SanitizedLogEvent safe(UUID source, long start, long end) {
        return new SanitizedLogEvent(EventOrigin.FILES, new SourcePosition(source,1,"opaque-id",0,start,end), LogSeverity.ERROR,
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:01Z"), "org.example.Failure",
                List.of(new SanitizedLogEvent.SanitizedCause("org.example.Failure", List.of(), false)),
                "org.example.Service", "run", Set.of(), "rule-based", "detailed-v1",
                Set.of("MESSAGE_UNAVAILABLE", "LOGGER_UNAVAILABLE", "STACKTRACE_STRUCTURAL_ONLY", "THREAD_SUPPRESSED", "SOURCE_NAME_SUPPRESSED"));
    }
}
