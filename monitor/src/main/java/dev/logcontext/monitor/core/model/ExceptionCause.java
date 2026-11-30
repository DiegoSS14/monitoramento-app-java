package dev.logcontext.monitor.core.model;

import java.util.List;

/** Transient parsed structure; suppressed causes are separate from the primary chain. */
public record ExceptionCause(String exceptionClass, List<StackFrame> frames, List<ExceptionCause> suppressed,
                             boolean truncated) {
    public ExceptionCause {
        frames = List.copyOf(frames == null ? List.of() : frames);
        suppressed = List.copyOf(suppressed == null ? List.of() : suppressed);
    }
}
