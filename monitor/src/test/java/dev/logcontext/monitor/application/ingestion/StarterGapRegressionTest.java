package dev.logcontext.monitor.application.ingestion;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.logcontext.monitor.adapter.out.persistence.IncidentIngestionPersistenceAdapter;
import dev.logcontext.monitor.core.model.*;
import dev.logcontext.monitor.core.port.FingerprintStrategy;
import dev.logcontext.monitor.core.port.IngestionUnitOfWork;
import dev.logcontext.protocol.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StarterGapRegressionTest {
    private final UUID app = UUID.randomUUID(), instance = UUID.randomUUID();
    private final Clock clock = Clock.systemUTC();

    @Test void internalGapAdvancesOnlyMissingIntervalMarksFollowingEventsAndReplayDoesNotRecount() {
        var data = new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        Flyway.configure().dataSource(data).locations("classpath:db/migration").load().migrate();
        var jdbc = new JdbcTemplate(data);
        jdbc.update("INSERT INTO integrated_application(id,application_key,name,base_package,parser_id,enabled,created_at,updated_at,version) VALUES (?,?,?,?,?,?,?,?,?)",
                app, "fixture", "fixture", "org.example", "java-spring", true, Instant.EPOCH, Instant.EPOCH, 0);
        var work = new IncidentIngestionPersistenceAdapter(jdbc, new ObjectMapper(), clock);
        var coordinator = coordinator(work);
        coordinator.consumeStarterBatch(app, instance, batch(List.of(event(1), event(3), event(4)), 4, true));
        assertEquals(4, work.starterCheckpoint(app, instance).sequence());
        assertEquals(3, jdbc.queryForObject("SELECT occurrence_count FROM incident", Integer.class));
        List<String> samples = jdbc.queryForList("SELECT sanitized_sample FROM incident_occurrence ORDER BY sequence", String.class);
        assertFalse(samples.getFirst().contains("SOURCE_GAP"));
        assertTrue(samples.get(1).contains("SOURCE_GAP"));
        assertTrue(samples.get(2).contains("SOURCE_GAP"));
        // A stale page is rejected before writes; a fresh empty page preserves the committed watermark.
        assertThrows(IllegalArgumentException.class, () -> coordinator.consumeStarterBatch(app, instance,
                batch(List.of(event(1), event(3), event(4)), 4, true)));
        coordinator.consumeStarterBatch(app, instance, new EventBatchResponse(1, app, instance, List.of(), 1, 4, 4, false));
        assertEquals(3, jdbc.queryForObject("SELECT occurrence_count FROM incident", Integer.class));
    }

    @Test void validatesWholeBatchBeforeAnyWriteIncludingGapWatermark() {
        List<EventBatchResponse> invalid = List.of(
                batch(List.of(event(3), event(4)), 5, true),
                batch(List.of(event(1), event(3)), 3, false),
                batch(List.of(event(1), event(1)), 1, true),
                batch(List.of(event(3), event(1)), 1, true),
                batch(List.of(event(1), event(UUID.randomUUID(), instance, 2)), 2, false),
                batch(List.of(event(1), event(app, UUID.randomUUID(), 2)), 2, false),
                batch(List.of(), 3, true),
                new EventBatchResponse(1, app, instance, List.of(event(1)), 1, 0, 1, false),
                new EventBatchResponse(1, app, instance, List.of(event(1)), 0, 1, 1, false),
                batch(List.of(event(1), new EventSnapshot(1, app, instance, 2, Instant.EPOCH, Severity.WARN,
                        "[SUPPRESSED:LOGGER]", "[SUPPRESSED:MESSAGE]", List.of(), Set.of(), "unsupported-policy")), 2, false),
                new EventBatchResponse(1, UUID.randomUUID(), instance, List.of(event(1)), 1, 1, 1, false));
        for (var batch : invalid) {
            var work = mock(IngestionUnitOfWork.class);
            when(work.starterCheckpoint(app, instance)).thenReturn(new StarterCheckpoint(app, instance, 0));
            assertThrows(IllegalArgumentException.class, () -> coordinator(work).consumeStarterBatch(app, instance, batch));
            verify(work, never()).advanceStarter(any());
            verify(work, never()).commitStarter(any(), any(), any(), any(), any(), anyBoolean());
        }
    }

    @Test void initialGapIsBoundedByFirstReturnedSequenceAndEmptyGapDoesNotAdvance() {
        var work = mock(IngestionUnitOfWork.class);
        when(work.starterCheckpoint(app, instance)).thenReturn(new StarterCheckpoint(app, instance, 0));
        coordinator(work).consumeStarterBatch(app, instance, batch(List.of(event(3)), 3, true));
        var order = inOrder(work);
        order.verify(work).starterCheckpoint(app, instance);
        order.verify(work).advanceStarter(new StarterCheckpoint(app, instance, 2));
        order.verify(work).commitStarter(eq(app), any(), argThat(safe -> safe.flags().contains("SOURCE_GAP")),
                eq(new StarterEventPosition(app, instance, 3)), eq(new StarterCheckpoint(app, instance, 3)), eq(true));
        clearInvocations(work);
        coordinator(work).consumeStarterBatch(app, instance, batch(List.of(), 0, true));
        verify(work, never()).advanceStarter(any());
        verify(work, never()).commitStarter(any(), any(), any(), any(), any(), anyBoolean());
    }

    private IngestionCoordinator coordinator(IngestionUnitOfWork work) {
        FingerprintStrategy strategy = new FingerprintStrategy() {
            @Override public int version() { return 1; }

            @Override public Fingerprint fingerprint(UUID applicationId, ParsedLogEvent event) {
                return new Fingerprint(version(), "a".repeat(64), true);
            }
        };
        return new IngestionCoordinator(strategy,
                new ConservativeSanitizer(), work, new StarterEventMapper(clock));
    }

    private EventBatchResponse batch(List<EventSnapshot> events, long next, boolean gap) {
        return new EventBatchResponse(1, app, instance, events, 1, 10, next, gap);
    }

    private EventSnapshot event(long sequence) { return event(app, instance, sequence); }

    private EventSnapshot event(UUID applicationId, UUID instanceId, long sequence) {
        return new EventSnapshot(1, applicationId, instanceId, sequence, Instant.EPOCH, Severity.WARN,
                "[SUPPRESSED:LOGGER]", "[SUPPRESSED:MESSAGE]", List.of(), Set.of(), ProtocolV1.CONSERVATIVE_POLICY);
    }
}
