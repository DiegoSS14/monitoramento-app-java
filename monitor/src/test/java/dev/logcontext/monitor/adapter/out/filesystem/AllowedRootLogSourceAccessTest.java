package dev.logcontext.monitor.adapter.out.filesystem;

import dev.logcontext.monitor.application.target.TargetApplicationException;
import dev.logcontext.monitor.application.target.TargetErrorCode;
import dev.logcontext.monitor.config.MonitorProperties;
import dev.logcontext.monitor.core.model.SourceState;
import dev.logcontext.monitor.core.model.SourceType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.Assumptions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AllowedRootLogSourceAccessTest {
    @TempDir Path temp;
    private Path root;
    private AllowedRootLogSourceAccess access;

    @BeforeEach
    void setUp() throws IOException {
        root = Files.createDirectory(temp.resolve("allowed"));
        MonitorProperties properties = new MonitorProperties();
        MonitorProperties.AllowedRoot allowed = new MonitorProperties.AllowedRoot();
        allowed.setId("logs");
        allowed.setPath(root.toString());
        properties.setAllowedRoots(java.util.List.of(allowed));
        access = new AllowedRootLogSourceAccess(properties);
    }

    @Test
    void validatesRegularLogFileAndDirectoryAndMissingTarget() throws IOException {
        Files.createFile(root.resolve("service.LOG"));
        Files.createDirectory(root.resolve("archives"));
        assertThat(access.validate(SourceType.FILE, "logs", "service.LOG").state()).isEqualTo(SourceState.READY);
        assertThat(access.validate(SourceType.DIRECTORY, "logs", "archives").state()).isEqualTo(SourceState.READY);
        assertThat(access.validate(SourceType.FILE, "logs", "later.log").state()).isEqualTo(SourceState.WAITING_FILE);
    }

    @Test
    void allowedRootDisplayUsesSafeAliasWithoutHostPath() {
        var display = access.allowedRoots().getFirst().displayPath();
        assertThat(display).isEqualTo("Raiz configurada: logs");
        assertThat(display).doesNotContain(root.toString());
    }

    @Test
    void rejectsTraversalAbsoluteWrongExtensionWrongTypeAndRootPrefixSibling() throws IOException {
        Path sibling = temp.resolve("allowed-sibling");
        Files.createDirectory(sibling);
        Files.createFile(root.resolve("file.txt"));
        assertInvalid("../allowed-sibling/secret.log");
        assertInvalid(root.resolve("file.log").toString());
        assertInvalid("file.txt");
        assertThatThrownBy(() -> access.validate(SourceType.DIRECTORY, "logs", "file.txt"))
                .isInstanceOf(TargetApplicationException.class);
    }

    @Test
    void rejectsMissingFileWithInvalidExtensionInsteadOfWaiting() {
        assertThatThrownBy(() -> access.validate(SourceType.FILE, "logs", "missing.txt"))
                .isInstanceOfSatisfying(TargetApplicationException.class,
                        exception -> assertThat(exception.code()).isEqualTo(TargetErrorCode.INVALID_SOURCE));
    }

    @Test
    void rejectsSymbolicLinkFileWhenSupported() throws IOException {
        Path external = Files.createDirectory(temp.resolve("external"));
        Path outsideFile = Files.createFile(external.resolve("secret.log"));
        createSymbolicLinkOrSkip(root.resolve("linked.log"), outsideFile);
        assertInvalid("linked.log");
    }

    @Test
    void rejectsSymbolicLinkInAncestorWhenSupported() throws IOException {
        Path external = Files.createDirectory(temp.resolve("external"));
        createSymbolicLinkOrSkip(root.resolve("linked-dir"), external);
        assertInvalid("linked-dir/inside.log");
    }

    @Test
    void rejectsSymbolicLinkAsConfiguredRootWhenSupported() throws IOException {
        Path linkRoot = temp.resolve("root-link");
        createSymbolicLinkOrSkip(linkRoot, root);
        MonitorProperties properties = new MonitorProperties();
        MonitorProperties.AllowedRoot linked = new MonitorProperties.AllowedRoot();
        linked.setId("bad");
        linked.setPath(linkRoot.toString());
        properties.setAllowedRoots(java.util.List.of(linked));
        assertThatThrownBy(() -> new AllowedRootLogSourceAccess(properties).allowedRoots())
                .isInstanceOfSatisfying(TargetApplicationException.class,
                        exception -> assertThat(exception.code()).isEqualTo(TargetErrorCode.INVALID_ROOT));
    }

    private Path createSymbolicLinkOrSkip(Path link, Path target) throws IOException {
        try {
            return Files.createSymbolicLink(link, target);
        } catch (UnsupportedOperationException | IOException | SecurityException unavailable) {
            Assumptions.assumeTrue(false, "Symlink indisponível nesta plataforma/conta: "
                    + unavailable.getClass().getSimpleName());
            throw new AssertionError("Assumption deveria interromper o teste", unavailable);
        }
    }

    private void assertInvalid(String path) {
        assertThatThrownBy(() -> access.validate(SourceType.FILE, "logs", path))
                .isInstanceOfSatisfying(TargetApplicationException.class,
                        exception -> assertThat(exception.code()).isIn(TargetErrorCode.INVALID_SOURCE,
                                TargetErrorCode.INVALID_ROOT));
    }
}
