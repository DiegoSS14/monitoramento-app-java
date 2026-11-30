package dev.logcontext.monitor.application.ingestion;

import dev.logcontext.monitor.core.model.*;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class ConservativeSanitizerTest {
    @Test void redactsFreeTextAndPreservesValidatedStructure() {
        UUID source = UUID.randomUUID();
        String secret = "token=synthetic-token-abc email@example.invalid 123.456.789-00";
        ParsedLogEvent parsed = new ParsedLogEvent(EventOrigin.FILES,
                new SourcePosition(source, 1, "opaque-file-id", 0, 0, 128), LogSeverity.ERROR,
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:01Z"),
                secret, secret, secret, secret,
                List.of(new ExceptionCause("org.example.SafeException", List.of(
                        new StackFrame("org.example.Service", "run", 123, false, false)), List.of(), false)),
                new StackFrame("org.example.Service", "run", 123, false, false), Set.of("UNKNOWN_STRUCTURE"));
        SanitizedLogEvent safe = new ConservativeSanitizer().sanitize(parsed);
        assertEquals("org.example.SafeException", safe.rootExceptionClass());
        assertEquals("org.example.Service", safe.applicationFrameClass());
        assertEquals("run", safe.applicationFrameMethod());
        assertEquals(ConservativeSanitizer.POLICY_VERSION, safe.policyVersion());
        assertFalse(safe.message().contains("synthetic-token-abc"));
        assertFalse(safe.message().contains("email@example.invalid"));
        assertFalse(safe.message().contains("123.456.789-00"));
        assertTrue(safe.message().contains("[REDACTED:TOKEN]"));
        assertNotNull(safe.logger());
        assertNotNull(safe.stackTraceText());
        assertFalse(safe.toString().contains("123.456.789-00"));
    }

    @Test void starterEventRetainsReplayIdentityAndAlreadySanitizedText() {
        UUID app = UUID.randomUUID(), instance = UUID.randomUUID();
        ParsedLogEvent parsed = new ParsedLogEvent(EventOrigin.STARTER, null, LogSeverity.ERROR,
                Instant.EPOCH, Instant.EPOCH, "free text", "raw trace", "free logger", "thread",
                List.of(new ExceptionCause("org.example.Error", List.of(), List.of(), false)), null,
                Set.of(), new StarterEventPosition(app, instance, 17));
        SanitizedLogEvent safe = new ConservativeSanitizer().sanitize(parsed);
        assertEquals(new StarterEventPosition(app, instance, 17), safe.starterPosition());
        assertNull(safe.position());
        assertTrue(safe.toString().contains("free text"));
        assertFalse(safe.toString().contains("raw trace"));
    }
}
