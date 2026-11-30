package dev.logcontext.protocol;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DetailedEventSanitizerTest {
    private final SensitiveTextSanitizer textSanitizer = new SensitiveTextSanitizer();
    private final ConservativeEventSanitizer eventSanitizer = new ConservativeEventSanitizer();

    @Test
    void redactsSensitivePatternsAndKeepsHarmlessText() {
        List<String> samples = List.of(
                "Authorization: Bearer abcdefghijklmnop",
                "authorization='Basic dXNlcjpwYXNzd29yZA=='",
                "token = 'top-secret-value' password: \"open-sesame\"",
                "{\"api_key\":\"secret-value\", 'senha':'segredo'}",
                "https://alice:password@example.test/path?api-key=secret&ok=yes",
                "jdbc:postgresql://db.internal/test?user=alice&password=hunter2",
                "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signatureValue",
                "-----BEGIN PRIVATE KEY-----\nsecret-key-material\n-----END PRIVATE KEY-----",
                "alice.silva@example.com and CPF 123.456.789-01 / 12345678901",
                "credential follows:\n  password: secret\n  continuation: hidden");
        List<String> markers = List.of("[REDACTED:TOKEN]", "[REDACTED:TOKEN]", "[REDACTED:TOKEN]",
                "[REDACTED:TOKEN]", "[REDACTED:TOKEN]", "[REDACTED:CONNECTION]", "[REDACTED:TOKEN]",
                "[REDACTED:CREDENTIAL]", "[REDACTED:EMAIL]", "[REDACTED:CREDENTIAL]");

        for (int i = 0; i < samples.size(); i++) {
            String sanitized = textSanitizer.sanitizeMessage(samples.get(i));
            assertThat(sanitized).contains(markers.get(i));
            assertThat(sanitized).doesNotContain("secret-value", "password=hunter2", "secret-key-material",
                    "alice.silva@example.com", "123.456.789-01", "segredo", "open-sesame");
        }
        assertThat(textSanitizer.sanitizeMessage("healthy request completed"))
                .isEqualTo("healthy request completed");
        assertThat(textSanitizer.sanitizeMessage("password:\n  secret-value\n  continuation: hidden"))
                .contains("[REDACTED:CREDENTIAL]").doesNotContain("secret-value", "continuation");
    }

    @Test
    void removesControlsBoundsTextAndIsDeterministicAndIdempotent() {
        String input = "safe\u001b[31m text\u001b[0m\u0001 token=super-secret-value";
        String sanitized = textSanitizer.sanitizeMessage(input);
        assertThat(sanitized).doesNotContain("\u001b", "\u0001", "super-secret-value");
        assertThat(textSanitizer.sanitizeMessage(input)).isEqualTo(sanitized);
        assertThat(textSanitizer.sanitizeMessage(sanitized)).isEqualTo(sanitized);
        assertThat(textSanitizer.sanitizeLogger("a".repeat(129))).isEqualTo("[REDACTED:LOGGER]");
        assertThat(textSanitizer.sanitizeMessage("m".repeat(ProtocolV1.MAX_MESSAGE_CHARS + 1)))
                .isEqualTo("[REDACTED:MESSAGE]");
    }

    @Test
    void detailedOverloadReturnsSanitizedSnapshotAndHistoricalOverloadRemainsConservative() {
        UUID app = UUID.randomUUID();
        UUID instance = UUID.randomUUID();
        List<CauseSnapshot> causes = List.of(new CauseSnapshot("com.example.Failure",
                List.of(new FrameSnapshot("com.example.Service", "run")), false));

        EventSnapshot detailed = eventSanitizer.sanitize(app, instance, 1, Instant.EPOCH, Severity.ERROR,
                "com.example.Service", "failed for user alice@example.com token=secret-value", causes,
                Set.of("CAPTURED"), false);
        EventSnapshot historical = eventSanitizer.sanitize(app, instance, 1, Instant.EPOCH,
                Severity.ERROR, causes, Set.of(), false);

        assertThat(detailed.policyVersion()).isEqualTo("detailed-v1");
        assertThat(detailed.message()).contains("[REDACTED:EMAIL]", "[REDACTED:TOKEN]")
                .doesNotContain("alice@example.com", "secret-value");
        assertThat(detailed.causes()).containsExactlyElementsOf(causes);
        assertThat(historical.policyVersion()).isEqualTo("conservative-v1");
        assertThat(historical.logger()).isEqualTo("[SUPPRESSED:LOGGER]");
        assertThat(historical.message()).isEqualTo("[SUPPRESSED:MESSAGE]");
    }

    @Test
    void invalidStructureFailsClosedAndNeverIncludesInputText() {
        EventSnapshot event = eventSanitizer.sanitize(UUID.randomUUID(), UUID.randomUUID(), 0, Instant.EPOCH,
                Severity.ERROR, "logger", "private-raw-value", null, Set.of(), false);

        assertThat(event.flags()).contains("SANITIZATION_FAILED");
        assertThat(event.logger()).isEqualTo("[SUPPRESSED:LOGGER]");
        assertThat(event.message()).isEqualTo("[SUPPRESSED:MESSAGE]").doesNotContain("private-raw-value");
        assertThat(event.causes()).isEmpty();
    }

    @Test
    void boundedPatternsHandleLongAdversarialInputs() {
        String adversarial = ("a".repeat(8000) + "!\n").repeat(20);
        long started = System.nanoTime();
        String safe = textSanitizer.sanitizeMessage(adversarial);
        long elapsedMillis = (System.nanoTime() - started) / 1_000_000;

        assertThat(safe.length()).isLessThanOrEqualTo(ProtocolV1.MAX_MESSAGE_CHARS);
        assertThat(elapsedMillis).isLessThan(2000);
    }
}
