package dev.logcontext.monitor.core.port;

import dev.logcontext.monitor.core.model.Fingerprint;
import dev.logcontext.monitor.core.model.ParsedLogEvent;
import java.util.UUID;

public interface FingerprintStrategy {
    int version();
    Fingerprint fingerprint(UUID applicationId, ParsedLogEvent event);
}
