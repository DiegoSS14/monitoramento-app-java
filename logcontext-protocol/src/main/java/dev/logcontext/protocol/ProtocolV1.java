package dev.logcontext.protocol;

/** Wire-level limits shared by the monitor and the optional starter. */
public final class ProtocolV1 {
    public static final int SCHEMA_VERSION = 1;
    public static final String BASE_PATH = "/log-context/v1";
    public static final String CONSERVATIVE_POLICY = "conservative-v1";
    public static final String DETAILED_POLICY = "detailed-v1";
    public static final int MAX_EVENT_BYTES = 32 * 1024;
    public static final int MAX_MESSAGE_CHARS = 8 * 1024;
    public static final int MAX_CAUSES = 32;
    public static final int MAX_FRAMES_PER_CAUSE = 256;
    public static final int DEFAULT_BATCH_SIZE = 25;
    public static final int MAX_BATCH_SIZE = 100;
    public static final int MAX_HTTP_BODY_BYTES = 256 * 1024;

    private ProtocolV1() { }
}
