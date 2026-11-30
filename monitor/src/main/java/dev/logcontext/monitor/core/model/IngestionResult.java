package dev.logcontext.monitor.core.model;

import java.util.UUID;

public record IngestionResult(Outcome outcome, UUID incidentId, SourceCheckpoint checkpoint,
                              StarterCheckpoint starterCheckpoint) {
    public IngestionResult(Outcome outcome, UUID incidentId, SourceCheckpoint checkpoint) {
        this(outcome, incidentId, checkpoint, null);
    }
    public enum Outcome { CREATED, RECURRENT, REPLAY, IGNORED }
}
