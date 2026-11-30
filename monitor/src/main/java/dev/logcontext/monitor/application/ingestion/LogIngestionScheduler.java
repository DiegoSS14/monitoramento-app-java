package dev.logcontext.monitor.application.ingestion;

import dev.logcontext.monitor.adapter.parser.java.JavaLogEventParser;
import dev.logcontext.monitor.core.model.*;
import dev.logcontext.monitor.core.port.IngestionUnitOfWork;
import dev.logcontext.monitor.core.port.IncidentRetention;
import dev.logcontext.monitor.core.port.LogEventParser;
import dev.logcontext.monitor.core.port.LogSourceReader;
import dev.logcontext.monitor.core.port.MonitoredApplicationRepository;
import dev.logcontext.monitor.integration.application.IntegrationProperties;
import dev.logcontext.monitor.integration.application.IntegrationUseCases;
import dev.logcontext.monitor.integration.application.StarterInfoClient;
import dev.logcontext.protocol.EventBatchResponse;
import dev.logcontext.protocol.InfoResponse;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/** Single-owner, bounded reconciliation loop for FILES and opt-in STARTER sources. */
@Component
public final class LogIngestionScheduler implements IngestionLifecycle, AutoCloseable {
    private final MonitoredApplicationRepository files;
    private final IntegrationProperties integrationProperties;
    private final IntegrationUseCases integrationUseCases;
    private final LogSourceReader reader;
    private final IngestionUnitOfWork unitOfWork;
    private final IncidentRetention retention;
    private final IngestionCoordinator coordinator;
    private final StarterInfoClient starterClient;
    private final Clock clock;
    private final IngestionProperties properties;
    private final AtomicBoolean paused = new AtomicBoolean(true);
    private final Map<FileSessionKey, FileSession> sessions = new LinkedHashMap<>();
    private final ArrayBlockingQueue<PendingFileEvent> pendingEvents = new ArrayBlockingQueue<>(100);
    private int roundRobin;

    public LogIngestionScheduler(MonitoredApplicationRepository files,
                                 IntegrationProperties integrationProperties, LogSourceReader reader,
                                 IngestionUnitOfWork unitOfWork, IncidentRetention retention, IngestionCoordinator coordinator,
                                 StarterInfoClient starterClient, IntegrationUseCases integrationUseCases, Clock clock,
                                 IngestionProperties properties) {
        this.files = files; this.integrationProperties = integrationProperties;
        this.reader = reader; this.unitOfWork = unitOfWork; this.retention = retention;
        this.coordinator = coordinator; this.starterClient = starterClient;
        this.integrationUseCases = integrationUseCases; this.clock = clock;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "${monitor.ingestion.poll-interval-ms:1000}")
    public synchronized void poll() {
        if (paused.get()) return;
        if (!unitOfWork.available()) return;
        PendingFileEvent queued;
        while ((queued = pendingEvents.peek()) != null) {
            try {
                IngestionResult result = coordinator.consumeFile(queued.applicationId(), queued.event());
                pendingEvents.remove(queued);
                acknowledge(queued, result);
            } catch (RuntimeException unavailable) { return; }
        }
        if (paused.get()) reconcileOverflowSessions();
        if (paused.get()) return;
        reconcileOverflowSessions();
        List<MonitoredApplication> enabled = files.findAll().stream().filter(MonitoredApplication::enabled).toList();
        List<LogSource> sources = enabled.stream().flatMap(app -> app.sources().stream()).filter(LogSource::configured).toList();
        int fileCount = 0;
        Set<FileSessionKey> seen = new HashSet<>();
        for (LogSource source : rotate(sources)) {
            if (fileCount >= properties.getMaxActiveFiles()) break;
            MonitoredApplication app = enabled.stream().filter(candidate -> candidate.id().equals(source.applicationId())).findFirst().orElse(null);
            if (app == null) continue;
            try {
                for (LogSourceReader.DiscoveredFile file : reader.discover(source)) {
                    if (fileCount >= properties.getMaxActiveFiles()) break;
                    fileCount++;
                    seen.add(new FileSessionKey(source.id(), file.opaqueIdentity()));
                    pollFile(app, source, file);
                }
            } catch (IOException | RuntimeException ignored) {
                // State is retried on next reconciliation. No provider message or host path is logged.
            }
            if (paused.get()) return;
        }
        sessions.entrySet().stream().filter(entry -> !seen.contains(entry.getKey()) && !entry.getValue().pendingFull)
                .map(Map.Entry::getKey).toList().forEach(this::closeSession);
        pollStarter();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() { paused.set(false); }

    @EventListener(ContextClosedEvent.class)
    public void stop() { close(); }

    @Scheduled(cron = "${monitor.ingestion.retention-cron:0 15 3 * * *}")
    public void pruneRetainedIncidents() {
        if (!unitOfWork.available()) return;
        retention.prune(clock.instant(), properties.getRetentionDays(), properties.getRetentionIncidents(), 500);
    }

    private void pollFile(MonitoredApplication app, LogSource source, LogSourceReader.DiscoveredFile file) throws IOException {
        FileKey key = new FileKey(source.id(), source.revision(), file.opaqueIdentity());
        FileSessionKey sessionKey = new FileSessionKey(source.id(), file.opaqueIdentity());
        FileSession session = sessions.get(sessionKey);
        if (session == null || !session.key.equals(key)) {
            closeSession(sessionKey);
            session = openSession(app, source, file, key);
            if (session == null) return;
            sessions.put(sessionKey, session);
        }
        if (session.pendingFull) {
            SourceCheckpoint stored = unitOfWork.latestCheckpoint(source.id(), source.revision(), file.opaqueIdentity());
            if (stored != null) session.lastCommittedOffset = Math.max(session.lastCommittedOffset, stored.byteOffset());
            rollbackSessionRead(session);
            session.pendingFull = false;
        }
        long size = session.file.size();
        if (size < session.decoder.physicalOffset()) {
            closeSession(sessionKey);
            long newGeneration = session.generation + 1;
            session = openSession(app, source, file, new FileKey(source.id(), source.revision(), file.opaqueIdentity()), newGeneration);
            if (session == null) return;
            sessions.put(sessionKey, session);
        }
        SourceCheckpoint committed = unitOfWork.checkpoint(source.id(), source.revision(), file.opaqueIdentity(), session.generation);
        if (session.pendingFull && committed != null) {
            session.lastCommittedOffset = Math.max(session.lastCommittedOffset, committed.byteOffset());
            rollbackSessionRead(session);
        }
        if (!session.key.identity().equals(file.opaqueIdentity())) {
            closeSession(sessionKey);
            return;
        }
        byte[] buffer = new byte[properties.getMaxChunkBytes()];
        int read = session.file.read(buffer, 0, properties.getMaxChunkBytes());
        for (LogLine line : read <= 0 ? List.<LogLine>of() : session.decoder.feed(buffer, read)) {
            List<ParsedLogEvent> completed = session.parser.feed(line, session.context);
            for (ParsedLogEvent event : completed) {
                commitFileEvent(app, session, event);
                session.eventStartOffset = event.position().endOffset();
                if (paused.get()) break;
            }
            if (paused.get()) break;
            if (!session.parser.hasPendingEvent() && !session.decoder.hasPartialLine()) {
                SourceCheckpoint advanced = unitOfWork.advance(new SourceCheckpoint(source.id(), source.revision(), session.key.identity(),
                        session.generation, line.endOffset()));
                if (advanced != null) session.lastCommittedOffset = Math.max(session.lastCommittedOffset, advanced.byteOffset());
            }
        }
        for (ParsedLogEvent event : session.parser.flush(clock.instant(), Duration.ofMillis(properties.getIdleFlushMs()), 1)) {
            commitFileEvent(app, session, event);
            session.eventStartOffset = event.position().endOffset();
        }
    }

    private FileSession openSession(MonitoredApplication app, LogSource source,
                                    LogSourceReader.DiscoveredFile discovered, FileKey key) throws IOException {
        long generation = unitOfWork.ensureGeneration(source.id(), source.revision(), discovered.opaqueIdentity());
        return openSession(app, source, discovered, key, generation);
    }

    private FileSession openSession(MonitoredApplication app, LogSource source,
                                    LogSourceReader.DiscoveredFile discovered, FileKey key, long generation) throws IOException {
        LogSourceReader.OpenFile handle = reader.open(source, discovered);
        long position = 0;
        SourceCheckpoint cp = unitOfWork.checkpoint(source.id(), source.revision(), discovered.opaqueIdentity(), generation);
        if (cp != null) position = cp.byteOffset();
        else if (source.initialPosition() == InitialPosition.END) {
            position = handle.size(); handle.position(position);
        }
        SourceLineDecoder decoder = new SourceLineDecoder(position, properties.getMaxLineBytes());
        if (cp == null && source.initialPosition() == InitialPosition.END && position > 0) {
            // Read bounded suffix to determine whether EOF had a partial line, then discard its continuation.
            handle.position(position - 1);
            byte[] suffix = new byte[1];
            int read = handle.read(suffix, 0, 1);
            boolean endsNewline = read > 0 && suffix[0] == '\n';
            if (!endsNewline) decoder.discardInitialPartial(position);
            handle.position(position);
        }
        LogEventParser parser = new JavaLogEventParser(
                properties.getMaxEventLines(), properties.getMaxEventBytes());
        LogEventParser.ParserContext context = new LogEventParser.ParserContext(app.id(), source.id(), source.revision(),
                discovered.opaqueIdentity(), generation, app.basePackage());
        return new FileSession(key, handle, decoder, parser, context, generation, position);
    }

    private void commitFileEvent(MonitoredApplication app, FileSession session, ParsedLogEvent event) {
        PendingFileEvent pending = new PendingFileEvent(app.id(), event, session.key.sourceId(), session.key.identity(), session.generation);
        if (!pendingEvents.offer(pending)) {
            paused.set(true);
            session.pendingFull = true;
            return;
        }
        try {
            IngestionResult result = coordinator.consumeFile(app.id(), event);
            pendingEvents.remove(pending);
            acknowledge(pending, result);
        } catch (RuntimeException unavailable) {
            // Keep bounded item for retry. Rewind to the last committed byte boundary on next poll.
            paused.set(true);
            rollbackSessionRead(session);
        }
    }

    private void rollbackSessionRead(FileSession session) {
        session.parser.reset();
        session.decoder = new SourceLineDecoder(session.lastCommittedOffset, properties.getMaxLineBytes());
        session.eventStartOffset = session.lastCommittedOffset;
        session.pendingFull = false;
        try { session.file.position(session.lastCommittedOffset); } catch (IOException ignored) { }
    }

    private void acknowledge(PendingFileEvent pending, IngestionResult result) {
        FileSession session = sessions.get(new FileSessionKey(pending.sourceId(), pending.fileIdentity()));
        if (result.checkpoint() != null && session != null && session.generation == pending.generation())
            session.lastCommittedOffset = Math.max(session.lastCommittedOffset, result.checkpoint().byteOffset());
        if (pendingEvents.isEmpty()) paused.set(false);
    }

    private void pollStarter() {
        if (integrationProperties.getToken() == null || integrationProperties.getToken().isBlank()) return;
        for (var application : integrationUseCases.listApplications()) {
            if (!application.enabled()) continue;
            for (var instance : application.instances()) {
                if (!instance.connected()) continue;
                try {
                    integrationUseCases.ingestionTarget(application.id(), instance.instanceId());
                    InfoResponse info = starterClient.info(instance.advertisedBaseUrl());
                    StarterCheckpoint cp = unitOfWork.starterCheckpoint(application.id(), instance.instanceId());
                    if (!info.applicationId().equals(application.id()) || !info.instanceId().equals(instance.instanceId())) continue;
                    EventBatchResponse batch = starterClient.events(instance.advertisedBaseUrl(), instance.instanceId(), cp.sequence(), properties.getStarterBatchSize());
                    StarterInfoClient.validateBatch(application.id(), instance.instanceId(), cp.sequence(), properties.getStarterBatchSize(), batch);
                    coordinator.consumeStarterBatch(application.id(), instance.instanceId(), batch);
                } catch (RuntimeException ignored) {
                    // Retry this instance next poll; never serialize payloads or provider exceptions.
                }
            }
        }
    }

    private void reconcileOverflowSessions() {
        for (var entry : sessions.entrySet()) {
            FileSession session = entry.getValue();
            if (!session.pendingFull) continue;
            if (!unitOfWork.available()) return;
            SourceCheckpoint checkpoint = unitOfWork.latestCheckpoint(session.key.sourceId(), session.key.revision(), session.key.identity());
            if (checkpoint != null) session.lastCommittedOffset = Math.max(session.lastCommittedOffset, checkpoint.byteOffset());
            rollbackSessionRead(session);
        }
        if (pendingEvents.isEmpty()) paused.set(false);
    }

    private List<LogSource> rotate(List<LogSource> sourceList) {
        if (sourceList.isEmpty()) return sourceList;
        int offset = Math.floorMod(roundRobin++, sourceList.size());
        List<LogSource> result = new ArrayList<>(sourceList.size());
        result.addAll(sourceList.subList(offset, sourceList.size())); result.addAll(sourceList.subList(0, offset));
        return result;
    }

    private void closeSession(FileSessionKey sessionKey) {
        FileSession previous = sessions.remove(sessionKey);
        if (previous != null) {
            previous.parser.reset();
            try { previous.file.close(); } catch (IOException ignored) { }
        }
    }

    @Override public synchronized void applicationEnabledChanged(UUID applicationId, boolean enabled) {
        if (!enabled) {
            List<FileSessionKey> affected = sessions.entrySet().stream().filter(entry -> entry.getValue().context.applicationId().equals(applicationId))
                    .map(Map.Entry::getKey).toList(); affected.forEach(this::closeSession);
        }
    }

    @Override public synchronized void close() {
        sessions.keySet().stream().toList().forEach(this::closeSession);
        paused.set(true);
    }

    private record FileKey(UUID sourceId, long revision, String identity) { }
    private record FileSessionKey(UUID sourceId, String identity) { }
    private record PendingFileEvent(UUID applicationId, ParsedLogEvent event, UUID sourceId, String fileIdentity, long generation) { }
    private static final class FileSession {
        final FileKey key; final LogSourceReader.OpenFile file; SourceLineDecoder decoder;
        final LogEventParser parser; final LogEventParser.ParserContext context; final long generation;
        long lastCommittedOffset;
        long eventStartOffset;
        boolean pendingFull;
        FileSession(FileKey key, LogSourceReader.OpenFile file, SourceLineDecoder decoder, LogEventParser parser,
                    LogEventParser.ParserContext context, long generation, long initialOffset) {
            this.key=key; this.file=file; this.decoder=decoder; this.parser=parser; this.context=context; this.generation=generation;
            this.eventStartOffset = initialOffset;
            this.lastCommittedOffset = initialOffset;
        }
    }
}
