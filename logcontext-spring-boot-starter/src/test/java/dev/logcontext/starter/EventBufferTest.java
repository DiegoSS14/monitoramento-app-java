package dev.logcontext.starter;

import dev.logcontext.protocol.ConservativeEventSanitizer;
import dev.logcontext.protocol.Severity;
import dev.logcontext.protocol.CauseSnapshot;
import dev.logcontext.protocol.FrameSnapshot;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.LongStream;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.assertThat;

class EventBufferTest {
    private final ConservativeEventSanitizer sanitizer = new ConservativeEventSanitizer();

    @Test
    void evictsOldestEventAndReportsGapAndLastReturnedCursor() {
        UUID instance = UUID.randomUUID();
        UUID application = UUID.randomUUID();
        EventBuffer buffer = new EventBuffer(instance, 2, 8192);
        for (int i = 1; i <= 3; i++) {
            buffer.add(sanitizer.sanitize(application, instance, buffer.nextSequence(), Instant.EPOCH,
                    Severity.WARN, List.of(), Set.of(), false));
        }
        var firstPage = buffer.batch(application, 0, 1, instance);
        var secondPage = buffer.batch(application, firstPage.nextCursor(), 1, instance);
        assertThat(firstPage.gap()).isTrue();
        assertThat(firstPage.events()).hasSize(1);
        assertThat(firstPage.nextCursor()).isEqualTo(2);
        assertThat(secondPage.events()).hasSize(1);
        assertThat(secondPage.nextCursor()).isEqualTo(3);
        assertThat(buffer.droppedCount()).isEqualTo(1);
    }

    @Test
    void usesActualJsonBytesForBufferAndResponseWithStableIdentity() {
        UUID instance = UUID.randomUUID();
        UUID registered = new LogContextState("test", "dev.example", false, "test-api").applicationId();
        EventBuffer buffer = new EventBuffer(instance, 1000, 8L * 1024 * 1024);
        List<FrameSnapshot> frames = new ArrayList<>();
        for (int index = 0; index < 100; index++) frames.add(new FrameSnapshot("dev.example.Service", "run"));
        long expectedBytes = 0;
        for (int index = 0; index < 100; index++) {
            var event = sanitizer.sanitize(registered, instance, buffer.nextSequence(), Instant.EPOCH,
                    Severity.ERROR, List.of(new CauseSnapshot("java.lang.Exception", frames, false)), Set.of(), false);
            assertThat(event.flags()).doesNotContain("SANITIZATION_FAILED");
            expectedBytes += ProtocolJson.bytes(event).length;
            buffer.add(event);
        }
        assertThat(buffer.byteCount()).isEqualTo(expectedBytes);
        long cursor = 0;
        int total = 0;
        do {
            var batch = buffer.batch(registered, cursor, 100, instance);
            assertThat(ProtocolJson.bytes(batch).length).isLessThanOrEqualTo(256 * 1024);
            assertThat(batch.events()).allSatisfy(event -> {
                assertThat(event.applicationId()).isEqualTo(registered);
                assertThat(ProtocolJson.bytes(event).length).isLessThanOrEqualTo(32 * 1024);
            });
            total += batch.events().size();
            assertThat(batch.nextCursor()).isGreaterThan(cursor);
            cursor = batch.nextCursor();
        } while (cursor < 100);
        assertThat(total).isEqualTo(100);
    }

    @Test
    void concurrentProducersArePagedInSequenceOrder() throws Exception {
        UUID instance = UUID.randomUUID();
        UUID application = UUID.randomUUID();
        EventBuffer buffer = new EventBuffer(instance, 1000, 1024 * 1024);
        try (var executor = Executors.newFixedThreadPool(4)) {
            List<Future<?>> tasks = new ArrayList<>();
            for (int index = 0; index < 100; index++) tasks.add(executor.submit(() ->
                    buffer.add(sanitizer.sanitize(application, instance, buffer.nextSequence(), Instant.EPOCH,
                            Severity.WARN, List.of(), Set.of(), false))));
            for (Future<?> task : tasks) task.get();
        }
        assertThat(buffer.batch(application, 0, 100, instance).events())
                .extracting(event -> event.sequence()).containsExactlyElementsOf(
                        LongStream.rangeClosed(1, 100).boxed().toList());
    }

    @Test
    void oversizedStructureFailsClosedBeforeEnteringBuffer() {
        UUID instance = UUID.randomUUID();
        UUID application = UUID.randomUUID();
        EventBuffer buffer = new EventBuffer(instance, 10, 1024 * 1024);
        List<FrameSnapshot> frames = new ArrayList<>();
        for (int index = 0; index < 256; index++) frames.add(new FrameSnapshot("dev.example.application.Service", "run"));
        var event = sanitizer.sanitize(application, instance, buffer.nextSequence(), Instant.EPOCH,
                Severity.ERROR, List.of(new CauseSnapshot("java.lang.Exception", frames, false),
                        new CauseSnapshot("java.lang.Exception", frames, false)), Set.of(), false);
        assertThat(event.causes()).isEmpty();
        assertThat(event.flags()).containsExactly("SANITIZATION_FAILED");
        assertThat(ProtocolJson.bytes(event).length).isLessThanOrEqualTo(32 * 1024);
        buffer.add(event);
        assertThat(buffer.byteCount()).isEqualTo(ProtocolJson.bytes(event).length);
        assertThat(buffer.droppedCount()).isZero();
        assertThat(buffer.batch(application, 0, 25, instance).events()).containsExactly(event);
    }

    @Test
    void lateConcurrentArrivalCannotReintroduceAlreadyEvictedHistory() {
        UUID instance = UUID.randomUUID();
        UUID application = UUID.randomUUID();
        EventBuffer buffer = new EventBuffer(instance, 1, 8192);
        long first = buffer.nextSequence();
        long second = buffer.nextSequence();
        long third = buffer.nextSequence();
        for (long sequence : new long[]{second, third, first}) {
            buffer.add(sanitizer.sanitize(application, instance, sequence, Instant.EPOCH,
                    Severity.WARN, List.of(), Set.of(), false));
        }
        assertThat(buffer.batch(application, 0, 25, instance).events())
                .extracting(event -> event.sequence()).containsExactly(3L);
        assertThat(buffer.droppedCount()).isEqualTo(2);
    }

    @Test
    void validEventLargerThanConfiguredByteCapacityIsDroppedWithGap() {
        UUID instance = UUID.randomUUID();
        UUID application = UUID.randomUUID();
        EventBuffer buffer = new EventBuffer(instance, 10, 1024);
        List<FrameSnapshot> frames = new ArrayList<>();
        for (int index = 0; index < 20; index++) frames.add(new FrameSnapshot("dev.example.Service", "run"));
        var event = sanitizer.sanitize(application, instance, buffer.nextSequence(), Instant.EPOCH,
                Severity.ERROR, List.of(new CauseSnapshot("java.lang.Exception", frames, false)), Set.of(), false);
        assertThat(event.flags()).doesNotContain("SANITIZATION_FAILED");
        assertThat(ProtocolJson.bytes(event).length).isBetween(1025, 32 * 1024);
        buffer.add(event);
        assertThat(buffer.byteCount()).isZero();
        assertThat(buffer.droppedCount()).isEqualTo(1);
        assertThat(buffer.batch(application, 0, 25, instance).gap()).isTrue();
    }

    @Test
    void rejectsCursorFromPreviousContextInstance() {
        EventBuffer buffer = new EventBuffer(UUID.randomUUID(), 5, 4096);
        assertThat(catchThrowable(() -> buffer.batch(UUID.randomUUID(), 0, 25, UUID.randomUUID())))
                .isInstanceOf(EventBuffer.StaleInstanceException.class);
    }

    @Test
    void limitsAreValidatedBeforeBufferAllocation() {
        assertThat(catchThrowable(() -> new EventBuffer(UUID.randomUUID(), 1001, 1024)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
