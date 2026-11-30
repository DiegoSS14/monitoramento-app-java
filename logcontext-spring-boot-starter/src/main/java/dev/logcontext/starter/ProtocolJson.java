package dev.logcontext.starter;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Collection;
import java.util.UUID;

/** Dedicated wire encoder: host ObjectMapper settings cannot enlarge or expose payloads. */
final class ProtocolJson {
    private ProtocolJson() { }

    static byte[] bytes(Object value) {
        StringBuilder output = new StringBuilder();
        write(value, output);
        return output.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void write(Object value, StringBuilder output) {
        if (value == null) output.append("null");
        else if (value instanceof String || value instanceof UUID || value instanceof Instant || value instanceof Enum<?>) {
            string(value.toString(), output);
        } else if (value instanceof Number || value instanceof Boolean) output.append(value);
        else if (value instanceof Collection<?> collection) {
            output.append('[');
            boolean first = true;
            for (Object item : collection) {
                if (!first) output.append(',');
                write(item, output);
                first = false;
            }
            output.append(']');
        } else if (value.getClass().isRecord() && value.getClass().getPackageName().equals("dev.logcontext.protocol")) {
            output.append('{');
            boolean first = true;
            for (RecordComponent component : value.getClass().getRecordComponents()) {
                if (!first) output.append(',');
                string(component.getName(), output);
                output.append(':');
                try {
                    write(component.getAccessor().invoke(value), output);
                } catch (IllegalAccessException | InvocationTargetException failure) {
                    throw new IllegalStateException("Protocol encoding failed");
                }
                first = false;
            }
            output.append('}');
        } else throw new IllegalArgumentException("Unsupported protocol type");
    }

    private static void string(String value, StringBuilder output) {
        output.append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character == '"' || character == '\\') output.append('\\').append(character);
            else if (character < 0x20) {
                output.append("\\u");
                String hex = Integer.toHexString(character);
                output.append("0".repeat(4 - hex.length())).append(hex);
            } else output.append(character);
        }
        output.append('"');
    }
}
