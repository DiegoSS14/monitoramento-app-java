package dev.logcontext.monitor.adapter.out.filesystem;

import dev.logcontext.monitor.config.MonitorProperties;
import dev.logcontext.monitor.core.model.LogSource;
import dev.logcontext.monitor.core.model.SourceState;
import dev.logcontext.monitor.core.model.SourceType;
import dev.logcontext.monitor.core.port.LogSourceAccess;
import dev.logcontext.monitor.core.port.LogSourceReader;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/** Read-only bounded byte reader for configured log sources; it never interprets or stores log content. */
@Component
public class FilesystemLogSourceReader implements LogSourceReader {
    private static final int MAX_DISCOVERED_FILES = 100;
    private static final int MAX_READ_BYTES = 64 * 1024;
    private static final String SAFE_FAILURE = "Fonte de log indisponível ou alterada.";
    private static final Set<OpenOption> READ_NOFOLLOW = Set.of(StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);

    private final LogSourceAccess sourceAccess;
    private final MonitorProperties properties;

    public FilesystemLogSourceReader(LogSourceAccess sourceAccess, MonitorProperties properties) {
        this.sourceAccess = sourceAccess;
        this.properties = properties;
    }

    @Override
    public List<DiscoveredFile> discover(LogSource source) throws IOException {
        try {
            LogSourceAccess.SourceValidation validation = sourceAccess.validate(
                    source.type(), source.rootId(), source.relativePath());
            if (validation.state() == SourceState.WAITING_FILE) return List.of();
            if (validation.state() != SourceState.READY) throw safeFailure();
            Path configuredPath = resolveFromRoot(source.rootId(), source.relativePath());
            if (source.type() == SourceType.FILE) {
                DiscoveredFile file = discovered(source, configuredPath, source.relativePath());
                return List.of(file);
            }
            Path validatedDirectory = validatedPath(SourceType.DIRECTORY, source.rootId(), source.relativePath());
            if (!validatedDirectory.equals(configuredPath)) throw safeFailure();
            BasicFileAttributes directoryBefore = attributes(validatedDirectory);
            if (!directoryBefore.isDirectory() || directoryBefore.isSymbolicLink()) throw safeFailure();
            TreeSet<Path> candidates = new TreeSet<>(Comparator.comparing(path -> path.getFileName().toString()));
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(validatedDirectory)) {
                for (Path entry : entries) {
                    String name = entry.getFileName().toString();
                    if (!isLogFile(name)) continue;
                    try {
                        String relative = source.relativePath() + "/" + name;
                        Path validatedEntry = validatedPath(SourceType.FILE, source.rootId(), relative);
                        if (!validatedEntry.equals(entry)) continue;
                        BasicFileAttributes attrs = attributes(validatedEntry);
                        if (!attrs.isRegularFile() || attrs.isSymbolicLink()) continue;
                    } catch (IOException | RuntimeException changedOrUnreadable) {
                        // Entries can disappear or change while enumerating; only stable regular files
                        // are candidates. Provider messages can contain host paths, so ignore them.
                        continue;
                    }
                    candidates.add(entry);
                    if (candidates.size() > MAX_DISCOVERED_FILES) candidates.pollLast();
                }
            }
            Path directoryAfterPath = validatedPath(SourceType.DIRECTORY, source.rootId(), source.relativePath());
            Path directoryAfter = resolveFromRoot(source.rootId(), source.relativePath());
            if (!directoryAfterPath.equals(directoryAfter)) throw safeFailure();
            BasicFileAttributes directoryAfterAttributes = attributes(directoryAfterPath);
            if (!directoryAfterPath.equals(validatedDirectory) || !directoryAfterAttributes.isDirectory()
                    || directoryAfterAttributes.isSymbolicLink()
                    || !Objects.equals(directoryBefore.fileKey(), directoryAfterAttributes.fileKey())
                    || !directoryBefore.creationTime().equals(directoryAfterAttributes.creationTime())) {
                throw safeFailure();
            }
            List<DiscoveredFile> discovered = new ArrayList<>(candidates.size());
            for (Path candidate : candidates) {
                String relative = source.relativePath() + "/" + candidate.getFileName();
                try {
                    Path validated = validatedPath(SourceType.FILE, source.rootId(), relative);
                    BasicFileAttributes attrs = regularFileAttributes(validated);
                    discovered.add(toDiscovered(source, relative, candidate.getFileName().toString(), attrs));
                } catch (IOException | RuntimeException changedOrUnreadable) {
                    // A candidate may have been replaced after enumeration. It is omitted now and
                    // will be reconsidered on the next poll after full path validation.
                }
            }
            return List.copyOf(discovered);
        } catch (IOException | RuntimeException failure) {
            throw safeFailure();
        }
    }

    @Override
    public OpenFile open(LogSource source, DiscoveredFile file) throws IOException {
        if (file == null || !(file.providerKey() instanceof FileToken token) || !token.belongsTo(source)) {
            throw safeFailure();
        }
        SeekableByteChannel channel = null;
        try {
            String relative = token.relativePath();
            Path candidate = resolveFromRoot(source.rootId(), relative);
            Path validated = validatedPath(SourceType.FILE, source.rootId(), relative);
            if (!validated.equals(candidate)) throw safeFailure();
            BasicFileAttributes before = regularFileAttributes(validated);
            if (!token.matches(source, relative, before)) throw safeFailure();

            // NOFOLLOW_LINKS rejects a replacement of the final component after validation. Parent
            // components are revalidated both before and after open; providers without secure directory
            // handles retain a small documented TOCTOU window between those checks.
            channel = Files.newByteChannel(validated, READ_NOFOLLOW);
            Path afterPath = validatedPath(SourceType.FILE, source.rootId(), relative);
            BasicFileAttributes after = regularFileAttributes(afterPath);
            if (!token.matches(source, relative, after)
                    || !Objects.equals(before.fileKey(), after.fileKey())) {
                throw safeFailure();
            }
            SeekableByteChannel opened = channel;
            channel = null;
            return new BoundedOpenFile(opened, token.identity());
        } catch (IOException | RuntimeException failure) {
            if (channel != null) closeQuietly(channel);
            throw safeFailure();
        }
    }

    private DiscoveredFile discovered(LogSource source, Path path, String relative) throws IOException {
        BasicFileAttributes attrs = regularFileAttributes(path);
        String name = Path.of(relative).getFileName().toString();
        return toDiscovered(source, relative, name, attrs);
    }

    private DiscoveredFile toDiscovered(LogSource source, String relative, String displayName,
                                        BasicFileAttributes attrs) {
        String identity = identity(source, relative, attrs);
        return new DiscoveredFile(identity, displayName, attrs.size(),
                new FileToken(source.id(), source.revision(), source.rootId(), source.type(), relative, identity,
                        attrs.creationTime(), attrs.fileKey()));
    }

    private Path validatedPath(SourceType type, String rootId, String relative) throws IOException {
        LogSourceAccess.SourceValidation validation = sourceAccess.validate(type, rootId, relative);
        if (validation.state() != SourceState.READY) throw safeFailure();
        return resolveFromRoot(rootId, relative);
    }

    private Path resolveFromRoot(String rootId, String relative) throws IOException {
        MonitorProperties.AllowedRoot root = properties.getAllowedRoots().stream()
                .filter(candidate -> rootId.equals(candidate.getId())).findFirst().orElse(null);
        if (root == null) throw safeFailure();
        Path base = Path.of(root.getPath()).toRealPath();
        Path result = base.resolve(Path.of(relative)).normalize();
        if (!result.startsWith(base)) throw safeFailure();
        return result;
    }

    private BasicFileAttributes regularFileAttributes(Path path) throws IOException {
        BasicFileAttributes attrs = attributes(path);
        if (!attrs.isRegularFile() || attrs.isSymbolicLink()) throw safeFailure();
        return attrs;
    }

    private BasicFileAttributes attributes(Path path) throws IOException {
        return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    }

    private String identity(LogSource source, String relative, BasicFileAttributes attributes) {
        Object fileKey = attributes.fileKey();
        if (fileKey != null) {
            // Do not stringify provider file keys: some providers include the pathname in toString().
            // The provider hash is a compact opaque discriminator and is commonly stable for a
            // persistent file key across process restarts. Equality is still checked on every open.
            return "k:" + sha256(source.id() + "\u0000" + source.revision()
                    + "\u0000key\u0000" + fileKey.getClass().getName()
                    + "\u0000" + fileKey.hashCode());
        }
        // Some providers have no fileKey. Use only configured, root-relative material (never the
        // canonical/host path) and creation time, making the fallback reproducible after restart.
        // Replacement detection is inherently weaker on those providers when creation time is
        // coarse or reused; open still compares every available attribute before/after opening.
        return "f:" + sha256(source.id() + "\u0000" + source.revision() + "\u0000"
                + source.rootId() + "\u0000fallback\u0000" + relative + "\u0000"
                + attributes.creationTime());
    }

    private boolean isLogFile(String name) {
        return name.toLowerCase(Locale.ROOT).endsWith(".log");
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 indisponível.");
        }
    }

    private IOException safeFailure() {
        return new IOException(SAFE_FAILURE);
    }

    private void closeQuietly(SeekableByteChannel channel) {
        try {
            channel.close();
        } catch (IOException ignored) {
            // Deliberately discard provider messages which can contain host paths.
        }
    }

    private final class FileToken {
        private final UUID sourceId;
        private final long revision;
        private final String rootId;
        private final SourceType sourceType;
        private final String relativePath;
        private final String identity;
        private final FileTime creationTime;
        private final Object fileKey;

        private FileToken(UUID sourceId, long revision, String rootId, SourceType sourceType,
                          String relativePath, String identity, FileTime creationTime, Object fileKey) {
            this.sourceId = sourceId;
            this.revision = revision;
            this.rootId = rootId;
            this.sourceType = sourceType;
            this.relativePath = relativePath;
            this.identity = identity;
            this.creationTime = creationTime;
            this.fileKey = fileKey;
        }

        boolean belongsTo(LogSource source) {
            if (!sourceId.equals(source.id()) || revision != source.revision()
                    || !rootId.equals(source.rootId()) || sourceType != source.type()) return false;
            return source.type() == SourceType.FILE
                    ? relativePath.equals(source.relativePath())
                    : relativePath.startsWith(source.relativePath() + "/");
        }

        String relativePath() {
            return relativePath;
        }

        String identity() {
            return identity;
        }

        boolean matches(LogSource source, String path, BasicFileAttributes attributes) {
            return belongsTo(source) && relativePath.equals(path)
                    && creationTime.equals(attributes.creationTime())
                    && Objects.equals(fileKey, attributes.fileKey())
                    && identity.equals(FilesystemLogSourceReader.this.identity(source, path, attributes));
        }

        @Override
        public String toString() {
            return "FileToken[opaque]";
        }
    }

    private static final class BoundedOpenFile implements OpenFile {
        private final SeekableByteChannel channel;
        private final String identity;

        private BoundedOpenFile(SeekableByteChannel channel, String identity) {
            this.channel = channel;
            this.identity = identity;
        }

        @Override
        public synchronized int read(byte[] target, int offset, int length) throws IOException {
            if (target == null) throw new NullPointerException("target");
            if (offset < 0 || length < 0 || length > target.length - offset) throw new IndexOutOfBoundsException();
            if (length == 0) return 0;
            try {
                ByteBuffer buffer = ByteBuffer.wrap(target, offset, Math.min(length, MAX_READ_BYTES));
                return channel.read(buffer);
            } catch (IOException failure) {
                throw new IOException(SAFE_FAILURE);
            }
        }

        @Override public synchronized void position(long byteOffset) throws IOException {
            if (byteOffset < 0) throw new IOException(SAFE_FAILURE);
            try { channel.position(byteOffset); } catch (IOException failure) { throw new IOException(SAFE_FAILURE); }
        }

        @Override public synchronized long position() throws IOException {
            try { return channel.position(); } catch (IOException failure) { throw new IOException(SAFE_FAILURE); }
        }

        @Override
        public String opaqueIdentity() {
            return identity;
        }

        @Override
        public synchronized long size() throws IOException {
            try {
                return channel.size();
            } catch (IOException failure) {
                throw new IOException(SAFE_FAILURE);
            }
        }

        @Override
        public synchronized void close() throws IOException {
            try {
                channel.close();
            } catch (IOException failure) {
                throw new IOException(SAFE_FAILURE);
            }
        }
    }

}
