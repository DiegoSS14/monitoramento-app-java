package dev.logcontext.monitor.core.port;

import dev.logcontext.monitor.core.model.AllowedLogRoot;
import dev.logcontext.monitor.core.model.SourceState;
import dev.logcontext.monitor.core.model.SourceType;

import java.util.List;

/** Valida configuração de fontes sem expor NIO nem abrir/ler conteúdo de log. */
public interface LogSourceAccess {
    List<AllowedLogRoot> allowedRoots();

    SourceValidation validate(SourceType type, String rootId, String relativePath);

    record SourceValidation(SourceState state) {
    }
}
