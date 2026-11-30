package dev.logcontext.monitor.application.incident;

import dev.logcontext.monitor.application.incident.IncidentDashboardRepository.ApplicationChoice;
import dev.logcontext.monitor.application.incident.IncidentDashboardRepository.FileSource;
import dev.logcontext.monitor.application.incident.IncidentDashboardRepository.IncidentDetailData;
import dev.logcontext.monitor.application.incident.IncidentDashboardRepository.SourceSummary;
import dev.logcontext.monitor.core.model.EventOrigin;
import dev.logcontext.monitor.core.model.Incident;
import dev.logcontext.monitor.core.model.IncidentPage;
import dev.logcontext.monitor.core.model.IncidentQuery;
import dev.logcontext.monitor.core.model.IncidentStatus;
import dev.logcontext.monitor.core.model.LogSeverity;
import dev.logcontext.monitor.core.model.SanitizedLogEvent;
import dev.logcontext.monitor.integration.application.IntegrationUseCases;
import dev.logcontext.monitor.integration.model.IntegratedApplication;
import dev.logcontext.monitor.integration.model.IntegrationInstance;
import dev.logcontext.protocol.SensitiveTextSanitizer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class IncidentDashboardService {
    private static final Set<IncidentStatus> ALLOWED_STATUS = Set.of(
            IncidentStatus.OPEN, IncidentStatus.IN_PROGRESS, IncidentStatus.RESOLVED);
    private static final Set<String> ALLOWED_SUPPRESSION_REASONS = Set.of(
            "ALL_FIELDS_SUPPRESSED", "LOGGER_UNAVAILABLE", "MESSAGE_UNAVAILABLE",
            "SOURCE_NAME_SUPPRESSED", "STACKTRACE_STRUCTURAL_ONLY", "THREAD_SUPPRESSED",
            "SANITIZATION_FAILED");
    private final IncidentDashboardRepository repository;
    private final IntegrationUseCases integrations;
    private final SensitiveTextSanitizer sanitizer = new SensitiveTextSanitizer();

    public IncidentDashboardService(IncidentDashboardRepository repository, IntegrationUseCases integrations) {
        this.repository = repository;
        this.integrations = integrations;
    }

    @Transactional(readOnly = true)
    public List<ApplicationChoice> applications() {
        return repository.applicationChoices().stream()
                .map(choice -> new ApplicationChoice(choice.id(), safeName(choice.name()), choice.origin(), choice.enabled()))
                .toList();
    }

    @Transactional(readOnly = true)
    public IncidentPage search(IncidentQuery query) {
        IncidentPage page = repository.search(query);
        List<Incident> safeIncidents = page.incidents().stream().map(incident -> new Incident(
                incident.id(), incident.applicationId(), incident.origin(), incident.fingerprint(),
                incident.rootExceptionClass(), incident.applicationFrameClass(), incident.applicationFrameMethod(),
                incident.severity(), incident.status(), incident.occurrenceCount(), incident.firstSeen(),
                incident.lastSeen(), sanitizedSample(incident.firstSample(), incident.origin()), sanitizedSample(
                incident.lastSample() != null ? incident.lastSample() : incident.firstSample(), incident.origin()))).toList();
        return new IncidentPage(safeIncidents, page.filteredTotal(), page.applicationTotal(), page.page(), page.size());
    }

    @Transactional(readOnly = true)
    public SourceSummary sourceSummary(UUID applicationId, EventOrigin origin) {
        SourceSummary summary = repository.sourceSummary(applicationId, origin);
        List<FileSource> safeFiles = summary.files().stream()
                .map(source -> new FileSource(source.id(), safeEnum(source.type()), safeEnum(source.state())))
                .toList();
        if (origin == EventOrigin.FILES) return new SourceSummary(safeFiles, List.of(), "WAITING", summary.starterGap());
        IntegratedApplication application = integrations.listApplications().stream()
                .filter(candidate -> candidate.id().equals(applicationId)).findFirst().orElse(null);
        List<IncidentDashboardRepository.StarterInstanceSummary> instances = application == null ? List.of() : application.instances().stream()
                .map(instance -> safeStarterInstance(instance, applicationId)).filter(Objects::nonNull).toList();
        String state = application == null ? "WAITING" : safeConnectionState(application.connectionState(), instances);
        return new SourceSummary(List.of(), instances, state, summary.starterGap());
    }

    @Transactional(readOnly = true)
    public SafeIncidentDetail detail(UUID id, UUID selectedApplicationId) {
        IncidentDetailData data = repository.findDetail(id)
                .orElseThrow(() -> new IncidentDashboardException(IncidentDashboardException.Code.NOT_FOUND));
        Incident incident = data.incident();
        if (selectedApplicationId != null && !selectedApplicationId.equals(incident.applicationId())) {
            throw new IncidentDashboardException(IncidentDashboardException.Code.NOT_FOUND);
        }
        return new SafeIncidentDetail(incident.id(), incident.applicationId(), incident.origin(),
                incident.fingerprint().version(), safeStructural(incident.fingerprint().value(), 64),
                safeStructural(incident.rootExceptionClass(), 512),
                safeStructural(incident.applicationFrameClass(), 512),
                safeStructural(incident.applicationFrameMethod(), 256), incident.severity(), incident.status(),
                incident.occurrenceCount(), incident.firstSeen(), incident.lastSeen(), safeSample(incident.firstSample(), incident.origin()),
                safeSample(incident.lastSample(), incident.origin()), incident.fingerprint().lowConfidence(), safeName(data.applicationName()));
    }

    @Transactional
    public void changeStatus(UUID id, UUID selectedApplicationId, IncidentStatus expected,
                             long expectedOccurrenceCount, Instant expectedLastSeen, IncidentStatus replacement) {
        if (expected == null || replacement == null || !ALLOWED_STATUS.contains(replacement)
                || expectedOccurrenceCount < 1 || expectedLastSeen == null) {
            throw new IncidentDashboardException(IncidentDashboardException.Code.INVALID_QUERY);
        }
        IncidentDetailData data = repository.findDetail(id)
                .orElseThrow(() -> new IncidentDashboardException(IncidentDashboardException.Code.NOT_FOUND));
        if (selectedApplicationId != null && !selectedApplicationId.equals(data.incident().applicationId())) {
            throw new IncidentDashboardException(IncidentDashboardException.Code.NOT_FOUND);
        }
        if (!repository.changeStatus(id, expected, expectedOccurrenceCount, expectedLastSeen, replacement)) {
            throw new IncidentDashboardException(IncidentDashboardException.Code.STATUS_CONFLICT);
        }
    }

    private SafeSample safeSample(SanitizedLogEvent sample, EventOrigin expectedOrigin) {
        if (sample == null || sample.origin() != expectedOrigin) return null;
        boolean policyAccepted = ("conservative".equals(sample.policyId()) && "conservative-v1".equals(sample.policyVersion()))
                || ("rule-based".equals(sample.policyId()) && "detailed-v1".equals(sample.policyVersion()));
        if (!policyAccepted) return null;
        String message = "conservative-v1".equals(sample.policyVersion()) ? null : safeText(sample.message(), 8192);
        String logger = "conservative-v1".equals(sample.policyVersion()) ? null : safeText(sample.logger(), 128);
        String thread = "conservative-v1".equals(sample.policyVersion()) ? null : safeText(sample.thread(), 256);
        String stack = "conservative-v1".equals(sample.policyVersion()) ? null : safeText(sample.stackTraceText(), 256 * 1024);
        return new SafeSample(sample.severity(), sample.timestamp(), sample.flags().stream()
                .filter(flag -> flag != null && flag.matches("[A-Z0-9_]{1,64}")).sorted().toList(),
                sample.policyId(), sample.policyVersion(), List.copyOf(safeSuppressionReasons(sample.suppressionReasons())),
                message, logger, thread, stack);
    }

    private SanitizedLogEvent sanitizedSample(SanitizedLogEvent sample, EventOrigin incidentOrigin) {
        SafeSample safe = safeSample(sample, incidentOrigin);
        if (safe == null) return null;
        return new SanitizedLogEvent(null, null, safe.severity(), safe.timestamp(), sample.ingestionTime(),
                null, List.of(), null, null, Set.copyOf(safe.flags()), safe.policyId(), safe.policyVersion(),
                Set.copyOf(safe.suppressionReasons()), null,
                safe.message(), safe.logger(), safe.thread(), safe.stackTraceText());
    }

    private static Set<String> safeSuppressionReasons(Set<String> reasons) {
        if (reasons == null || reasons.isEmpty()) return Set.of();
        return reasons.stream().filter(ALLOWED_SUPPRESSION_REASONS::contains).limit(32)
                .collect(Collectors.toUnmodifiableSet());
    }

    private IncidentDashboardRepository.StarterInstanceSummary safeStarterInstance(IntegrationInstance instance, UUID applicationId) {
        if (instance.applicationId() == null || !instance.applicationId().equals(applicationId)
                || instance.instanceId() == null) return null;
        int port;
        try {
            port = instance.port();
            if (port < 1 || port > 65535) return null;
        } catch (RuntimeException invalidAddress) {
            return null;
        }
        return new IncidentDashboardRepository.StarterInstanceSummary(instance.applicationId(), instance.instanceId(), port,
                instance.lastReceivedAt(), instance.connected());
    }

    private String safeConnectionState(String state, List<IncidentDashboardRepository.StarterInstanceSummary> instances) {
        if (instances.isEmpty()) return "WAITING";
        return switch (state == null ? "" : state) {
            case "CONNECTED", "OFFLINE", "DISABLED", "CONFIGURATION_REQUIRED" -> state;
            default -> instances.stream().anyMatch(IncidentDashboardRepository.StarterInstanceSummary::connected) ? "CONNECTED" : "OFFLINE";
        };
    }

    private String safeText(String text, int max) {
        if (text == null) return null;
        if (text.length() > max) return null;
        try {
            return max == 128 ? sanitizer.sanitizeLogger(text) : sanitizer.sanitizeBoundedText(text, max);
        } catch (RuntimeException rejected) {
            return null;
        }
    }

    private String safeName(String name) {
        if (name == null) return "Aplicação indisponível";
        try { return sanitizer.sanitizeMessage(name); }
        catch (RuntimeException rejected) { return "Aplicação indisponível"; }
    }

    private static String safeStructural(String value, int max) {
        return value != null && value.length() <= max && value.matches("[A-Za-z0-9_.$<>-]+") ? value : null;
    }

    private static String safeEnum(String value) {
        return value != null && value.matches("[A-Z_]{1,32}") ? value : "UNKNOWN";
    }

    public record SafeSample(LogSeverity severity, Instant timestamp, List<String> flags, String policyId,
                             String policyVersion, List<String> suppressionReasons, String message, String logger,
                             String thread, String stackTraceText) {
        public SafeSample {
            flags = List.copyOf(flags);
            suppressionReasons = List.copyOf(suppressionReasons);
        }
    }

    public record SafeIncidentDetail(UUID id, UUID applicationId, EventOrigin origin, int fingerprintVersion,
                                     String fingerprint, String rootExceptionClass, String applicationFrameClass,
                                     String applicationFrameMethod, LogSeverity severity, IncidentStatus status,
                                     long occurrenceCount, Instant firstSeen, Instant lastSeen, SafeSample firstSample,
                                     SafeSample lastSample, boolean lowConfidence, String applicationName) { }
}
