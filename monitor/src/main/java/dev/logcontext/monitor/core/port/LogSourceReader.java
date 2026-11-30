package dev.logcontext.monitor.core.port;

import dev.logcontext.monitor.core.model.LogSource;
import java.io.IOException;
import java.util.List;

/** Filesystem boundary; implementations revalidate allowed-root membership on every open. */
public interface LogSourceReader {
    List<DiscoveredFile> discover(LogSource source) throws IOException;
    OpenFile open(LogSource source, DiscoveredFile file) throws IOException;
    record DiscoveredFile(String opaqueIdentity, String displayName, long size, Object providerKey) { }
    interface OpenFile extends AutoCloseable {
        int read(byte[] target, int offset, int length) throws IOException;
        void position(long byteOffset) throws IOException;
        long position() throws IOException;
        String opaqueIdentity();
        long size() throws IOException;
        @Override void close() throws IOException;
    }
}
