package dev.logcontext.monitor.application.ingestion;

import dev.logcontext.monitor.core.model.*;
import dev.logcontext.monitor.core.port.FingerprintStrategy;
import dev.logcontext.monitor.core.port.IngestionUnitOfWork;
import dev.logcontext.monitor.core.port.SensitiveDataSanitizer;
import dev.logcontext.protocol.EventBatchResponse;
import dev.logcontext.protocol.ProtocolV1;
import dev.logcontext.monitor.integration.application.StarterInfoClient;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.Set;
import java.util.List;
import java.util.ArrayList;

/** Coordinates only already complete events. Source offsets/cursors are acknowledged by commit result. */
@Service
public final class IngestionCoordinator {
    private final FingerprintStrategy fingerprint;
    private final SensitiveDataSanitizer sanitizer;
    private final IngestionUnitOfWork unitOfWork;
    private final StarterEventMapper starterMapper;

    public IngestionCoordinator(FingerprintStrategy fingerprint, SensitiveDataSanitizer sanitizer,
                                IngestionUnitOfWork unitOfWork, StarterEventMapper starterMapper) {
        this.fingerprint = fingerprint; this.sanitizer = sanitizer; this.unitOfWork = unitOfWork; this.starterMapper = starterMapper;
    }

    public IngestionResult consumeFile(UUID applicationId, ParsedLogEvent event) {
        if (event.origin() != EventOrigin.FILES || event.position() == null) throw new IllegalArgumentException("Invalid file event");
        SourceCheckpoint checkpoint = SourceCheckpoint.after(event.position());
            if (!createsIncident(event)) return new IngestionResult(IngestionResult.Outcome.IGNORED, null,
                    unitOfWork.advance(checkpoint(event.position())));
        Fingerprint structural = fingerprint.fingerprint(applicationId, event);
        SanitizedLogEvent safe = sanitizer.sanitize(event);
        if (safe.flags().contains("SANITIZATION_FAILED"))
            safe = safeWithoutFreeText(safe);
        return unitOfWork.commit(applicationId, structural, safe, EventReplayKeys.files(event.position()), checkpoint);
    }

    public IngestionResult consumeStarterBatch(UUID applicationId, UUID instanceId, EventBatchResponse batch) {
        StarterCheckpoint persisted = unitOfWork.starterCheckpoint(applicationId, instanceId);
        long cursor = persisted.sequence();
        StarterInfoClient.validateBatch(applicationId, instanceId, cursor, ProtocolV1.MAX_BATCH_SIZE, batch);
        List<PreparedStarterEvent> prepared = new ArrayList<>(batch.events().size());
        long previous = cursor;
        boolean skippedGap = false;
        for (var protocolEvent : batch.events()) {
            skippedGap |= protocolEvent.sequence() - previous > 1;
            ParsedLogEvent parsed = starterMapper.map(protocolEvent, skippedGap);
            SanitizedLogEvent safe = sanitizer.sanitize(parsed);
            if (safe.flags().contains("SANITIZATION_FAILED"))
                safe = safeWithoutFreeText(safe);
            Fingerprint structural = fingerprint.fingerprint(applicationId, parsed);
            prepared.add(new PreparedStarterEvent(parsed, safe, structural));
            previous = protocolEvent.sequence();
        }
        IngestionResult last = lastIgnored();
        for (PreparedStarterEvent event : prepared) {
            long sequence = event.parsed().starterPosition().sequence();
            if (sequence - cursor > 1) {
                // Only acknowledge the missing interval immediately before a validated available event.
                unitOfWork.advanceStarter(new StarterCheckpoint(applicationId, instanceId, sequence - 1));
            }
            StarterCheckpoint next = new StarterCheckpoint(applicationId, instanceId, sequence);
            last = unitOfWork.commitStarter(applicationId, event.fingerprint(), event.safe(), event.parsed().starterPosition(), next,
                    createsIncident(event.parsed()));
            cursor = sequence;
        }
        return last;
    }

    private record PreparedStarterEvent(ParsedLogEvent parsed, SanitizedLogEvent safe, Fingerprint fingerprint) { }

    private IngestionResult lastIgnored() { return new IngestionResult(IngestionResult.Outcome.IGNORED, null, null); }

    private boolean createsIncident(ParsedLogEvent event) {
        return event.severity() == LogSeverity.WARN || event.severity() == LogSeverity.ERROR
                || event.severity() == LogSeverity.FATAL
                || (event.severity() == LogSeverity.UNKNOWN && event.rootCause() != null);
    }

    private SourceCheckpoint checkpoint(SourcePosition position) {
        return SourceCheckpoint.after(position);
    }

    private SanitizedLogEvent safeWithoutFreeText(SanitizedLogEvent event) {
        return new SanitizedLogEvent(event.origin(), event.position(), LogSeverity.UNKNOWN, null, event.ingestionTime(),
                null, List.of(), null, null, event.flags(), event.policyId(), event.policyVersion(),
                Set.of("ALL_FIELDS_SUPPRESSED", "SANITIZATION_FAILED"), event.starterPosition());
    }

}
