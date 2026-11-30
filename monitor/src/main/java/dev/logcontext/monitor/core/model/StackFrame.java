package dev.logcontext.monitor.core.model;

public record StackFrame(String declaringClass, String methodName, Integer lineNumber,
                         boolean nativeMethod, boolean unknownSource) { }
