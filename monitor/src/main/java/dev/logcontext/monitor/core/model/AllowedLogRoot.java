package dev.logcontext.monitor.core.model;

import java.util.Objects;

/** Configuração de operador, exibida somente como referência de caminho do contêiner. */
public record AllowedLogRoot(String id, String displayPath) {
    public AllowedLogRoot {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(displayPath, "displayPath");
    }
}
