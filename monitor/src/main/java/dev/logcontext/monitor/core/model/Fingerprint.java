package dev.logcontext.monitor.core.model;

import java.util.Objects;

public record Fingerprint(int version, String value, boolean lowConfidence) {
    public Fingerprint { Objects.requireNonNull(value); if (version < 1 || !value.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid fingerprint"); }
}
