package dev.logcontext.monitor.application.ingestion;

import dev.logcontext.monitor.core.model.LogLine;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Incremental bounded UTF-8/LF decoder. It emits only complete lines and never reports input bytes in errors. */
public final class SourceLineDecoder {
    private final int maxLineBytes;
    private final ByteArrayOutputStream pending = new ByteArrayOutputStream();
    private long lineStartOffset;
    private long nextOffset;
    private boolean discarding;
    private boolean invalid;
    private boolean skipUntilNewline;

    public SourceLineDecoder(long initialOffset) {
        this(initialOffset, 16 * 1024);
    }

    public SourceLineDecoder(long initialOffset, int maxLineBytes) {
        if (initialOffset < 0) throw new IllegalArgumentException("Invalid initial offset");
        if (maxLineBytes < 256 || maxLineBytes > 16 * 1024) throw new IllegalArgumentException("Invalid line bound");
        this.maxLineBytes = maxLineBytes;
        lineStartOffset = initialOffset; nextOffset = initialOffset;
    }

    public List<LogLine> feed(byte[] bytes, int length) {
        if (bytes == null || length < 0 || length > bytes.length) throw new IllegalArgumentException("Invalid byte chunk");
        List<LogLine> lines = new ArrayList<>();
        for (int i = 0; i < length; i++) {
            byte value = bytes[i]; nextOffset++;
            if (value == '\n') {
                byte[] line = pending.toByteArray();
                boolean truncated = discarding;
                String decoded = decode(line);
                if (decoded.endsWith("\r")) decoded = decoded.substring(0, decoded.length() - 1);
                if (!skipUntilNewline) lines.add(new LogLine(truncated ? "[TRUNCATED_LINE]" : decoded, lineStartOffset, nextOffset,
                        invalid, truncated));
                pending.reset(); discarding = false; invalid = false; lineStartOffset = nextOffset;
                skipUntilNewline = false;
            } else if (!discarding) {
                if (pending.size() >= maxLineBytes) { pending.reset(); discarding = true; }
                else pending.write(value);
            }
        }
        return List.copyOf(lines);
    }

    public long completeOffset() { return lineStartOffset; }
    public long physicalOffset() { return nextOffset; }
    public boolean hasPartialLine() { return nextOffset != lineStartOffset; }

    /** END bootstrap must discard a trailing partial line and resume only after its next LF. */
    public void discardInitialPartial(long offset) {
        if (offset < 0) throw new IllegalArgumentException("Invalid initial offset");
        pending.reset(); discarding = true; invalid = false; lineStartOffset = offset; nextOffset = offset;
        skipUntilNewline = true;
    }

    private String decode(byte[] bytes) {
        int length = bytes.length;
        if (length > 0 && bytes[length - 1] == '\r') length--;
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes, 0, length)).toString();
        } catch (CharacterCodingException failure) {
            invalid = true;
            return new String(bytes, 0, length, StandardCharsets.UTF_8);
        }
    }
}
