package dev.logcontext.monitor.presentation;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HomeTemplateStructureTest {

    @Test
    void templatesUseEscapedTextAndLocalAccessibleShell() throws IOException {
        String home = readTemplate("templates/home.html");
        String layout = readTemplate("templates/fragments/layout.html");
        String header = readTemplate("templates/fragments/header.html");

        assertTrue(home.contains("fragments/layout :: layout(${pageTitle}, ~{::main})"));
        assertTrue(layout.contains("th:text=\"${pageTitle}\""));
        assertTrue(layout.contains("@{/css/app.css}"));
        assertTrue(layout.contains("@{/js/app.js}"));
        assertTrue(layout.contains("href=\"#conteudo\""));
        assertTrue(header.contains("th:href=\"@{/incidents}\""));
        assertTrue(home.contains("id=\"inicio\""));
        assertTrue(home.contains("id=\"sobre\""));
        assertFalse(home.contains("role=\"status\""));
        assertFalse(home.contains("aria-live=\"polite\""));
        assertTrue(home.contains("O cadastro de aplicações já está disponível."));
        assertTrue(home.contains("não inicia a leitura de logs"));
        assertFalse(home.contains("th:utext"));
        assertFalse(layout.contains("th:utext"));
        assertFalse(header.contains("th:utext"));
        assertFalse(home.contains("https://"));
        assertFalse(layout.contains("https://"));
        assertFalse(header.contains("https://"));
    }

    private static String readTemplate(String resourcePath) throws IOException {
        try (InputStream stream = HomeTemplateStructureTest.class.getClassLoader()
                .getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IOException("Template não encontrado: " + resourcePath);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
