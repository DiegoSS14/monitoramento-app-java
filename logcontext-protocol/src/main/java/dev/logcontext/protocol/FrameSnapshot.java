package dev.logcontext.protocol;

import java.util.Objects;

public record FrameSnapshot(String declaringClass, String methodName) {
    public FrameSnapshot {
        Objects.requireNonNull(declaringClass, "declaringClass");
        Objects.requireNonNull(methodName, "methodName");
        if (declaringClass.length() > 512 || methodName.length() > 256
                || !declaringClass.matches("[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*(?:\\.[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*)+")
                || !(methodName.matches("[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*")
                || methodName.equals("<init>") || methodName.equals("<clinit>"))) {
            throw new IllegalArgumentException("Invalid structural frame");
        }
    }
}
