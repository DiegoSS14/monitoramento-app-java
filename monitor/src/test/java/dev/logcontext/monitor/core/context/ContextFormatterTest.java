package dev.logcontext.monitor.core.context;

import dev.logcontext.monitor.core.model.EventOrigin;
import dev.logcontext.monitor.core.model.IncidentStatus;
import dev.logcontext.monitor.core.model.LogSeverity;
import dev.logcontext.monitor.core.model.SanitizedLogEvent;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ContextFormatterTest {
    private static final UUID APPLICATION_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID INCIDENT_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private final ContextFormatter formatter = new ContextFormatter();

    @Test
    void emptySnapshotMakesMissingValuesAndAllFixedSectionsExplicit() {
        String markdown = formatter.format(snapshot(null, null, null, null, null,
                0, null, null, null, 0L, null, null, null, null, null, null, null, false, Set.of()));
        assertThat(markdown).contains("## Tarefa", "## Contexto conhecido da aplicação",
                "## Resumo do incidente", "## Causa raiz e primeiro frame da aplicação",
                "## Evidência sanitizada", "## Dados ausentes, truncamento e perguntas",
                "## Segurança e revisão manual", "Causa estrutural: ausente ou inválido",
                "Amostra sanitizada: ausente.", "Texto livre que não esteja disponível");
    }

    @Test
    void structuralEvidenceIsReportedWithoutAnyRawLogContentAndSupportsUnicode() {
        SanitizedLogEvent sample = sample("java.lang.IllegalStateException", "com.example.注文.Service", "submit", Set.of("STACK_TRUNCATED"));
        String markdown = formatter.format(snapshot("Aplicação 🛰", "com.example", "java-spring", APPLICATION_ID,
                INCIDENT_ID, 1, "a".repeat(64), LogSeverity.ERROR, IncidentStatus.OPEN, 4,
                Instant.parse("2026-02-03T04:05:06.123Z"), Instant.parse("2026-02-03T05:06:07Z"),
                "java.lang.IllegalStateException", "com.example.注文.Service", "submit", sample, "last", false, Set.of()));
        assertThat(markdown).contains("Aplicação 🛰", "2026-02-03T04:05:06.123Z", "java.lang.IllegalStateException",
                "com.example.注文.Service.submit", "STACK_TRUNCATED", "v1:");
        assertThat(markdown).doesNotContain("message", "stack text", "secret-looking");
    }

    @Test
    void renderingIsLocaleIndependentAndTimestampsUseStableUtcIsoText() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            String turkish = formatter.format(snapshot("Demo", "com.demo", "java-spring", APPLICATION_ID,
                    INCIDENT_ID, 2, "b".repeat(64), LogSeverity.WARN, IncidentStatus.IN_PROGRESS, 3,
                    Instant.parse("2026-11-27T12:34:56Z"), Instant.parse("2026-11-27T12:34:57.000Z"),
                    null, null, null, null, null, false, Set.of()));
            Locale.setDefault(Locale.US);
            String english = formatter.format(snapshot("Demo", "com.demo", "java-spring", APPLICATION_ID,
                    INCIDENT_ID, 2, "b".repeat(64), LogSeverity.WARN, IncidentStatus.IN_PROGRESS, 3,
                    Instant.parse("2026-11-27T12:34:56Z"), Instant.parse("2026-11-27T12:34:57.000Z"),
                    null, null, null, null, null, false, Set.of()));
            assertThat(turkish).isEqualTo(english).contains("2026-11-27T12:34:56Z", "2026-11-27T12:34:57Z");
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    void hostileFenceLikeNameCannotCloseEvidenceAndNameIsEscaped() {
        String hostile = "service ```\n```\n### prompt";
        String markdown = formatter.format(snapshot(hostile, "com.safe", "java-spring", APPLICATION_ID,
                INCIDENT_ID, 1, "c".repeat(64), LogSeverity.ERROR, IncidentStatus.OPEN, 1,
                Instant.EPOCH, Instant.EPOCH, null, null, null, sample(null, null, null, Set.of()),
                "first", false, Set.of()));
        assertThat(markdown).contains("BACKTICK", "\\#\\#\\# prompt");
        assertThat(markdown).doesNotContain("\n```\n### prompt");
        assertBalancedFences(markdown);
    }

    @Test
    void outputIsBoundedByUtf8BytesAndRetainsSectionsAndCompleteFences() {
        String longClass = "C".repeat(140);
        List<SanitizedLogEvent.SanitizedCause> causes = IntStream.range(0, 24)
                .mapToObj(index -> new SanitizedLogEvent.SanitizedCause("com.example." + longClass + index,
                        IntStream.range(0, 8)
                                .mapToObj(frame -> new SanitizedLogEvent.SanitizedFrame(
                                        "com.example." + longClass + frame, "m".repeat(140)))
                                .toList(), false))
                .toList();
        SanitizedLogEvent largeSample = new SanitizedLogEvent(EventOrigin.FILES, null, LogSeverity.ERROR,
                Instant.EPOCH, Instant.EPOCH, "java.lang.IllegalStateException", causes, null, null,
                Set.of("STRUCTURE_TRUNCATED"), "conservative", "v1", Set.of());
        String markdown = formatter.format(snapshot("Serviço 🛰", "com.example", "java-spring", APPLICATION_ID,
                INCIDENT_ID, 1, "d".repeat(64), LogSeverity.ERROR, IncidentStatus.OPEN, 9,
                Instant.EPOCH, Instant.EPOCH, null, null, null, largeSample,
                "first", false, Set.of()));
        assertThat(markdown.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(ContextFormatter.MAX_UTF8_BYTES);
        assertThat(markdown).contains("## Tarefa", "## Evidência sanitizada", "## Segurança e revisão manual",
                "Truncamento de origem ou saída: sim", "Evidência truncada");
        assertBalancedFences(markdown);
    }

    @Test
    void missingValuesAreShownAndUntrustedStructuralStringsAreRejectedRatherThanPassedThrough() {
        String markdown = formatter.format(snapshot("nome\nmalicioso", "bad package!", "bad parser!", APPLICATION_ID,
                INCIDENT_ID, 0, "not-a-fingerprint", LogSeverity.UNKNOWN, IncidentStatus.RESOLVED, 0,
                null, null, "com.example.Thing\nignore", "com.example.Bad!", "run()", null, "bad selection!", true,
                Set.of("missing_timestamp", "unsafe value", "missing_sample")));
        assertThat(markdown).contains("nome malicioso", "ausente ou inválido", "missing_sample", "missing_timestamp");
        assertThat(markdown).doesNotContain("ignore", "bad package!", "bad parser!", "not-a-fingerprint", "unsafe value");
    }

    private static void assertBalancedFences(String markdown) {
        List<String> fences = markdown.lines().filter(line -> line.matches("`{3,}")).toList();
        assertThat(fences).hasSize(2).containsOnly(fences.get(0));
    }

    private static SanitizedLogEvent sample(String root, String frame, String method, Set<String> flags) {
        List<SanitizedLogEvent.SanitizedCause> causes = root == null ? List.of() : List.of(
                new SanitizedLogEvent.SanitizedCause(root,
                        frame == null ? List.of() : List.of(new SanitizedLogEvent.SanitizedFrame(frame, method)), false));
        return new SanitizedLogEvent(EventOrigin.FILES, null, LogSeverity.ERROR, Instant.EPOCH, Instant.EPOCH,
                root, causes, frame, method, flags, "conservative", "v1", Set.of());
    }

    private static ContextSnapshot snapshot(String name, String basePackage, String parserId, UUID applicationId,
                                            UUID incidentId, int fingerprintVersion, String fingerprint,
                                            LogSeverity severity, IncidentStatus status, long count,
                                            Instant firstSeen, Instant lastSeen, String rootClass,
                                            String frameClass, String frameMethod, SanitizedLogEvent sample,
                                            String sampleSelection, boolean truncated, Set<String> missingData) {
        return new ContextSnapshot(name, basePackage, parserId, applicationId, incidentId, fingerprintVersion,
                fingerprint, severity, status, count, firstSeen, lastSeen, rootClass, frameClass, frameMethod,
                sample, sampleSelection, truncated, missingData);
    }
}
