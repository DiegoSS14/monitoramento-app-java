package dev.logcontext.monitor.application.ingestion;

import dev.logcontext.monitor.core.model.SourcePosition;
import dev.logcontext.monitor.core.model.StarterEventPosition;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Opaque deterministic identities; includes source coordinates, never log content. */
public final class EventReplayKeys {
    private EventReplayKeys() { }
    public static String files(SourcePosition p) {
        return hash("FILES", p.sourceId().toString(), Long.toString(p.sourceRevision()), p.fileIdentity(),
                Long.toString(p.generation()), Long.toString(p.startOffset()), Long.toString(p.endOffset()));
    }
    public static String starter(StarterEventPosition p) {
        return hash("STARTER", p.applicationId().toString(), p.instanceId().toString(), Long.toString(p.sequence()));
    }
    private static String hash(String... values) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String value : values) {
                byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
                digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array()); digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException("Replay key unavailable"); }
    }
}
