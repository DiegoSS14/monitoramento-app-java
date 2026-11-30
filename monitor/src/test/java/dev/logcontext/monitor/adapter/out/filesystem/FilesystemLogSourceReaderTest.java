package dev.logcontext.monitor.adapter.out.filesystem;

import dev.logcontext.monitor.config.MonitorProperties;
import dev.logcontext.monitor.core.model.InitialPosition;
import dev.logcontext.monitor.core.model.LogSource;
import dev.logcontext.monitor.core.model.SourceState;
import dev.logcontext.monitor.core.model.SourceType;
import dev.logcontext.monitor.core.port.LogSourceReader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FilesystemLogSourceReaderTest {
    @TempDir
    Path temporary;
    private Path root;
    private FilesystemLogSourceReader reader;

    @BeforeEach
    void setUp() throws IOException {
        root = Files.createDirectory(temporary.resolve("allowed-root"));
        MonitorProperties properties = new MonitorProperties();
        MonitorProperties.AllowedRoot allowedRoot = new MonitorProperties.AllowedRoot();
        allowedRoot.setId("test-root");
        allowedRoot.setPath(root.toString());
        properties.setAllowedRoots(List.of(allowedRoot));
        reader = new FilesystemLogSourceReader(new AllowedRootLogSourceAccess(properties), properties);
    }

    @Test
    void streamsAppendedUtf8AndSplitCrLfAsUnmodifiedBoundedBytes() throws Exception {
        Path file = Files.writeString(root.resolve("app.log"), "primeira\r", StandardCharsets.UTF_8);
        LogSource source = source(SourceType.FILE, "app.log");
        LogSourceReader.DiscoveredFile discovered = reader.discover(source).getFirst();

        try (LogSourceReader.OpenFile open = reader.open(source, discovered)) {
            byte[] buffer = new byte[70_000];
            int first = open.read(buffer, 0, buffer.length);
            assertThat(first).isEqualTo("primeira\r".getBytes(StandardCharsets.UTF_8).length);
            assertThat(open.read(buffer, 0, buffer.length)).isEqualTo(-1);

            byte[] unicodeAndRest = "☃漢🙂\r\nsegunda".getBytes(StandardCharsets.UTF_8);
            byte[] splitPrefix = Arrays.copyOf(unicodeAndRest, 2);
            byte[] appendedPrefix = new byte[1 + splitPrefix.length];
            appendedPrefix[0] = '\n';
            System.arraycopy(splitPrefix, 0, appendedPrefix, 1, splitPrefix.length);
            Files.write(file, appendedPrefix, StandardOpenOption.APPEND);
            byte[] read = new byte[64 * 1024];
            int count = open.read(read, 0, read.length);
            assertThat(count).isEqualTo(appendedPrefix.length);
            assertThat(Arrays.copyOf(read, count)).containsExactly(appendedPrefix);

            byte[] appendedRest = Arrays.copyOfRange(unicodeAndRest, splitPrefix.length, unicodeAndRest.length);
            Files.write(file, appendedRest, StandardOpenOption.APPEND);
            count = open.read(read, 0, read.length);
            assertThat(count).isEqualTo(appendedRest.length);
            assertThat(Arrays.copyOf(read, count)).containsExactly(appendedRest);
            assertThat(open.read(read, 0, read.length)).isEqualTo(-1);
        }
    }

    @Test
    void capsEachReadAt64KiB() throws Exception {
        byte[] content = new byte[70_000];
        Files.write(root.resolve("large.log"), content);
        LogSource source = source(SourceType.FILE, "large.log");
        try (LogSourceReader.OpenFile open = reader.open(source, reader.discover(source).getFirst())) {
            assertThat(open.read(new byte[70_000], 0, 70_000)).isEqualTo(64 * 1024);
            assertThat(open.read(new byte[70_000], 0, 70_000)).isEqualTo(70_000 - 64 * 1024);
        }
    }

    @Test
    void openFileExposesBoundedReadPositionSizeAndOpaqueIdentityWithoutWriting() throws Exception {
        Path path = Files.writeString(root.resolve("readonly.log"), "0123456789");
        LogSource source = source(SourceType.FILE, "readonly.log");
        LogSourceReader.DiscoveredFile discovered = reader.discover(source).getFirst();
        try (LogSourceReader.OpenFile open = reader.open(source, discovered)) {
            assertThat(open.opaqueIdentity()).isEqualTo(discovered.opaqueIdentity());
            assertThat(open.position()).isZero();
            open.position(4);
            assertThat(open.position()).isEqualTo(4);
            assertThat(open.size()).isEqualTo(10);
            byte[] bytes = new byte[3];
            assertThat(open.read(bytes, 0, bytes.length)).isEqualTo(3);
            assertThat(bytes).containsExactly((byte) '4', (byte) '5', (byte) '6');
        }
        assertThat(Files.readString(path)).isEqualTo("0123456789");
    }

    @Test
    void capsDirectoryDiscoveryAndDiscoversFilesAddedOnNextPollWithoutLeakingHostPath() throws Exception {
        Path directory = Files.createDirectory(root.resolve("service"));
        LogSource source = source(SourceType.DIRECTORY, "service");
        assertThat(reader.discover(source)).isEmpty();

        Files.createFile(directory.resolve("new.LOG"));
        Files.createFile(directory.resolve("ignored.txt"));
        assertThat(reader.discover(source)).singleElement().satisfies(discovered -> {
            assertThat(discovered.displayName()).isEqualTo("new.LOG");
            assertThat(discovered.opaqueIdentity()).doesNotContain(root.toString());
        });

        for (int index = 0; index < 105; index++) Files.createFile(directory.resolve("f-%03d.log".formatted(index)));
        assertThat(reader.discover(source)).hasSize(100);
    }

    @Test
    void rejectsStaleFileAfterRenameAndIdentitySeparatesSources() throws Exception {
        Path firstFile = Files.writeString(root.resolve("service.log"), "old");
        LogSource firstSource = source(SourceType.FILE, "service.log");
        LogSource secondSource = source(SourceType.FILE, "service.log");
        LogSourceReader.DiscoveredFile stale = reader.discover(firstSource).getFirst();
        String secondIdentity = reader.discover(secondSource).getFirst().opaqueIdentity();
        assertThat(stale.opaqueIdentity()).isNotEqualTo(secondIdentity);

        Files.move(firstFile, root.resolve("service.log.1"));
        assertThatThrownBy(() -> reader.open(firstSource, stale))
                .isInstanceOf(IOException.class)
                .hasMessage("Fonte de log indisponível ou alterada.");

        Files.writeString(root.resolve("service.log"), "new");
        assertThat(reader.discover(firstSource).getFirst().size()).isEqualTo(3);
    }

    @Test
    void identityIsOpaqueAndStableAcrossReaderRestartForSameFileKey() throws Exception {
        Files.writeString(root.resolve("stable.log"), "stable");
        LogSource source = source(SourceType.FILE, "stable.log");
        String first = reader.discover(source).getFirst().opaqueIdentity();
        BasicFileAttributes attrs = Files.readAttributes(root.resolve("stable.log"), BasicFileAttributes.class,
                LinkOption.NOFOLLOW_LINKS);
        if (attrs.fileKey() == null) return;

        reader = new FilesystemLogSourceReader(readerAccess(), propertiesForRoot());
        String restarted = reader.discover(source).getFirst().opaqueIdentity();
        assertThat(restarted).isEqualTo(first).doesNotContain(root.toString()).doesNotContain(attrs.fileKey().toString());
    }

    @Test
    void replacingFileAtSamePathCreatesNewIdentityWhenProviderFileKeyChanges() throws Exception {
        Path original = Files.writeString(root.resolve("rotated.log"), "old");
        LogSource source = source(SourceType.FILE, "rotated.log");
        LogSourceReader.DiscoveredFile old = reader.discover(source).getFirst();
        Files.move(original, root.resolve("rotated.log.1"));
        Files.writeString(root.resolve("rotated.log"), "new-content");
        LogSourceReader.DiscoveredFile current = reader.discover(source).getFirst();
        BasicFileAttributes before = Files.readAttributes(root.resolve("rotated.log.1"), BasicFileAttributes.class,
                LinkOption.NOFOLLOW_LINKS);
        BasicFileAttributes after = Files.readAttributes(root.resolve("rotated.log"), BasicFileAttributes.class,
                LinkOption.NOFOLLOW_LINKS);
        boolean replacementDistinguished = !before.creationTime().equals(after.creationTime())
                || (before.fileKey() != null && after.fileKey() != null && !before.fileKey().equals(after.fileKey()));
        if (replacementDistinguished) {
            assertThat(current.opaqueIdentity()).isNotEqualTo(old.opaqueIdentity());
            assertThatThrownBy(() -> reader.open(source, old)).isInstanceOf(IOException.class)
                    .hasMessage("Fonte de log indisponível ou alterada.");
        }
    }

    @Test
    void alreadyOpenedDescriptorCanDrainRenamedFileWhileNewPathGetsNewToken() throws Exception {
        Path original = Files.writeString(root.resolve("active.log"), "old-data");
        LogSource source = source(SourceType.FILE, "active.log");
        LogSourceReader.DiscoveredFile oldToken = reader.discover(source).getFirst();
        try (LogSourceReader.OpenFile oldHandle = reader.open(source, oldToken)) {
            Path rotated = root.resolve("active.log.1");
            try {
                Files.move(original, rotated);
            } catch (IOException | SecurityException unavailableWhileOpen) {
                Assumptions.assumeTrue(false,
                        "Provider não permite rename com descritor aberto: " + unavailableWhileOpen.getClass().getSimpleName());
            }
            Files.writeString(original, "new-data");
            byte[] appended = "-tail".getBytes(StandardCharsets.UTF_8);
            Files.write(rotated, appended, StandardOpenOption.APPEND);
            byte[] buffer = new byte[64];
            assertThat(oldHandle.read(buffer, 0, buffer.length)).isEqualTo(13);
            assertThat(Arrays.copyOf(buffer, 8)).containsExactly("old-data".getBytes(StandardCharsets.UTF_8));
            assertThat(Arrays.copyOfRange(buffer, 8, 13)).containsExactly(appended);
            assertThat(oldHandle.read(buffer, 0, buffer.length)).isEqualTo(-1);

            LogSourceReader.DiscoveredFile newToken = reader.discover(source).getFirst();
            assertThat(newToken.size()).isEqualTo(8);
            BasicFileAttributes oldAttrs = Files.readAttributes(rotated, BasicFileAttributes.class,
                    LinkOption.NOFOLLOW_LINKS);
            BasicFileAttributes newAttrs = Files.readAttributes(original, BasicFileAttributes.class,
                    LinkOption.NOFOLLOW_LINKS);
            if (oldAttrs.fileKey() != null && newAttrs.fileKey() != null
                    && !oldAttrs.fileKey().equals(newAttrs.fileKey())) {
                assertThat(newToken.opaqueIdentity()).isNotEqualTo(oldToken.opaqueIdentity());
            }
        }
    }

    @Test
    void directoryDiscoveryIgnoresDirectoriesAndSymlinksAndReturnsFirstHundredNames() throws Exception {
        Path directory = Files.createDirectory(root.resolve("logs"));
        Files.createDirectory(directory.resolve("nested.log"));
        Path outside = Files.writeString(temporary.resolve("outside.log"), "secret");
        try {
            Files.createSymbolicLink(directory.resolve("link.log"), outside);
        } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
            Assumptions.assumeTrue(false,
                    "Symlink indisponível nesta plataforma/conta: " + unavailable.getClass().getSimpleName());
        }
        for (int index = 99; index >= 0; index--) Files.createFile(directory.resolve("f-%03d.log".formatted(index)));
        LogSource source = source(SourceType.DIRECTORY, "logs");
        List<LogSourceReader.DiscoveredFile> discovered = reader.discover(source);
        assertThat(discovered).hasSize(100);
        assertThat(discovered).extracting(LogSourceReader.DiscoveredFile::displayName)
                .doesNotContain("nested.log", "link.log")
                .containsSubsequence("f-000.log", "f-099.log");
    }

    @Test
    void directoryDiscoveryReturnsSafeFailureWhenDirectoryIsReplacedDuringEnumeration() throws Exception {
        Files.createDirectory(root.resolve("unstable"));
        LogSource source = source(SourceType.DIRECTORY, "unstable");
        try {
            Files.delete(root.resolve("unstable"));
            Files.createSymbolicLink(root.resolve("unstable"), temporary);
        } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
            Assumptions.assumeTrue(false,
                    "Symlink indisponível nesta plataforma/conta: " + unavailable.getClass().getSimpleName());
        }
        assertThatThrownBy(() -> reader.discover(source)).isInstanceOf(IOException.class)
                .hasMessage("Fonte de log indisponível ou alterada.")
                .hasMessageNotContaining(root.toString());
    }

    @Test
    void missingConfiguredFileWaitsForAppearanceAndDirectorySourceMustBeDirectory() throws Exception {
        LogSource missing = source(SourceType.FILE, "missing.log");
        assertThat(reader.discover(missing)).isEmpty();

        Files.writeString(root.resolve("not-a-directory"), "x");
        LogSource wrongKind = source(SourceType.DIRECTORY, "not-a-directory");
        assertThatThrownBy(() -> reader.discover(wrongKind)).isInstanceOf(IOException.class)
                .hasMessage("Fonte de log indisponível ou alterada.");
    }

    @Test
    void copytruncateCanBeObservedByComparingSizeButOpenHandleCannotRewind() throws Exception {
        Path file = Files.writeString(root.resolve("copy.log"), "0123456789");
        LogSource source = source(SourceType.FILE, "copy.log");
        LogSourceReader.DiscoveredFile discovered = reader.discover(source).getFirst();
        try (LogSourceReader.OpenFile open = reader.open(source, discovered)) {
            byte[] bytes = new byte[10];
            assertThat(open.read(bytes, 0, bytes.length)).isEqualTo(10);
            Files.writeString(file, "x", StandardOpenOption.TRUNCATE_EXISTING);
            assertThat(open.size()).isEqualTo(1);
            assertThat(open.read(bytes, 0, bytes.length)).isEqualTo(-1);
        }
        LogSourceReader.DiscoveredFile afterTruncate = reader.discover(source).getFirst();
        assertThat(afterTruncate.opaqueIdentity()).isEqualTo(discovered.opaqueIdentity());
        try (LogSourceReader.OpenFile reopened = reader.open(source, afterTruncate)) {
            byte[] bytes = new byte[8];
            assertThat(reopened.read(bytes, 0, bytes.length)).isEqualTo(1);
            assertThat(bytes[0]).isEqualTo((byte) 'x');
        }
    }

    @Test
    void revalidatesAndRefusesSymlinkAtOpen() throws Exception {
        Path outside = Files.createDirectory(temporary.resolve("outside"));
        Path file = Files.writeString(root.resolve("linked.log"), "safe");
        LogSource source = source(SourceType.FILE, "linked.log");
        LogSourceReader.DiscoveredFile discovered = reader.discover(source).getFirst();
        Files.delete(file);
        try {
            Files.createSymbolicLink(file, outside.resolve("secret.log"));
        } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
            Assumptions.assumeTrue(false,
                    "Symlink indisponível nesta plataforma/conta: " + unavailable.getClass().getSimpleName());
        }
        assertThatThrownBy(() -> reader.open(source, discovered)).isInstanceOf(IOException.class)
                .hasMessage("Fonte de log indisponível ou alterada.")
                .hasMessageNotContaining(root.toString())
                .hasMessageNotContaining(outside.toString());
    }

    private LogSource source(SourceType type, String relativePath) {
        return new LogSource(UUID.randomUUID(), UUID.randomUUID(), type, "test-root", relativePath,
                InitialPosition.BEGINNING, SourceState.READY, true, 1);
    }

    private MonitorProperties propertiesForRoot() {
        MonitorProperties properties = new MonitorProperties();
        MonitorProperties.AllowedRoot allowedRoot = new MonitorProperties.AllowedRoot();
        allowedRoot.setId("test-root");
        allowedRoot.setPath(root.toString());
        properties.setAllowedRoots(List.of(allowedRoot));
        return properties;
    }

    private AllowedRootLogSourceAccess readerAccess() {
        return new AllowedRootLogSourceAccess(propertiesForRoot());
    }
}
