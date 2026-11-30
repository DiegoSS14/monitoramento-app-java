package dev.logcontext.protocol;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ConservativeEventSanitizerTest {
    @Test
    void freeTextIsSuppressedBeforeSnapshotAndStructuralFramesRemainValidated() {
        UUID app = UUID.randomUUID();
        UUID instance = UUID.randomUUID();
        EventSnapshot event = new ConservativeEventSanitizer().sanitize(app, instance, 1, Instant.EPOCH,
                Severity.ERROR, List.of(new CauseSnapshot("com.example.Failure",
                        List.of(new FrameSnapshot("com.example.Service", "run")), false)),
                Set.of(), false);

        assertThat(event.message()).isEqualTo("[SUPPRESSED:MESSAGE]");
        assertThat(event.logger()).isEqualTo("[SUPPRESSED:LOGGER]");
        assertThat(event.policyVersion()).isEqualTo("conservative-v1");
        assertThat(event.causes()).hasSize(1);
    }
}
