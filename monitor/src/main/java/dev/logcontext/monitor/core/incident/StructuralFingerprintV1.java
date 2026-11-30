package dev.logcontext.monitor.core.incident;

import dev.logcontext.monitor.core.model.ExceptionCause;
import dev.logcontext.monitor.core.model.Fingerprint;
import dev.logcontext.monitor.core.model.LogSeverity;
import dev.logcontext.monitor.core.model.ParsedLogEvent;
import dev.logcontext.monitor.core.model.StackFrame;
import dev.logcontext.monitor.core.port.FingerprintStrategy;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.UUID;
import javax.lang.model.SourceVersion;

/** Version 1 SHA-256 fingerprint over validated structural fields only. */
public final class StructuralFingerprintV1 implements FingerprintStrategy {
    private static final String INVALID = "<invalid>";
    private static final int MAX_CLASS_LENGTH = 1024;
    private static final int MAX_METHOD_LENGTH = 256;
    private static final int MAX_LOGGER_LENGTH = 512;

    @Override
    public int version() {
        return 1;
    }

    @Override
    public Fingerprint fingerprint(UUID applicationId, ParsedLogEvent event) {
        if (applicationId == null || event == null) throw new IllegalArgumentException("Invalid fingerprint input");

        ExceptionCause root = event.rootCause();
        StackFrame target = event.applicationFrame();
        boolean lowConfidence = false;
        if (!validFrame(target)) target = null;
        if (root != null && target == null) {
            target = firstValidFrame(root.frames());
            lowConfidence = true;
        }

        String rootClass = root == null ? null : validClass(root.exceptionClass()) ? root.exceptionClass() : INVALID;
        if (root == null) lowConfidence = true;
        if (target == null) lowConfidence = true;

        String logger = validLogger(event.logger()) ? event.logger() : INVALID;
        String severity = event.severity() == null ? INVALID : event.severity().name();

        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(256);
            DataOutputStream output = new DataOutputStream(bytes);
            writeString(output, "logcontext-fingerprint-v1");
            writeString(output, applicationId.toString());
            writeField(output, rootClass);
            boolean loggerFallback = root == null || target == null;
            output.writeBoolean(loggerFallback);
            if (loggerFallback) {
                writeString(output, logger);
                writeString(output, severity);
            }
            writeField(output, target == null ? null : validatedClass(target.declaringClass()));
            writeField(output, target == null ? null : validatedMethod(target.methodName()));
            output.flush();
            String hash = hex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
            return new Fingerprint(version(), hash, lowConfidence);
        } catch (IOException | NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("Fingerprint computation failed");
        }
    }

    private static StackFrame firstValidFrame(List<StackFrame> frames) {
        for (StackFrame frame : frames) if (validFrame(frame)) return frame;
        return null;
    }

    private static boolean validFrame(StackFrame frame) {
        return frame != null && validClass(frame.declaringClass()) && validMethod(frame.methodName());
    }

    private static boolean validLogger(String value) {
        return value != null && value.length() <= MAX_LOGGER_LENGTH && validClass(value);
    }

    private static String validatedClass(String value) { return validClass(value) ? value : INVALID; }
    private static String validatedMethod(String value) { return validMethod(value) ? value : INVALID; }

    private static boolean validClass(String value) {
        if (value == null || value.isBlank() || value.length() > MAX_CLASS_LENGTH) return false;
        String[] parts = value.split("\\.", -1);
        for (String part : parts) {
            String[] nested = part.split("\\$", -1);
            for (int index = 0; index < nested.length; index++) {
                String name = nested[index];
                boolean anonymousClassSuffix = index > 0 && name.matches("[0-9]+");
                if (!validClassIdentifier(name) && !anonymousClassSuffix) return false;
            }
        }
        return true;
    }

    private static boolean validClassIdentifier(String value) {
        return value != null && SourceVersion.isIdentifier(value) && !SourceVersion.isKeyword(value);
    }

    private static boolean validMethod(String value) {
        return value != null && value.length() <= MAX_METHOD_LENGTH
                && ("<init>".equals(value) || "<clinit>".equals(value) || validIdentifier(value));
    }

    private static boolean validIdentifier(String value) {
        if (value == null || value.isEmpty() || !SourceVersion.isIdentifier(value) || SourceVersion.isKeyword(value)) return false;
        int first = value.codePointAt(0);
        if (!Character.isJavaIdentifierStart(first)) return false;
        for (int offset = Character.charCount(first); offset < value.length();) {
            int codePoint = value.codePointAt(offset);
            if (!Character.isJavaIdentifierPart(codePoint)) return false;
            offset += Character.charCount(codePoint);
        }
        return true;
    }

    private static void writeString(DataOutputStream output, String value) throws IOException {
        byte[] encoded = value.getBytes(StandardCharsets.UTF_8);
        output.writeBoolean(true);
        output.writeInt(encoded.length);
        output.write(encoded);
    }

    private static void writeField(DataOutputStream output, String value) throws IOException {
        if (value == null) {
            output.writeBoolean(false);
        } else {
            writeString(output, value);
        }
    }

    private static String hex(byte[] digest) {
        char[] result = new char[digest.length * 2];
        char[] digits = "0123456789abcdef".toCharArray();
        for (int index = 0; index < digest.length; index++) {
            int value = digest[index] & 0xff;
            result[index * 2] = digits[value >>> 4];
            result[index * 2 + 1] = digits[value & 0x0f];
        }
        return new String(result);
    }
}
