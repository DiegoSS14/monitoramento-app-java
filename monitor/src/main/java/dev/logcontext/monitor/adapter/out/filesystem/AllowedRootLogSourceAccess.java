package dev.logcontext.monitor.adapter.out.filesystem;

import dev.logcontext.monitor.application.target.TargetApplicationException;
import dev.logcontext.monitor.application.target.TargetErrorCode;
import dev.logcontext.monitor.config.MonitorProperties;
import dev.logcontext.monitor.core.model.AllowedLogRoot;
import dev.logcontext.monitor.core.model.SourceState;
import dev.logcontext.monitor.core.model.SourceType;
import dev.logcontext.monitor.core.port.LogSourceAccess;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import jakarta.annotation.PostConstruct;

/** Validação de caminhos; não abre nem enumera logs. Revalida a cada chamada. Não há SecureDirectoryStream
 * portável no provider suportado: permanece uma janela TOCTOU entre validação e uso futuro; consumidores deverão
 * revalidar imediatamente antes de abrir e negar qualquer mudança/instabilidade. */
@Component
public class AllowedRootLogSourceAccess implements LogSourceAccess {
    private final MonitorProperties properties;

    public AllowedRootLogSourceAccess(MonitorProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    void validateConfiguredRoots() {
        for (MonitorProperties.AllowedRoot root : roots()) validatedRoot(root);
    }

    @Override
    public List<AllowedLogRoot> allowedRoots() {
        List<AllowedLogRoot> result = new ArrayList<>();
        for (MonitorProperties.AllowedRoot root : roots()) {
            validatedRoot(root);
            result.add(new AllowedLogRoot(root.getId(), "Raiz configurada: " + root.getId()));
        }
        return List.copyOf(result);
    }

    @Override
    public SourceValidation validate(SourceType type, String rootId, String relativePath) {
        if (type == null || rootId == null || relativePath == null) throw failure(TargetErrorCode.INVALID_SOURCE);
        MonitorProperties.AllowedRoot configured = roots().stream().filter(root -> rootId.equals(root.getId()))
                .findFirst().orElseThrow(() -> failure(TargetErrorCode.INVALID_ROOT));
        Path root = validatedRoot(configured);
        Path relative = parseRelative(relativePath);
        if (type == SourceType.FILE && !relative.getFileName().toString()
                .toLowerCase(java.util.Locale.ROOT).endsWith(".log")) {
            throw failure(TargetErrorCode.INVALID_SOURCE);
        }
        Path candidate = root.resolve(relative).normalize();
        if (!candidate.startsWith(root)) throw failure(TargetErrorCode.INVALID_SOURCE);
        Path cursor = root;
        try {
            for (Path part : relative) {
                cursor = cursor.resolve(part);
                BasicFileAttributes attributes;
                try {
                    attributes = Files.readAttributes(cursor, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                } catch (java.nio.file.NoSuchFileException missing) {
                    return new SourceValidation(SourceState.WAITING_FILE);
                }
                if (attributes.isSymbolicLink() || (!cursor.equals(candidate) && !attributes.isDirectory())) {
                    throw failure(TargetErrorCode.INVALID_SOURCE);
                }
                if (!cursor.equals(candidate) && !cursor.toRealPath(LinkOption.NOFOLLOW_LINKS).startsWith(root)) {
                    throw failure(TargetErrorCode.INVALID_SOURCE);
                }
            }
            BasicFileAttributes attrs = Files.readAttributes(candidate, BasicFileAttributes.class,
                    LinkOption.NOFOLLOW_LINKS);
            if (attrs.isSymbolicLink()) throw failure(TargetErrorCode.INVALID_SOURCE);
            if (type == SourceType.FILE) {
                if (!attrs.isRegularFile()) throw failure(TargetErrorCode.INVALID_SOURCE);
            } else if (!attrs.isDirectory()) {
                throw failure(TargetErrorCode.INVALID_SOURCE);
            }
            if (!candidate.toRealPath(LinkOption.NOFOLLOW_LINKS).startsWith(root)) {
                throw failure(TargetErrorCode.INVALID_SOURCE);
            }
            return new SourceValidation(Files.isReadable(candidate) ? SourceState.READY : SourceState.UNREADABLE);
        } catch (TargetApplicationException exception) {
            throw exception;
        } catch (SecurityException exception) {
            return new SourceValidation(SourceState.UNREADABLE);
        } catch (java.nio.file.AccessDeniedException exception) {
            return new SourceValidation(SourceState.UNREADABLE);
        } catch (IOException | RuntimeException exception) {
            // Não propagar a exceção de filesystem: mensagens de sistema podem incluir caminhos locais.
            throw failure(TargetErrorCode.INVALID_SOURCE);
        }
    }

    private List<MonitorProperties.AllowedRoot> roots() {
        List<MonitorProperties.AllowedRoot> roots = properties.getAllowedRoots();
        if (roots == null) throw failure(TargetErrorCode.INVALID_ROOT);
        Set<String> ids = new HashSet<>();
        for (MonitorProperties.AllowedRoot root : roots) {
            if (root == null || root.getId() == null || !ids.add(root.getId())) throw failure(TargetErrorCode.INVALID_ROOT);
        }
        return roots;
    }

    private Path validatedRoot(MonitorProperties.AllowedRoot root) {
        try {
            Path configured = Path.of(root.getPath());
            if (!configured.isAbsolute() || !Files.isDirectory(configured, LinkOption.NOFOLLOW_LINKS)) {
                throw failure(TargetErrorCode.INVALID_ROOT);
            }
            Path absolute = configured.toAbsolutePath().normalize();
            Path component = absolute.getRoot();
            for (Path part : absolute) {
                component = component.resolve(part);
                if (Files.isSymbolicLink(component)) throw failure(TargetErrorCode.INVALID_ROOT);
            }
            // Componentes de symlink já foram vetados acima; obter canonical path normalizado para
            // não depender de comparação textual/case-sensitive do provider do Windows.
            Path real = configured.toRealPath();
            if (!Files.isDirectory(real, LinkOption.NOFOLLOW_LINKS)) {
                throw failure(TargetErrorCode.INVALID_ROOT);
            }
            return real;
        } catch (TargetApplicationException exception) {
            throw exception;
        } catch (IOException | RuntimeException exception) {
            throw failure(TargetErrorCode.INVALID_ROOT);
        }
    }

    private Path parseRelative(String value) {
        if (value.isBlank() || value.length() > 1024 || value.indexOf('\0') >= 0
                || value.startsWith("/") || value.startsWith("\\")
                || value.matches("^[A-Za-z]:.*")) throw failure(TargetErrorCode.INVALID_SOURCE);
        String[] segments = value.replace('\\', '/').split("/", -1);
        for (String segment : segments) {
            if (segment.equals("..")) throw failure(TargetErrorCode.INVALID_SOURCE);
        }
        Path path;
        try {
            path = Path.of(value);
        } catch (RuntimeException exception) {
            throw failure(TargetErrorCode.INVALID_SOURCE);
        }
        if (path.isAbsolute() || path.getNameCount() == 0) throw failure(TargetErrorCode.INVALID_SOURCE);
        return path.normalize();
    }

    private TargetApplicationException failure(TargetErrorCode code) {
        return new TargetApplicationException(code);
    }
}
