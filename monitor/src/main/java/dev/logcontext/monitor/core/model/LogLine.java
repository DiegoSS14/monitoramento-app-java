package dev.logcontext.monitor.core.model;

import java.util.Objects;

/** Complete decoded line from the tailer; text is transient and never persisted. */
public record LogLine(String text, long startOffset, long endOffset, boolean invalidUtf8, boolean truncated) {
    public LogLine {
        Objects.requireNonNull(text, "text");
        if (startOffset < 0 || endOffset <= startOffset) throw new IllegalArgumentException("Invalid line interval");
    }
}
