package dev.logcontext.monitor.application.ingestion;

import dev.logcontext.monitor.core.model.LogLine;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class SourceLineDecoderTest {
    @Test void holdsSplitUtf8AndCrLfUntilCompleteLine() {
        byte[] unicode = "ação\r\nnext\n".getBytes(StandardCharsets.UTF_8);
        int split = 3;
        SourceLineDecoder decoder = new SourceLineDecoder(12);
        assertTrue(decoder.feed(unicode, split).isEmpty());
        var lines = decoder.feed(java.util.Arrays.copyOfRange(unicode, split, unicode.length), unicode.length - split);
        assertEquals(2, lines.size());
        assertEquals("ação", lines.get(0).text());
        assertEquals(12, lines.get(0).startOffset());
        assertEquals(12 + "ação\r\n".getBytes(StandardCharsets.UTF_8).length, lines.get(0).endOffset());
        assertEquals("next", lines.get(1).text());
    }

    @Test void doesNotEmitEofPartialAndDiscardsEndBootstrapContinuation() {
        SourceLineDecoder decoder = new SourceLineDecoder(0);
        assertTrue(decoder.feed("trailing".getBytes(StandardCharsets.UTF_8), 8).isEmpty());
        assertTrue(decoder.hasPartialLine());
        decoder.discardInitialPartial(8);
        assertTrue(decoder.feed("rest\ncomplete\n".getBytes(StandardCharsets.UTF_8), 14).stream()
                .map(LogLine::text).toList().contains("complete"));
    }

    @Test void marksInvalidUtf8WithoutIncludingBytesInError() {
        SourceLineDecoder decoder = new SourceLineDecoder(0);
        var lines = decoder.feed(new byte[]{(byte)0xc3, 0x28, '\n'}, 3);
        assertEquals(1, lines.size());
        assertTrue(lines.getFirst().invalidUtf8());
        assertFalse(lines.getFirst().text().contains("\u00c3"));
    }

    @Test void boundsOversizedLineAndDrainsToNextLf() {
        SourceLineDecoder decoder = new SourceLineDecoder(0);
        byte[] bytes = new byte[16 * 1024 + 10 + 2];
        java.util.Arrays.fill(bytes, 0, 16 * 1024 + 10, (byte)'x');
        bytes[16 * 1024 + 10] = '\n'; bytes[bytes.length - 1] = '\n';
        var lines = decoder.feed(bytes, bytes.length);
        assertEquals(2, lines.size());
        assertTrue(lines.getFirst().truncated());
        assertEquals("", lines.getLast().text());
    }
}
