package dev.logcontext.monitor.core.port;

import dev.logcontext.monitor.core.model.ParsedLogEvent;
import dev.logcontext.monitor.core.model.SanitizedLogEvent;

public interface SensitiveDataSanitizer {
    SanitizedLogEvent sanitize(ParsedLogEvent event);
}
