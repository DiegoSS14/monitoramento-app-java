package dev.logcontext.monitor.application.context;

import dev.logcontext.monitor.core.context.ContextFormatter;
import dev.logcontext.monitor.core.context.ContextSnapshot;
import dev.logcontext.monitor.core.model.*;
import dev.logcontext.monitor.core.port.IncidentRepository;
import dev.logcontext.monitor.core.port.MonitoredApplicationRepository;
import dev.logcontext.monitor.integration.application.IntegrationUseCases;
import dev.logcontext.monitor.integration.model.IntegratedApplication;
import dev.logcontext.protocol.SensitiveTextSanitizer;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Builds one bounded export from sanitized incident projections and selected application metadata. */
@Service
public final class ContextGenerationService {
    private final IncidentRepository incidents;
    private final MonitoredApplicationRepository monitored;
    private final IntegrationUseCases integrations;
    private final ContextFormatter formatter;
    private final SensitiveTextSanitizer textSanitizer = new SensitiveTextSanitizer();

    public ContextGenerationService(IncidentRepository incidents, MonitoredApplicationRepository monitored,
                                   IntegrationUseCases integrations, ContextFormatter formatter) {
        this.incidents = incidents;
        this.monitored = monitored;
        this.integrations = integrations;
        this.formatter = formatter;
    }

    public String generate(UUID incidentId, UUID selectedApplicationId) {
        Incident incident = incidents.findById(incidentId).orElseThrow(ContextNotFoundException::new);
        if (selectedApplicationId != null && !selectedApplicationId.equals(incident.applicationId()))
            throw new ContextNotFoundException();

        String name = "application unavailable";
        String basePackage = null;
        String parserId = null;
        Optional<MonitoredApplication> fileApplication;
        try { fileApplication = monitored.findById(incident.applicationId()); }
        catch (RuntimeException failure) { throw new ContextNotFoundException(); }
        if (fileApplication.isPresent()) {
            MonitoredApplication application = fileApplication.get();
            name = application.name();
            basePackage = application.basePackage();
            parserId = application.parserId();
        } else {
            IntegratedApplication app;
            try { app = integrations.listApplications().stream()
                    .filter(candidate -> candidate.id().equals(incident.applicationId())).findFirst()
                    .orElseThrow(ContextNotFoundException::new); }
            catch (ContextNotFoundException absent) { throw absent; }
            catch (RuntimeException failure) { throw new ContextNotFoundException(); }
            name = app.name();
            basePackage = app.basePackage();
            parserId = app.parserId();
        }

        SanitizedLogEvent sample = incident.lastSample() != null ? incident.lastSample() : incident.firstSample();
        String selection = incident.lastSample() != null ? "last" : incident.firstSample() != null ? "first" : null;
        Set<String> missing = new LinkedHashSet<>();
        String samplePolicy = sample == null ? null : sample.policyVersion();
        if (sample == null) missing.add("SAMPLE_UNAVAILABLE");
        else {
            sample = revalidateSample(sample, missing);
            if ("conservative-v1".equals(samplePolicy)) missing.add("HISTORICAL_TEXT_SUPPRESSED");
            if (sample == null) missing.add("SAMPLE_UNAVAILABLE");
        }
        if (!ApplicationValidation.isValidBasePackage(basePackage)) {
            basePackage = null;
            missing.add("BASE_PACKAGE_INVALID");
        }
        if (parserId == null || !parserId.matches("[A-Za-z0-9._-]{1,64}")) {
            parserId = null;
            missing.add("PARSER_ID_INVALID");
        }
        String safeName = textSanitizer.sanitizeMessage(name);
        ContextSnapshot snapshot = new ContextSnapshot(safeName, basePackage, parserId, incident.applicationId(),
                incident.id(), incident.fingerprint().version(), incident.fingerprint().value(), incident.severity(),
                incident.status(), incident.occurrenceCount(), incident.firstSeen(), incident.lastSeen(),
                safeClass(incident.rootExceptionClass()), safeClass(incident.applicationFrameClass()),
                safeMethod(incident.applicationFrameMethod()), sample, selection, false, missing);
        return formatter.format(snapshot);
    }

    private SanitizedLogEvent revalidateSample(SanitizedLogEvent sample, Set<String> missing) {
        if (sample == null) return null;
        if (!("conservative".equals(sample.policyId()) && "conservative-v1".equals(sample.policyVersion()))
                && !("rule-based".equals(sample.policyId()) && "detailed-v1".equals(sample.policyVersion()))) {
            missing.add("SANITIZATION_FAILED");
            return null;
        }
        try {
            String message = "conservative-v1".equals(sample.policyVersion()) ? null : safeText(sample.message(), 8192);
            String logger = "conservative-v1".equals(sample.policyVersion()) ? null : safeText(sample.logger(), 128);
            String thread = "conservative-v1".equals(sample.policyVersion()) ? null : safeText(sample.thread(), 256);
            String stack = "conservative-v1".equals(sample.policyVersion()) ? null : safeText(sample.stackTraceText(), 256 * 1024);
            return new SanitizedLogEvent(sample.origin(), sample.position(), sample.severity(), sample.timestamp(),
                    sample.ingestionTime(), safeClass(sample.rootExceptionClass()), safeCauses(sample.causes()),
                    safeClass(sample.applicationFrameClass()), safeMethod(sample.applicationFrameMethod()), sample.flags(),
                    sample.policyId(), sample.policyVersion(), sample.suppressionReasons(), sample.starterPosition(),
                    message, logger, thread, stack);
        } catch (RuntimeException failure) {
            missing.add("SANITIZATION_FAILED");
            return null;
        }
    }

    private String safeText(String text, int max) {
        if (text == null) return null;
        if (text.length() > max) throw new IllegalArgumentException("sample exceeds bound");
        return max == 128 ? textSanitizer.sanitizeLogger(text) : textSanitizer.sanitizeBoundedText(text, max);
    }

    private java.util.List<SanitizedLogEvent.SanitizedCause> safeCauses(java.util.List<SanitizedLogEvent.SanitizedCause> causes) {
        java.util.ArrayList<SanitizedLogEvent.SanitizedCause> result = new java.util.ArrayList<>();
        int[] budget = {32};
        if (causes != null) for (SanitizedLogEvent.SanitizedCause cause : causes) {
            if (result.size() >= 32 || budget[0] <= 0) break;
            SanitizedLogEvent.SanitizedCause safe = safeCause(cause, 0, budget);
            if (safe != null) result.add(safe);
        }
        return java.util.List.copyOf(result);
    }

    private SanitizedLogEvent.SanitizedCause safeCause(SanitizedLogEvent.SanitizedCause cause, int depth, int[] budget) {
        if (cause == null || depth > 32 || budget[0]-- <= 0) return null;
        String exception = safeClass(cause.exceptionClass());
        if (exception == null) return null;
        java.util.List<SanitizedLogEvent.SanitizedFrame> frames = cause.frames().stream().limit(256)
                .filter(java.util.Objects::nonNull)
                .map(frame -> new SanitizedLogEvent.SanitizedFrame(safeClass(frame.declaringClass()), safeMethod(frame.methodName())))
                .filter(frame -> frame.declaringClass() != null && frame.methodName() != null).toList();
        java.util.ArrayList<SanitizedLogEvent.SanitizedCause> suppressed = new java.util.ArrayList<>();
        for (SanitizedLogEvent.SanitizedCause nested : cause.suppressed()) {
            if (budget[0] <= 0) break;
            SanitizedLogEvent.SanitizedCause safe = safeCause(nested, depth + 1, budget);
            if (safe != null) suppressed.add(safe);
        }
        return new SanitizedLogEvent.SanitizedCause(exception, frames, cause.truncated(), suppressed);
    }

    private static String safeClass(String value) {
        if (value == null || value.length() > 512) return null;
        String[] segments = value.split("\\.", -1);
        if (segments.length < 2) return null;
        for (String segment : segments) {
            if (segment.isEmpty() || !Character.isJavaIdentifierStart(segment.codePointAt(0))) return null;
            for (int i = Character.charCount(segment.codePointAt(0)); i < segment.length();) {
                int cp = segment.codePointAt(i);
                if (cp != '$' && !Character.isJavaIdentifierPart(cp)) return null;
                i += Character.charCount(cp);
            }
        }
        return value;
    }

    private static String safeMethod(String value) {
        if ("<init>".equals(value) || "<clinit>".equals(value)) return value;
        return value != null && value.length() <= 256 && !value.isEmpty()
                && Character.isJavaIdentifierStart(value.codePointAt(0)) ? value : null;
    }
}
