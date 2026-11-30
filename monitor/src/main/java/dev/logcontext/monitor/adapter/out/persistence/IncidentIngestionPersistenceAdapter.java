package dev.logcontext.monitor.adapter.out.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.logcontext.monitor.core.model.*;
import dev.logcontext.monitor.core.port.IncidentRepository;
import dev.logcontext.monitor.core.port.IngestionUnitOfWork;
import dev.logcontext.monitor.core.port.IncidentRetention;
import dev.logcontext.monitor.application.ingestion.EventReplayKeys;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.*;

/** JDBC persistence adapter. Only Safe DTOs reach the serializer and SQL parameters. */
@Repository
@Transactional
public class IncidentIngestionPersistenceAdapter implements IngestionUnitOfWork, IncidentRepository, IncidentRetention {
    private static final int SAMPLE_LIMIT = 100;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;

    public IncidentIngestionPersistenceAdapter(JdbcTemplate jdbc, ObjectMapper mapper, Clock clock) {
        this.jdbc = jdbc; this.mapper = mapper.copy().registerModule(new JavaTimeModule()); this.clock = clock;
    }

    @Override public boolean available() {
        try { jdbc.queryForObject("SELECT 1", Integer.class); return true; }
        catch (RuntimeException unavailable) { return false; }
    }

    @Override
    @Transactional public synchronized IngestionResult commit(UUID applicationId, Fingerprint fingerprint, SanitizedLogEvent event,
                                                String replayKey, SourceCheckpoint checkpoint) {
        requireSafe(event, EventOrigin.FILES);
        Optional<SourceCheckpoint> current = findCheckpoint(checkpoint.sourceId(), checkpoint.sourceRevision(),
                checkpoint.fileIdentity(), checkpoint.generation());
        if (current.isPresent() && checkpoint.byteOffset() <= current.get().byteOffset())
            return new IngestionResult(IngestionResult.Outcome.REPLAY, null, current.get());
        if (jdbc.queryForObject("SELECT COUNT(*) FROM incident_occurrence WHERE replay_key=?", Long.class, replayKey) > 0) {
            updateCheckpoint(checkpoint);
            return new IngestionResult(IngestionResult.Outcome.REPLAY, null, checkpoint);
        }
        Instant ingested = event.ingestionTime();
        Instant occurred = event.timestamp() == null ? ingested : event.timestamp();
        if (event.timestamp() == null) {
            event = withFlag(event, "TIMESTAMP_FALLBACK");
        }
        UUID incidentId = findIncidentId(applicationId, EventOrigin.FILES, fingerprint).orElse(null);
        boolean created = incidentId == null;
        if (created && jdbc.queryForObject("SELECT COUNT(*) FROM incident", Long.class) >= 10_000L)
            prune(ingested, 30, 9_999, 500);
        if (created) {
            incidentId = UUID.randomUUID();
            insertIncident(incidentId, applicationId, fingerprint, event, occurred);
        } else {
            updateIncident(incidentId, fingerprint, event, occurred);
        }
        UUID occurrenceId = UUID.randomUUID();
        String sample = serialize(event);
        insertOccurrence(occurrenceId, incidentId, replayKey, event, occurred, ingested, sample);
        updateSamples(incidentId, created, sample, occurred);
        updateCheckpoint(checkpoint);
        return new IngestionResult(created ? IngestionResult.Outcome.CREATED : IngestionResult.Outcome.RECURRENT,
                incidentId, checkpoint);
    }

    @Override
    @Transactional public synchronized IngestionResult commitStarter(UUID applicationId, Fingerprint fingerprint,
                                                       SanitizedLogEvent event, StarterEventPosition position,
                                                       StarterCheckpoint checkpoint, boolean createIncident) {
        requireSafe(event, EventOrigin.STARTER);
        String replayKey = EventReplayKeys.starter(position);
        StarterCheckpoint current = starterCheckpoint(applicationId, position.instanceId());
        if (position.sequence() <= current.sequence())
            return new IngestionResult(IngestionResult.Outcome.REPLAY, null, null);
        if (position.sequence() != current.sequence() + 1) throw new IllegalStateException("Starter cursor is not contiguous");
        UUID incidentId = null;
        IngestionResult.Outcome outcome = IngestionResult.Outcome.IGNORED;
        if (createIncident) {
            Instant ingested = event.ingestionTime();
            Instant occurred = event.timestamp() == null ? ingested : event.timestamp();
            if (event.timestamp() == null) event = withFlag(event, "TIMESTAMP_FALLBACK");
            incidentId = findIncidentId(applicationId, EventOrigin.STARTER, fingerprint).orElse(null);
            boolean created = incidentId == null;
            if (created && jdbc.queryForObject("SELECT COUNT(*) FROM incident", Long.class) >= 10_000L)
                prune(ingested, 30, 9_999, 500);
            if (created) {
                incidentId = UUID.randomUUID(); insertIncident(incidentId, applicationId, fingerprint, event, occurred);
            } else updateIncident(incidentId, fingerprint, event, occurred);
            String sample = serialize(event);
            insertOccurrence(UUID.randomUUID(), incidentId, replayKey, event, occurred, ingested, sample);
            updateSamples(incidentId, created, sample, occurred);
            outcome = created ? IngestionResult.Outcome.CREATED : IngestionResult.Outcome.RECURRENT;
        }
        updateStarterCheckpoint(checkpoint);
        return new IngestionResult(outcome, incidentId, null, new StarterCheckpoint(applicationId, position.instanceId(), position.sequence()));
    }

    @Override
    @Transactional public synchronized SourceCheckpoint advance(SourceCheckpoint checkpoint) {
        SourceCheckpoint current = findCheckpoint(checkpoint.sourceId(), checkpoint.sourceRevision(),
                checkpoint.fileIdentity(), checkpoint.generation()).orElse(null);
        if (current != null && current.byteOffset() >= checkpoint.byteOffset()) return current;
        updateCheckpoint(checkpoint);
        return checkpoint;
    }

    @Override
    @Transactional public synchronized StarterCheckpoint advanceStarter(StarterCheckpoint checkpoint) {
        StarterCheckpoint current = starterCheckpoint(checkpoint.applicationId(), checkpoint.instanceId());
        if (checkpoint.sequence() <= current.sequence()) return current;
        updateStarterCheckpoint(checkpoint);
        return checkpoint;
    }

    private void updateStarterCheckpoint(StarterCheckpoint checkpoint) {
        jdbc.update("MERGE INTO starter_checkpoint (application_id,instance_id,sequence,updated_at) KEY(application_id,instance_id) VALUES (?,?,?,?)",
                checkpoint.applicationId(), checkpoint.instanceId(), checkpoint.sequence(), Timestamp.from(clock.instant()));
    }

    @Override
    @Transactional(readOnly = true)
    public SourceCheckpoint checkpoint(UUID sourceId, long revision, String fileIdentity, long generation) {
        return findCheckpoint(sourceId, revision, fileIdentity, generation).orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public SourceCheckpoint latestCheckpoint(UUID sourceId, long revision, String fileIdentity) {
        List<SourceCheckpoint> rows = jdbc.query("SELECT generation,byte_offset FROM source_checkpoint WHERE source_id=? AND source_revision=? AND file_identity=? ORDER BY generation DESC",
                (rs, row) -> new SourceCheckpoint(sourceId, revision, fileIdentity, rs.getLong(1), rs.getLong(2)),
                sourceId, revision, fileIdentity);
        return rows.stream().findFirst().orElse(null);
    }

    @Override
    @Transactional
    public long ensureGeneration(UUID sourceId, long revision, String fileIdentity) {
        SourceCheckpoint latest = latestCheckpoint(sourceId, revision, fileIdentity);
        if (latest != null) return latest.generation();
        jdbc.update("INSERT INTO source_checkpoint(source_id,source_revision,file_identity,generation,byte_offset,updated_at) VALUES (?,?,?,?,?,?)",
                sourceId, revision, fileIdentity, 0L, 0L, Timestamp.from(clock.instant()));
        return 0;
    }

    @Override
    @Transactional(readOnly = true)
    public StarterCheckpoint starterCheckpoint(UUID applicationId, UUID instanceId) {
        List<StarterCheckpoint> found = jdbc.query("SELECT sequence FROM starter_checkpoint WHERE application_id=? AND instance_id=?",
                (rs, row) -> new StarterCheckpoint(applicationId, instanceId, rs.getLong(1)), applicationId, instanceId);
        return found.isEmpty() ? new StarterCheckpoint(applicationId, instanceId, 0) : found.getFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Incident> findById(UUID id) {
        return jdbc.query("SELECT * FROM incident WHERE id=?", this::mapIncident, id).stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public List<Incident> findRecent(UUID applicationId, int limit) {
        int bounded = Math.max(1, Math.min(100, limit));
        return jdbc.query("SELECT * FROM incident WHERE application_id=? ORDER BY last_seen DESC LIMIT ?",
                this::mapIncident, applicationId, bounded);
    }

    @Override
    @Transactional
    public int prune(Instant now, int retentionDays, int maxIncidents, int batchSize) {
        int batch = Math.max(1, Math.min(500, batchSize));
        int deleted = jdbc.update("DELETE FROM incident WHERE id IN (SELECT id FROM incident WHERE last_seen < ? ORDER BY last_seen LIMIT ?)",
                Timestamp.from(now.minusSeconds((long) retentionDays * 24 * 3600)), batch);
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM incident", Long.class);
        int excess = Math.max(0, count.intValue() - maxIncidents);
        if (excess > 0) {
            deleted += jdbc.update("DELETE FROM incident WHERE id IN (SELECT id FROM incident ORDER BY last_seen LIMIT ?)", Math.min(batch, excess));
        }
        return deleted;
    }

    private Optional<SourceCheckpoint> findCheckpoint(UUID sourceId, long revision, String identity, long generation) {
        List<SourceCheckpoint> rows = jdbc.query("SELECT byte_offset FROM source_checkpoint WHERE source_id=? AND source_revision=? AND file_identity=? AND generation=?",
                (rs, row) -> new SourceCheckpoint(sourceId, revision, identity, generation, rs.getLong(1)),
                sourceId, revision, identity, generation);
        return rows.stream().findFirst();
    }

    private void updateCheckpoint(SourceCheckpoint cp) {
        jdbc.update("MERGE INTO source_checkpoint (source_id,source_revision,file_identity,generation,byte_offset,updated_at) KEY(source_id,source_revision,file_identity,generation) VALUES (?,?,?,?,(SELECT CASE WHEN COALESCE(MAX(byte_offset),0) > ? THEN COALESCE(MAX(byte_offset),0) ELSE ? END FROM source_checkpoint WHERE source_id=? AND source_revision=? AND file_identity=? AND generation=?),?)",
                cp.sourceId(), cp.sourceRevision(), cp.fileIdentity(), cp.generation(), cp.byteOffset(), cp.byteOffset(),
                cp.sourceId(), cp.sourceRevision(), cp.fileIdentity(), cp.generation(), Timestamp.from(clock.instant()));
    }

    private Optional<UUID> findIncidentId(UUID app, EventOrigin origin, Fingerprint fingerprint) {
        return jdbc.query("SELECT id FROM incident WHERE application_origin=? AND application_id=? AND fingerprint_version=? AND fingerprint=?",
                (rs, row) -> rs.getObject(1, UUID.class), origin.name(), app, fingerprint.version(), fingerprint.value()).stream().findFirst();
    }

    private void insertIncident(UUID id, UUID app, Fingerprint fp, SanitizedLogEvent event, Instant occurred) {
        Instant firstLast = event.timestamp() == null ? event.ingestionTime() : occurred;
        UUID fileId = event.origin() == EventOrigin.FILES ? app : null;
        UUID starterId = event.origin() == EventOrigin.STARTER ? app : null;
        jdbc.update("INSERT INTO incident(id,application_id,application_origin,monitored_application_id,integrated_application_id,fingerprint_version,fingerprint,root_exception_class,application_frame_class,application_frame_method,severity,status,occurrence_count,first_seen,last_seen,first_sample,last_sample) VALUES (?,?,?,?,?,?,?,?,?,?,?,'OPEN',1,?,?,?,?)",
                id, app, event.origin().name(), fileId, starterId, fp.version(), fp.value(), safeClass(event.rootExceptionClass()), safeClass(event.applicationFrameClass()),
                safeMethod(event.applicationFrameMethod()), event.severity().name(), Timestamp.from(firstLast),
                Timestamp.from(firstLast), "{}", "{}");
    }

    private void updateIncident(UUID id, Fingerprint fp, SanitizedLogEvent event, Instant occurred) {
        jdbc.update("UPDATE incident SET occurrence_count=occurrence_count+1,severity=?,last_seen=CASE WHEN last_seen < ? THEN ? ELSE last_seen END,first_seen=CASE WHEN first_seen > ? THEN ? ELSE first_seen END,status=CASE WHEN status='RESOLVED' THEN 'OPEN' ELSE status END WHERE id=?",
                highestSeverity(id, event.severity()).name(), Timestamp.from(occurred), Timestamp.from(occurred),
                Timestamp.from(occurred), Timestamp.from(occurred), id);
    }

    private LogSeverity highestSeverity(UUID id, LogSeverity incoming) {
        String current = jdbc.queryForObject("SELECT severity FROM incident WHERE id=?", String.class, id);
        return severityRank(incoming) > severityRank(LogSeverity.valueOf(current)) ? incoming : LogSeverity.valueOf(current);
    }

    private void insertOccurrence(UUID id, UUID incidentId, String replayKey, SanitizedLogEvent event,
                                  Instant occurred, Instant ingested, String sample) {
        SourcePosition p = event.position(); StarterEventPosition sp = event.starterPosition();
        jdbc.update("INSERT INTO incident_occurrence(id,incident_id,replay_key,origin,source_id,source_revision,file_identity,generation,start_offset,end_offset,starter_application_id,instance_id,sequence,occurred_at,ingested_at,sanitized_sample) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                id, incidentId, replayKey, event.origin().name(), p == null ? null : p.sourceId(),
                p == null ? null : p.sourceRevision(), p == null ? null : p.fileIdentity(), p == null ? null : p.generation(),
                p == null ? null : p.startOffset(), p == null ? null : p.endOffset(),
                sp == null ? null : sp.applicationId(), sp == null ? null : sp.instanceId(), sp == null ? null : sp.sequence(),
                 Timestamp.from(occurred), Timestamp.from(ingested), sample);
        jdbc.update("DELETE FROM incident_occurrence WHERE incident_id=? AND id NOT IN (SELECT id FROM incident_occurrence WHERE incident_id=? ORDER BY ingested_at DESC LIMIT ?)", incidentId, incidentId, SAMPLE_LIMIT);
    }

    private void updateSamples(UUID incidentId, boolean created, String sample, Instant occurred) {
        if (created) jdbc.update("UPDATE incident SET occurrence_count=1,first_sample=?,last_sample=? WHERE id=?", sample, sample, incidentId);
        else {
            Instant first = jdbc.queryForObject("SELECT first_seen FROM incident WHERE id=?", (rs, row) -> rs.getTimestamp(1).toInstant(), incidentId);
            Instant last = jdbc.queryForObject("SELECT last_seen FROM incident WHERE id=?", (rs, row) -> rs.getTimestamp(1).toInstant(), incidentId);
            if (first != null && occurred.isBefore(first))
                jdbc.update("UPDATE incident SET first_sample=? WHERE id=?", sample, incidentId);
            if (last == null || !occurred.isBefore(last))
                jdbc.update("UPDATE incident SET last_sample=? WHERE id=?", sample, incidentId);
        }
    }

    private String serialize(SanitizedLogEvent event) {
        try { return mapper.writeValueAsString(event); }
        catch (Exception ignored) { throw new IllegalStateException("Safe event serialization failed"); }
    }

    private SanitizedLogEvent withFlag(SanitizedLogEvent event, String flag) {
        Set<String> flags = new LinkedHashSet<>(event.flags()); flags.add(flag);
        return new SanitizedLogEvent(event.origin(), event.position(), event.severity(), event.timestamp(), event.ingestionTime(),
                event.rootExceptionClass(), event.causes(), event.applicationFrameClass(), event.applicationFrameMethod(),
                flags, event.policyId(), event.policyVersion(), event.suppressionReasons(), event.starterPosition(),
                event.message(), event.logger(), event.thread(), event.stackTraceText());
    }

    private void requireSafe(SanitizedLogEvent event, EventOrigin origin) {
        if (event == null || event.origin() != origin || !DetailedPolicy.isAccepted(event)
                || (origin == EventOrigin.FILES && event.position() == null)
                || (origin == EventOrigin.STARTER && event.starterPosition() == null))
            throw new IllegalArgumentException("Unsafe event rejected");
        if (!safeStoredText(event.message(), 256 * 1024) || !safeStoredText(event.logger(), 128)
                || !safeStoredText(event.thread(), 256) || !safeStoredText(event.stackTraceText(), 256 * 1024))
            throw new IllegalArgumentException("Unsafe event rejected");
    }

    private static boolean safeStoredText(String value, int max) {
        if (value == null) return true;
        if (value.length() > max) return false;
        dev.logcontext.protocol.SensitiveTextSanitizer sanitizer = new dev.logcontext.protocol.SensitiveTextSanitizer();
        return value.equals(sanitizer.sanitizeBoundedText(value, max));
    }

    private Incident mapIncident(ResultSet rs, int row) throws SQLException {
        SanitizedLogEvent first = parse(rs.getString("first_sample"));
        SanitizedLogEvent last = parse(rs.getString("last_sample"));
        return new Incident(rs.getObject("id", UUID.class), rs.getObject("application_id", UUID.class),
                EventOrigin.valueOf(rs.getString("application_origin")),
                new Fingerprint(rs.getInt("fingerprint_version"), rs.getString("fingerprint"), false),
                rs.getString("root_exception_class"), rs.getString("application_frame_class"),
                rs.getString("application_frame_method"), LogSeverity.valueOf(rs.getString("severity")),
                IncidentStatus.valueOf(rs.getString("status")), rs.getLong("occurrence_count"),
                instant(rs, "first_seen"), instant(rs, "last_seen"), first, last);
    }
    private SanitizedLogEvent parse(String value) throws SQLException {
        try { return mapper.readValue(value, SanitizedLogEvent.class); }
        catch (Exception ignored) { throw new SQLException("Stored sanitized projection is invalid"); }
    }
    private Instant instant(ResultSet rs, String column) throws SQLException { return rs.getTimestamp(column).toInstant(); }
    private static int severityRank(LogSeverity value) { return switch (value) { case TRACE -> 0; case DEBUG -> 1; case INFO -> 2; case WARN -> 3; case ERROR -> 4; case FATAL -> 5; case UNKNOWN -> 2; }; }
    private static String safeClass(String value) {
        if (value == null || value.length() > 512) return null;
        String[] parts = value.split("\\.", -1);
        if (parts.length < 2) return null;
        for (String part : parts) {
            if (part.isEmpty() || !Character.isJavaIdentifierStart(part.codePointAt(0))) return null;
            for (int i = Character.charCount(part.codePointAt(0)); i < part.length();) {
                int cp = part.codePointAt(i);
                if (!Character.isJavaIdentifierPart(cp)) return null;
                i += Character.charCount(cp);
            }
        }
        return value;
    }
    private static String safeMethod(String value) {
        return value != null && (value.equals("<init>") || value.equals("<clinit>")
                || value.matches("[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]{0,255}")) ? value : null;
    }

    private static final class DetailedPolicy {
        static boolean isAccepted(SanitizedLogEvent event) {
            return "rule-based".equals(event.policyId()) && "detailed-v1".equals(event.policyVersion())
                    && event.suppressionReasons().stream().allMatch(reason -> reason.matches("[A-Z_]{1,64}"));
        }
    }
}
