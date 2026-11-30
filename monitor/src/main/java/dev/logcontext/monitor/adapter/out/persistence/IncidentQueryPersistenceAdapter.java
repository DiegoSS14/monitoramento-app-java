package dev.logcontext.monitor.adapter.out.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import dev.logcontext.monitor.application.incident.IncidentDashboardRepository;
import dev.logcontext.monitor.core.model.EventOrigin;
import dev.logcontext.monitor.core.model.Fingerprint;
import dev.logcontext.monitor.core.model.Incident;
import dev.logcontext.monitor.core.model.IncidentPage;
import dev.logcontext.monitor.core.model.IncidentQuery;
import dev.logcontext.monitor.core.model.IncidentStatus;
import dev.logcontext.monitor.core.model.LogSeverity;
import dev.logcontext.monitor.core.model.SanitizedLogEvent;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Read/status adapter returning safe dashboard projections rather than persistence rows. */
@Repository
public class IncidentQueryPersistenceAdapter implements IncidentDashboardRepository {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public IncidentQueryPersistenceAdapter(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper.copy().registerModule(new JavaTimeModule());
    }

    @Override
    @Transactional(readOnly = true)
    public List<ApplicationChoice> applicationChoices() {
        return jdbc.query("SELECT id,name,origin,enabled FROM ("
                        + "SELECT id,name,'FILES' AS origin,enabled FROM monitored_application "
                        + "UNION ALL SELECT id,name,'STARTER' AS origin,enabled FROM integrated_application) "
                        + "applications ORDER BY name,id,origin",
                (rs, row) -> new ApplicationChoice(rs.getObject("id", UUID.class), rs.getString("name"),
                        EventOrigin.valueOf(rs.getString("origin")), rs.getBoolean("enabled")));
    }

    @Override
    @Transactional(readOnly = true)
    public IncidentPage search(IncidentQuery query) {
        StringBuilder where = new StringBuilder(" WHERE application_id=?");
        List<Object> params = new ArrayList<>();
        params.add(query.applicationId());
        if (query.severity() != null) { where.append(" AND severity=?"); params.add(query.severity().name()); }
        if (query.status() != null) { where.append(" AND status=?"); params.add(query.status().name()); }
        if (query.fromInclusive() != null) { where.append(" AND last_seen>=?"); params.add(Timestamp.from(query.fromInclusive())); }
        if (query.toExclusive() != null) { where.append(" AND last_seen<?"); params.add(Timestamp.from(query.toExclusive())); }

        Long filtered = jdbc.queryForObject("SELECT COUNT(*) FROM incident" + where, Long.class, params.toArray());
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM incident WHERE application_id=?", Long.class,
                query.applicationId());
        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(query.size());
        pageParams.add((long) query.page() * query.size());
        List<Incident> incidents = jdbc.query("SELECT id,application_id,application_origin,fingerprint_version,fingerprint,"
                        + "root_exception_class,application_frame_class,application_frame_method,severity,status,"
                        + "occurrence_count,first_seen,last_seen,first_sample,last_sample FROM incident" + where
                        + " ORDER BY last_seen DESC,id ASC LIMIT ? OFFSET ?", (rs, row) -> mapIncident(rs, true),
                pageParams.toArray());
        return new IncidentPage(incidents, filtered == null ? 0 : filtered,
                total == null ? 0 : total, query.page(), query.size());
    }

    @Override
    @Transactional(readOnly = true)
    public SourceSummary sourceSummary(UUID applicationId, EventOrigin origin) {
        if (origin == EventOrigin.FILES) {
            List<FileSource> sources = jdbc.query("SELECT id,source_type,state FROM log_source "
                            + "WHERE application_id=? AND configured=TRUE ORDER BY id ASC",
                    (rs, row) -> new FileSource(rs.getObject("id", UUID.class), rs.getString("source_type"),
                            rs.getString("state")), applicationId);
            return new SourceSummary(sources, List.of(), "WAITING", false);
        }
        Boolean gap = jdbc.queryForObject("SELECT CASE WHEN EXISTS (SELECT 1 FROM incident_occurrence "
                        + "WHERE starter_application_id=? AND origin='STARTER' "
                        + "AND REGEXP_LIKE(sanitized_sample, '\"flags\"[[:space:]]*:[[:space:]]*\\[[^]]*\"SOURCE_GAP\"')) "
                        + "THEN TRUE ELSE FALSE END",
                Boolean.class, applicationId);
        return new SourceSummary(List.of(), List.of(), "WAITING", Boolean.TRUE.equals(gap));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<IncidentDetailData> findDetail(UUID incidentId) {
        List<IncidentDetailData> rows = jdbc.query("SELECT i.*, "
                        + "CASE WHEN i.application_origin='FILES' THEN ma.name ELSE ia.name END AS application_name "
                        + "FROM incident i LEFT JOIN monitored_application ma ON i.monitored_application_id=ma.id "
                        + "LEFT JOIN integrated_application ia ON i.integrated_application_id=ia.id WHERE i.id=?",
                (rs, row) -> new IncidentDetailData(mapIncident(rs, true), rs.getString("application_name")), incidentId);
        return rows.stream().findFirst();
    }

    @Override
    @Transactional
    public boolean changeStatus(UUID incidentId, IncidentStatus expected, long expectedOccurrenceCount,
                                 Instant expectedLastSeen, IncidentStatus replacement) {
        return jdbc.update("UPDATE incident SET status=? WHERE id=? AND status=? AND occurrence_count=? AND last_seen=?",
                replacement.name(), incidentId, expected.name(), expectedOccurrenceCount,
                Timestamp.from(expectedLastSeen)) == 1;
    }

    private Incident mapIncident(ResultSet rs, boolean includeSamples) throws SQLException {
        String rootExceptionClass = rs.getString("root_exception_class");
        String applicationFrameClass = rs.getString("application_frame_class");
        return new Incident(rs.getObject("id", UUID.class), rs.getObject("application_id", UUID.class),
                EventOrigin.valueOf(rs.getString("application_origin")),
                new Fingerprint(rs.getInt("fingerprint_version"), rs.getString("fingerprint"),
                        rootExceptionClass == null || applicationFrameClass == null),
                rootExceptionClass, applicationFrameClass,
                rs.getString("application_frame_method"), LogSeverity.valueOf(rs.getString("severity")),
                IncidentStatus.valueOf(rs.getString("status")), rs.getLong("occurrence_count"),
                rs.getTimestamp("first_seen").toInstant(), rs.getTimestamp("last_seen").toInstant(),
                includeSamples ? parse(rs, "first_sample") : null,
                includeSamples ? parse(rs, "last_sample") : null);
    }

    private SanitizedLogEvent parse(ResultSet rs, String column) throws SQLException {
        String sample;
        try (Reader reader = rs.getCharacterStream(column)) {
            if (reader == null) return null;
            StringBuilder bounded = new StringBuilder();
            char[] buffer = new char[8192];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                if (bounded.length() + read > 1_048_576) return null;
                bounded.append(buffer, 0, read);
            }
            sample = bounded.toString();
        } catch (IOException invalidSample) {
            return null;
        }
        if (sample.isBlank()) return null;
        try {
            SanitizedLogEvent parsed = mapper.readValue(sample, SanitizedLogEvent.class);
            return parsed.origin() == null || parsed.severity() == null ? null : parsed;
        } catch (Exception invalid) {
            return null;
        }
    }
}
