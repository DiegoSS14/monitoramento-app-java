package dev.logcontext.monitor.core.port;

import dev.logcontext.monitor.core.model.LogLine;
import dev.logcontext.monitor.core.model.ParsedLogEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** One parser instance per source/file generation. It assembles events from complete lines only. */
public interface LogEventParser {
    List<ParsedLogEvent> feed(LogLine line, ParserContext context);
    List<ParsedLogEvent> flush(Instant now, Duration idle, int maxEvents);
    boolean hasPendingEvent();
    long idleFlushCount();
    void reset();
    record ParserContext(java.util.UUID applicationId, java.util.UUID sourceId, long sourceRevision,
                         String fileIdentity, long generation, String basePackage) { }
}
