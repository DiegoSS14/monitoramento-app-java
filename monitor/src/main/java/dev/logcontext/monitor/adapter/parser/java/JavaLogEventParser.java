package dev.logcontext.monitor.adapter.parser.java;

import dev.logcontext.monitor.core.model.ApplicationValidation;
import dev.logcontext.monitor.core.model.EventOrigin;
import dev.logcontext.monitor.core.model.ExceptionCause;
import dev.logcontext.monitor.core.model.LogLine;
import dev.logcontext.monitor.core.model.LogSeverity;
import dev.logcontext.monitor.core.model.ParsedLogEvent;
import dev.logcontext.monitor.core.model.SourcePosition;
import dev.logcontext.monitor.core.model.StackFrame;
import dev.logcontext.monitor.core.port.LogEventParser;
import dev.logcontext.monitor.core.port.LogEventParser.ParserContext;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.lang.model.SourceVersion;

/** Bounded, per-file assembler for Spring-style Java log events. */
public final class JavaLogEventParser implements LogEventParser {
    private static final int MAX_CAUSES = 32;
    private static final int MAX_FRAMES = 256;
    private static final int MAX_EVENT_LINES = 1_000;
    private static final int MAX_EVENT_BYTES = 256 * 1024;
    private static final String TRUNCATION_MARKER = "[TRUNCATED]";
    private static final int TRUNCATION_RESERVE = TRUNCATION_MARKER.length() + 1;
    private static final Pattern TIMESTAMP_HEADER = Pattern.compile(
            "^(?<timestamp>\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d{1,9})?(?:Z|[+-]\\d{2}:?\\d{2})?)\\s+(?<severity>[A-Za-z]+)\\b\\s*(?<body>.*)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern SEVERITY_HEADER = Pattern.compile(
            "^(?<severity>TRACE|DEBUG|INFO|WARN|ERROR|FATAL)\\b\\s+(?<body>.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern UNKNOWN_SEVERITY_HEADER = Pattern.compile(
            "^(?<severity>[A-Za-z]+)\\b\\s+(?<body>.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern INVALID_HEADER_PREFIX = Pattern.compile(
            "^(?:\\d{4}-\\d{2}-\\d{2}\\b|TRACE\\b.*(?:---|\\s[:|])|DEBUG\\b.*(?:---|\\s[:|])|INFO\\b.*(?:---|\\s[:|])|WARN\\b.*(?:---|\\s[:|])|ERROR\\b.*(?:---|\\s[:|])|FATAL\\b.*(?:---|\\s[:|]))",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DATE_PREFIX = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}\\b.*$");
    private static final Pattern CAUSE_IN_TEXT = Pattern.compile(
            "(?<class>[\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}.$]*(?:Exception|Error|Throwable))(?::|\\b)");
    private static final Pattern THREAD = Pattern.compile("^\\[(?<thread>[^\\]]{0,512})\\]\\s*(?<body>.*)$");
    private static final Pattern LOGGER_MESSAGE = Pattern.compile("^(?<logger>[^\\s:]{1,512})\\s*:\\s?(?<message>.*)$");
    private static final Pattern SPRING_BODY = Pattern.compile("^\\d+\\s+---\\s+\\[(?<thread>[^\\]]{0,512})\\]\\s*(?<body>.*)$");
    private static final Pattern FRAME = Pattern.compile(
            "^\\s*at\\s+(?:(?:[\\w.$-]+)/)?(?<class>[\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}.$]+)\\.(?<method><(?:init|clinit)>|[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}$]*)\\((?<source>[^()]*)\\)\\s*$");
    private static final Pattern EXCEPTION = Pattern.compile(
            "^(?<class>[\\p{javaJavaIdentifierStart}\\p{javaJavaIdentifierPart}.$]+)(?::.*)?$");
    private static final Pattern MORE = Pattern.compile("^\\s*\\.\\.\\.\\s+(?<count>\\d+)\\s+more\\s*$");
    private static final Pattern SUPPRESSED = Pattern.compile("^(?<indent>\\s*)Suppressed:\\s*(?<exception>.+)$");
    private static final Pattern CAUSED_BY = Pattern.compile("^(?<indent>\\s*)Caused by:\\s*(?<exception>.+)$");

    private ParserContext context;
    private EventBuilder current;
    private long idleFlushCount;
    private final int maxEventLines;
    private final int maxEventBytes;

    public JavaLogEventParser() { this(MAX_EVENT_LINES, MAX_EVENT_BYTES); }
    public JavaLogEventParser(int maxEventLines, int maxEventBytes) {
        if (maxEventLines < 1 || maxEventLines > MAX_EVENT_LINES || maxEventBytes < 1024 || maxEventBytes > MAX_EVENT_BYTES)
            throw new IllegalArgumentException("Invalid parser bounds");
        this.maxEventLines = maxEventLines; this.maxEventBytes = maxEventBytes;
    }

    @Override
    public List<ParsedLogEvent> feed(LogLine line, ParserContext parserContext) {
        if (line == null || parserContext == null) throw new IllegalArgumentException("Invalid parser input");
        validateContext(parserContext);
        if (context == null) context = parserContext;
        else if (!context.equals(parserContext)) throw new IllegalArgumentException("Parser context changed without reset");

        if (current != null && line.startOffset() < current.endOffset) {
            throw new IllegalArgumentException("Log line offsets are not increasing");
        }

        String text = boundedPrefix(line.text(), maxEventBytes);
        Header header = parseHeader(text);
        if (header == null && isInvalidHeader(text)) {
            header = new Header(LogSeverity.UNKNOWN, null, null, null, text, true);
        } else if (header != null && (line.truncated()
                || utf8LengthCapped(line.text(), maxEventBytes + 1) > maxEventBytes)) {
            header = new Header(LogSeverity.UNKNOWN, null, null, null, "[TRUNCATED]", true);
        }

        List<ParsedLogEvent> emitted = new ArrayList<>(1);
        if (header != null) {
            if (current != null) emitted.add(current.finish(false));
            current = new EventBuilder(line, header);
        } else if (current == null) {
            current = new EventBuilder(line, new Header(LogSeverity.UNKNOWN, null, null, null, text, true));
        } else {
            current.acceptContinuation(line, text);
        }
        if (line.invalidUtf8()) current.flags.add("INVALID_UTF8");
        if (line.truncated()) current.markTruncated();
        if (utf8LengthCapped(line.text(), maxEventBytes + 1) > maxEventBytes) current.markTruncated();
        return List.copyOf(emitted);
    }

    @Override
    public List<ParsedLogEvent> flush(Instant now, Duration idle, int maxEvents) {
        if (now == null || idle == null || idle.isNegative() || maxEvents < 0) {
            throw new IllegalArgumentException("Invalid flush arguments");
        }
        if (maxEvents == 0 || current == null || Duration.between(current.lastActivity, now).compareTo(idle) < 0) {
            return List.of();
        }
        ParsedLogEvent event = current.finish(true);
        idleFlushCount++;
        current = null;
        return List.of(event);
    }

    @Override public boolean hasPendingEvent() { return current != null; }
    @Override public long idleFlushCount() { return idleFlushCount; }

    @Override
    public void reset() {
        current = null;
        context = null;
        idleFlushCount = 0;
    }

    private static void validateContext(ParserContext value) {
        UUID applicationId = value.applicationId();
        UUID sourceId = value.sourceId();
        String fileIdentity = value.fileIdentity();
        if (applicationId == null || sourceId == null || value.sourceRevision() < 1 || value.generation() < 0
                || fileIdentity == null || fileIdentity.isBlank() || fileIdentity.length() > 256
                || !validPackage(value.basePackage())) {
            throw new IllegalArgumentException("Invalid parser context");
        }
    }

    private static Header parseHeader(String text) {
        Matcher matcher = TIMESTAMP_HEADER.matcher(text);
        if (matcher.matches()) {
            Instant timestamp = parseTimestamp(matcher.group("timestamp"));
            if (timestamp == null) return null;
            LogSeverity severity = severity(matcher.group("severity"));
            HeaderFields fields = headerFields(matcher.group("body"));
            if (severity == LogSeverity.UNKNOWN && !hasRecognizedStructure(matcher.group("body"), fields)) return null;
            return new Header(severity, timestamp, fields.logger, fields.thread, fields.message, false);
        }
        matcher = SEVERITY_HEADER.matcher(text);
        if (matcher.matches()) {
            HeaderFields fields = headerFields(matcher.group("body"));
            return new Header(severity(matcher.group("severity")), null, fields.logger, fields.thread,
                    fields.message, false);
        }
        matcher = UNKNOWN_SEVERITY_HEADER.matcher(text);
        if (!matcher.matches()) return null;
        String body = matcher.group("body");
        if (CAUSED_BY.matcher(text).matches() || SUPPRESSED.matcher(text).matches()
                || FRAME.matcher(text).matches() || MORE.matcher(text).matches()) return null;
        HeaderFields fields = headerFields(body);
        if (!hasRecognizedStructure(body, fields)) return null;
        return new Header(LogSeverity.UNKNOWN, null, fields.logger, fields.thread, fields.message, false);
    }

    private static boolean hasRecognizedStructure(String body, HeaderFields fields) {
        return fields.logger != null && validClassName(fields.logger) || isExceptionHeader(body);
    }

    private static HeaderFields headerFields(String originalBody) {
        String body = originalBody;
        String thread = null;
        Matcher springMatcher = SPRING_BODY.matcher(body);
        if (springMatcher.matches()) {
            thread = springMatcher.group("thread");
            body = springMatcher.group("body");
        }
        int separator = body.indexOf("---");
        if (separator >= 0) body = body.substring(separator + 3).stripLeading();
        else body = body.replaceFirst("^\\d+\\s+", "");
        if (isExceptionHeader(body)) return new HeaderFields(null, thread, body);
        if (thread == null) {
            Matcher threadMatcher = THREAD.matcher(body);
            if (threadMatcher.matches()) {
                thread = threadMatcher.group("thread");
                body = threadMatcher.group("body");
            }
        }
        Matcher loggerMatcher = LOGGER_MESSAGE.matcher(body);
        if (loggerMatcher.matches()) {
            return new HeaderFields(loggerMatcher.group("logger"), thread, loggerMatcher.group("message"));
        }
        return new HeaderFields(null, thread, body);
    }

    private static Instant parseTimestamp(String value) {
        String normalized = value.replace(',', '.');
        if (normalized.endsWith("Z")) {
            try { return Instant.parse(normalized); } catch (DateTimeParseException ignored) { return null; }
        }
        String withOffsetColon = normalized.replaceFirst("([+-]\\d{2})(\\d{2})$", "$1:$2");
        try { return OffsetDateTime.parse(withOffsetColon, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant(); }
        catch (DateTimeParseException ignored) {
            try { return LocalDateTime.parse(normalized.replace(' ', 'T'), DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                    .toInstant(ZoneOffset.UTC); }
            catch (DateTimeParseException alsoIgnored) { return null; }
        }
    }

    private static LogSeverity severity(String value) {
        return switch (value.toUpperCase(Locale.ROOT)) {
            case "TRACE" -> LogSeverity.TRACE;
            case "DEBUG" -> LogSeverity.DEBUG;
            case "INFO" -> LogSeverity.INFO;
            case "WARN" -> LogSeverity.WARN;
            case "ERROR" -> LogSeverity.ERROR;
            case "FATAL" -> LogSeverity.FATAL;
            default -> LogSeverity.UNKNOWN;
        };
    }

    private static boolean isInvalidHeader(String text) {
        return INVALID_HEADER_PREFIX.matcher(text).find() || DATE_PREFIX.matcher(text).matches();
    }

    private static boolean validPackage(String value) {
        return ApplicationValidation.isValidBasePackage(value);
    }

    private static Instant now() { return Instant.now(); }

    private final class EventBuilder {
        private final long startOffset;
        private final Instant ingestionTime = now();
        private final StringBuilder stackText = new StringBuilder();
        private final Set<String> flags = new LinkedHashSet<>();
        private final List<CauseBuilder> mainCauses = new ArrayList<>();
        private String message;
        private String logger;
        private String thread;
        private LogSeverity severity;
        private Instant timestamp;
        private long endOffset;
        private long byteCount;
        private int lineCount = 1;
        private boolean overflow;
        private CauseBuilder activeCause;
        private CauseBuilder activeMainCause;
        private CauseBuilder activeSuppressedParent;
        private int activeSuppressedDepth = -1;
        private final boolean incidentEligible;

        private EventBuilder(LogLine line, Header header) {
            incidentEligible = header.severity == LogSeverity.WARN || header.severity == LogSeverity.ERROR
                    || header.severity == LogSeverity.FATAL || header.severity == LogSeverity.UNKNOWN;
            startOffset = line.startOffset();
            endOffset = line.endOffset();
            byteCount = Math.min(maxEventBytes + 1L, utf8LengthCapped(line.text(), maxEventBytes + 1));
            severity = header.invalid ? LogSeverity.UNKNOWN : header.severity;
            timestamp = header.timestamp;
            logger = header.logger;
            thread = header.thread;
            message = boundedPrefix(header.message, maxEventBytes - TRUNCATION_RESERVE);
            if (header.invalid) flags.addAll(Set.of("UNKNOWN_HEADER", "INVALID_HEADER"));
        if (byteCount > maxEventBytes
                || utf8LengthCapped(header.message, maxEventBytes + 1) > maxEventBytes - TRUNCATION_RESERVE) {
            markTruncated();
        }
            ExceptionDescription description = exceptionInMessage(message);
            if (description != null) addMainCause(description.exceptionClass, List.of());
        }

        private void acceptContinuation(LogLine line, String text) {
            endOffset = line.endOffset();
            lastActivity = now();
            lineCount++;
            long lineBytes = utf8LengthCapped(line.text(), maxEventBytes + 1);
            if (overflow || lineCount > maxEventLines || lineBytes > maxEventBytes
                    || byteCount + lineBytes + (stackText.length() == 0 ? 0 : 1)
                    + TRUNCATION_RESERVE > maxEventBytes) {
                markTruncated();
                return;
            }
            byteCount += lineBytes;
            if (stackText.length() > 0) stackText.append('\n');
            stackText.append(text);
            parseContinuation(text);
        }

        private Instant lastActivity = ingestionTime;

        private void parseContinuation(String text) {
            Matcher caused = CAUSED_BY.matcher(text);
            if (caused.matches()) {
                ExceptionDescription description = exceptionDescription(caused.group("exception"));
                if (description == null) { flags.add("UNKNOWN_STRUCTURE"); return; }
                int depth = caused.group("indent").length();
                if (activeCause != null && activeCause != activeMainCause && depth > activeSuppressedDepth) {
                    if (causeCount() >= MAX_CAUSES) {
                        markTruncated();
                        activeCause.truncated = true;
                        return;
                    }
                    CauseBuilder nestedSuppressed = new CauseBuilder(description.exceptionClass,
                            List.copyOf(activeCause.frames));
                    activeCause.suppressed.add(nestedSuppressed);
                    activeCause = nestedSuppressed;
                    activeSuppressedParent = nestedSuppressed;
                    activeSuppressedDepth = depth;
                    return;
                }
                activeCause = activeMainCause;
                activeSuppressedParent = null;
                activeSuppressedDepth = -1;
                List<StackFrame> inherited = mainCauses.isEmpty() ? List.of() : mainCauses.get(mainCauses.size() - 1).frames;
                addMainCause(description.exceptionClass, inherited);
                return;
            }
            Matcher suppressed = SUPPRESSED.matcher(text);
            if (suppressed.matches()) {
                ExceptionDescription description = exceptionDescription(suppressed.group("exception"));
                if (description == null || activeMainCause == null) { flags.add("UNKNOWN_STRUCTURE"); return; }
                if (causeCount() >= MAX_CAUSES) {
                    markTruncated();
                    activeMainCause.truncated = true;
                    return;
                }
                int depth = suppressed.group("indent").length();
                CauseBuilder parent = activeMainCause;
                if (activeSuppressedParent != null && depth > activeSuppressedDepth) parent = activeSuppressedParent;
                CauseBuilder child = new CauseBuilder(description.exceptionClass, List.copyOf(parent.frames));
                parent.suppressed.add(child);
                activeCause = child;
                activeSuppressedParent = child;
                activeSuppressedDepth = depth;
                return;
            }
            Matcher frameMatcher = FRAME.matcher(text);
            if (frameMatcher.matches()) {
                if (activeCause == null) { flags.add("UNKNOWN_STRUCTURE"); return; }
                StackFrame frame = parseFrame(frameMatcher);
                if (activeCause.frames.size() >= MAX_FRAMES) {
                    activeCause.truncated = true;
                    markTruncated();
                } else activeCause.frames.add(frame);
                return;
            }
            Matcher more = MORE.matcher(text);
            if (more.matches()) {
                if (activeCause == null) { flags.add("UNKNOWN_STRUCTURE"); return; }
                int count;
                try { count = Integer.parseInt(more.group("count")); }
                catch (NumberFormatException ignored) { activeCause.truncated = true; markTruncated(); return; }
                if (count > activeCause.inheritedFrames.size()) {
                    flags.add("UNKNOWN_STRUCTURE");
                    activeCause.truncated = true;
                    return;
                }
                int available = MAX_FRAMES - activeCause.frames.size();
                int start = activeCause.inheritedFrames.size() - count;
                int copy = Math.min(count, available);
                activeCause.frames.addAll(activeCause.inheritedFrames.subList(start, start + copy));
                if (copy < count) { activeCause.truncated = true; markTruncated(); }
                return;
            }
            if (isExceptionHeader(text.stripLeading())) {
                flags.add("UNKNOWN_STRUCTURE");
                return;
            }
            ExceptionDescription description = exceptionInMessage(text.stripLeading());
            if (description != null) addMainCause(description.exceptionClass, List.of());
        }

        private void addMainCause(String className, List<StackFrame> inherited) {
            if (causeCount() >= MAX_CAUSES) {
                markTruncated();
                if (activeMainCause != null) activeMainCause.truncated = true;
                return;
            }
            CauseBuilder cause = new CauseBuilder(className, inherited);
            mainCauses.add(cause);
            activeCause = cause;
            activeMainCause = cause;
            activeSuppressedParent = null;
            activeSuppressedDepth = -1;
        }

        private int causeCount() {
            int count = mainCauses.size();
            List<CauseBuilder> pending = new ArrayList<>(mainCauses);
            for (int index = 0; index < pending.size(); index++) {
                CauseBuilder cause = pending.get(index);
                count += cause.suppressed.size();
                pending.addAll(cause.suppressed);
            }
            return count;
        }

        private StackFrame parseFrame(Matcher matcher) {
            String source = matcher.group("source");
            if ("Native Method".equals(source)) return new StackFrame(matcher.group("class"), matcher.group("method"), null, true, false);
            if ("Unknown Source".equals(source)) return new StackFrame(matcher.group("class"), matcher.group("method"), null, false, true);
            int colon = source.lastIndexOf(':');
            if (colon > 0 && colon + 1 < source.length()) {
                try { return new StackFrame(matcher.group("class"), matcher.group("method"), Integer.valueOf(source.substring(colon + 1)), false, false); }
                catch (NumberFormatException ignored) { return new StackFrame(matcher.group("class"), matcher.group("method"), null, false, true); }
            }
            return new StackFrame(matcher.group("class"), matcher.group("method"), null, false, true);
        }

        private void markTruncated() {
            if (!overflow) {
                flags.add("TRUNCATED");
            }
            if (activeCause != null) activeCause.truncated = true;
            overflow = true;
        }

        private ParsedLogEvent finish(boolean idle) {
            if (idle) flags.add("IDLE_FLUSH");
            if (overflow) {
                flags.add("TRUNCATED");
                if (stackText.length() > 0) stackText.append('\n');
                stackText.append(TRUNCATION_MARKER);
                for (CauseBuilder cause : mainCauses) cause.truncated |= overflow;
            }
            List<ExceptionCause> causes = incidentEligible ? mainCauses.stream().map(CauseBuilder::toModel).toList() : List.of();
            StackFrame target = applicationFrame(causes, context.basePackage());
            SourcePosition position = new SourcePosition(context.sourceId(), context.sourceRevision(), context.fileIdentity(),
                    context.generation(), startOffset, endOffset);
            return new ParsedLogEvent(EventOrigin.FILES, position, severity, timestamp, ingestionTime, message,
                    stackText.length() == 0 ? null : stackText.toString(), logger, thread, causes,
                    incidentEligible ? target : null, flags);
        }

        private StackFrame applicationFrame(List<ExceptionCause> causes, String basePackage) {
            for (int index = causes.size() - 1; index >= 0; index--) {
                for (StackFrame frame : causes.get(index).frames()) {
                    if (frame.declaringClass() != null && frame.declaringClass().startsWith(basePackage + '.')
                            && validClassName(frame.declaringClass()) && validIdentifier(frame.methodName())) return frame;
                }
            }
            return null;
        }
    }

    private static ExceptionDescription exceptionDescription(String value) {
        if (value == null) return null;
        String candidate = value.strip().split("\\s+", 2)[0];
        int colon = candidate.indexOf(':');
        if (colon >= 0) candidate = candidate.substring(0, colon);
        Matcher matcher = EXCEPTION.matcher(candidate);
        if (!matcher.matches() || !validClassName(matcher.group("class"))) return null;
        String simple = candidate.substring(candidate.lastIndexOf('.') + 1);
        if (!simple.endsWith("Exception") && !simple.endsWith("Error") && !simple.endsWith("Throwable")) return null;
        return new ExceptionDescription(candidate);
    }

    private static ExceptionDescription exceptionInMessage(String value) {
        if (value == null) return null;
        Matcher matcher = CAUSE_IN_TEXT.matcher(value);
        if (!matcher.find()) return null;
        return exceptionDescription(matcher.group("class"));
    }

    private static boolean isExceptionHeader(String value) {
        if (value == null) return false;
        String candidate = value.strip().split("\\s+", 2)[0];
        if (candidate.endsWith(":")) candidate = candidate.substring(0, candidate.length() - 1);
        return exceptionDescription(candidate) != null;
    }

    private static boolean validClassName(String value) {
        if (value == null || value.isBlank() || value.length() > 512) return false;
        String[] parts = value.split("\\.", -1);
        for (String part : parts) {
            String[] inner = part.split("\\$", -1);
            for (String segment : inner) if (!isIdentifier(segment) && !segment.matches("[0-9]+")) return false;
        }
        return true;
    }

    private static boolean isIdentifier(String value) {
        return "<init>".equals(value) || "<clinit>".equals(value)
                || value != null && SourceVersion.isIdentifier(value) && !SourceVersion.isKeyword(value);
    }

    private static boolean validIdentifier(String value) { return value != null && value.length() <= 256 && isIdentifier(value); }

    private static StackFrame applicationFrame(List<ExceptionCause> causes, String basePackage) {
        for (int index = causes.size() - 1; index >= 0; index--) {
            for (StackFrame frame : causes.get(index).frames()) {
                if (frame.declaringClass() != null && frame.declaringClass().startsWith(basePackage + '.')
                        && validClassName(frame.declaringClass()) && validIdentifier(frame.methodName())) return frame;
            }
        }
        return null;
    }

    private static String boundedPrefix(String value, int maxBytes) {
        if (value == null) return null;
        if (utf8LengthCapped(value, maxBytes + 1) <= maxBytes) return value;
        int bytes = 0;
        int end = 0;
        while (end < value.length()) {
            int point = value.codePointAt(end);
            int length = point <= 0x7f ? 1 : point <= 0x7ff ? 2 : point <= 0xffff ? 3 : 4;
            if (bytes + length > maxBytes) break;
            bytes += length;
            end += Character.charCount(point);
        }
        return value.substring(0, end);
    }

    private static long utf8LengthCapped(String value, int cap) {
        if (value == null) return 0;
        long bytes = 0;
        for (int index = 0; index < value.length();) {
            int point = value.codePointAt(index);
            bytes += point <= 0x7f ? 1 : point <= 0x7ff ? 2 : point <= 0xffff ? 3 : 4;
            if (bytes >= cap) return cap;
            index += Character.charCount(point);
        }
        return bytes;
    }

    private record Header(LogSeverity severity, Instant timestamp, String logger, String thread, String message, boolean invalid) { }
    private record HeaderFields(String logger, String thread, String message) { }
    private record ExceptionDescription(String exceptionClass) { }

    private static final class CauseBuilder {
        private final String exceptionClass;
        private final List<StackFrame> frames = new ArrayList<>();
        private final List<CauseBuilder> suppressed = new ArrayList<>();
        private final List<StackFrame> inheritedFrames;
        private boolean truncated;

        private CauseBuilder(String exceptionClass, List<StackFrame> inheritedFrames) {
            this.exceptionClass = exceptionClass;
            this.inheritedFrames = List.copyOf(inheritedFrames);
        }

        private ExceptionCause toModel() {
            return new ExceptionCause(exceptionClass, frames, suppressed.stream().map(CauseBuilder::toModel).toList(), truncated);
        }
    }
}
