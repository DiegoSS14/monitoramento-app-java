package dev.logcontext.monitor.application.ingestion;

import java.util.UUID;

/** Lifecycle hook used by target configuration to stop or resume an intake safely. */
public interface IngestionLifecycle {
    IngestionLifecycle NOOP = new IngestionLifecycle() { };
    default void applicationEnabledChanged(UUID applicationId, boolean enabled) { }
}
