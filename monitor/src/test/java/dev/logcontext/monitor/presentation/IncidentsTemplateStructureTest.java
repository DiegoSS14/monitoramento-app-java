package dev.logcontext.monitor.presentation;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IncidentsTemplateStructureTest {

    @Test
    void listAndFragmentKeepFiltersSafeResultsAndDistinctEmptyStates() throws IOException {
        String list = readResource("templates/incidents/list.html");
        String fragment = readResource("templates/incidents/fragment.html");

        assertTrue(list.contains("fragments/layout :: layout('Monitoramento', ~{::main})"));
        assertTrue(list.contains("method=\"get\""));
        assertTrue(list.contains("name=\"applicationId\""));
        assertTrue(list.contains("th:selected=\"${targetApp.id == selectedApplicationId}\""));
        assertFalse(list.contains("th:each=\"application :"));
        assertTrue(list.contains("name=\"severity\""));
        assertTrue(list.contains("name=\"status\""));
        assertTrue(list.contains("name=\"from\""));
        assertTrue(list.contains("name=\"to\""));
        assertTrue(list.contains("@{/incidents(applicationId=${selectedApplicationId})}"));
        assertTrue(list.contains("Origem: arquivos"));
        assertTrue(list.contains("Origem: integração"));
        assertTrue(list.contains("não confirma que houve ingestão"));
        assertTrue(list.contains("sourceSummary.starterInstances"));
        assertTrue(list.contains("instance.instanceId"));
        assertTrue(list.contains("instance.port > 0"));
        assertTrue(list.contains("instance.connected"));
        assertTrue(list.contains("instance.lastReceivedAt"));
        assertTrue(list.contains("sourceSummary.starterConnectionState == 'WAITING'"));
        assertTrue(list.contains("sourceSummary.starterConnectionState == 'CONNECTED'"));
        assertTrue(list.contains("sourceSummary.starterConnectionState == 'OFFLINE'"));
        assertTrue(list.contains("sourceSummary.starterConnectionState == 'DISABLED'"));
        assertTrue(list.contains("sourceSummary.starterConnectionState == 'CONFIGURATION_REQUIRED'"));
        assertTrue(list.contains("sourceSummary.starterGap"));
        assertTrue(list.contains("buffer volátil ou de posição do cursor"));
        assertTrue(list.contains("não confirma a causa nem garante entrega"));
        assertFalse(list.contains("starterInstanceCount"));
        assertFalse(list.contains("starterLastReceivedAt"));
        assertTrue(list.lines().filter(line -> line.contains("th:disabled=\"${#lists.isEmpty(applications)}\"")).count() >= 5);
        assertTrue(list.contains("Nenhuma aplicação disponível"));
        assertTrue(list.contains("Adicionar aplicação"));
        assertTrue(list.contains("incidents/detail :: inspection"));
        assertTrue(list.contains("Mais filtros: período UTC"));
        assertTrue(list.contains("value=\"TRACE\""));
        assertTrue(list.contains("value=\"DEBUG\""));
        assertTrue(list.contains("value=\"INFO\""));
        assertTrue(list.contains("incidents/fragment :: results"));
        assertTrue(fragment.contains("id=\"incident-results\""));
        assertTrue(fragment.contains("${page.filteredTotal}"));
        assertTrue(fragment.contains("${page.applicationTotal}"));
        assertTrue(fragment.contains("page.applicationTotal == 0"));
        assertTrue(fragment.contains("page.filteredTotal == 0"));
        assertTrue(fragment.contains("@{/incidents(applicationId=${query.applicationId}"));
        assertTrue(fragment.contains("incidentId=${incident.id}"));
        assertTrue(fragment.contains("th:text=\"${incident.rootExceptionClass"));
        assertTrue(fragment.contains("incident.firstSeen"));
        assertTrue(fragment.contains("incident.lastSeen"));
        assertTrue(fragment.contains("Frame da aplicação não identificado."));
        assertTrue(fragment.contains("incident.fingerprint.lowConfidence()"));
        assertTrue(fragment.contains("entry.lastSample != null ? entry.lastSample : entry.firstSample"));
        assertTrue(fragment.contains("sample.policyVersion"));
        assertTrue(fragment.contains("sample.suppressionReasons"));
        assertTrue(fragment.contains("#sets.isEmpty(sample.flags)"));
        assertTrue(fragment.contains("#sets.isEmpty(sample.suppressionReasons)"));
        assertTrue(fragment.contains("TRUNCATED"));
        assertTrue(fragment.contains("SANITIZATION_FAILED"));
        assertFalse(fragment.contains("sourceSummary"));
        assertFalse(fragment.contains("th:utext"));
        assertFalse(list.contains("th:utext"));
    }

    @Test
    void detailPreservesStatusBindingCsrfSanitizedSamplesAndContextClipboardFallback() throws IOException {
        String detail = readResource("templates/incidents/detail.html");
        String script = readResource("static/js/incidents.js");

        assertTrue(detail.contains("method=\"post\""));
        assertTrue(detail.contains("@{/incidents/{id}/status(id=${incident.id})}"));
        assertTrue(detail.contains("${_csrf.parameterName}"));
        assertTrue(detail.contains("${_csrf.token}"));
        assertTrue(detail.contains("name=\"applicationId\""));
        assertTrue(detail.contains("name=\"expectedStatus\""));
        assertTrue(detail.contains("name=\"expectedOccurrenceCount\""));
        assertTrue(detail.contains("name=\"expectedLastSeen\""));
        assertTrue(detail.contains("statusConflictMessage"));
        assertTrue(detail.contains("aria-label=${integratedDetail ? 'Fechar inspeção'"));
        assertTrue(detail.contains("<svg th:if=\"${integratedDetail}\""));
        assertTrue(detail.contains("<span th:unless=\"${integratedDetail}\">Voltar aos incidentes</span>"));
        assertTrue(detail.contains("name=\"expectedOccurrenceCount\" th:value=\"${incident.occurrenceCount}\""));
        assertTrue(detail.contains("name=\"expectedLastSeen\" th:value=\"${incident.lastSeen}\""));
        assertTrue(detail.contains("name=\"statusFilter\""));
        assertTrue(detail.contains("name=\"status\""));
        assertTrue(detail.contains("sample.flags"));
        assertTrue(detail.contains("incident.lastSample != null ? incident.lastSample : incident.firstSample"));
        assertTrue(detail.contains("Causa raiz não extraída"));
        assertTrue(detail.contains("${incident.severity}"));
        assertTrue(detail.contains("sample.policyVersion"));
        assertTrue(detail.contains("th:text=\"${sample.stackTraceText}\""));
        assertTrue(detail.indexOf("Copiar contexto para IA") < detail.indexOf("Evidência sanitizada"));
        assertTrue(detail.contains("overflow-x-auto"));
        assertTrue(detail.contains("@{/incidents/{id}/context(id=${incident.id},applicationId=${selectedApplicationId})}"));
        assertTrue(detail.contains("data-context-textarea readonly"));
        assertFalse(detail.contains("th:utext"));

        assertTrue(script.contains("intervalMs = 3000"));
        assertTrue(script.contains("inFlight"));
        assertTrue(script.contains("document.hidden"));
        assertTrue(script.contains("/incidents/fragment"));
        assertTrue(script.contains("live.replaceWith"));
        assertTrue(script.contains("maxRetries = 5"));
        assertTrue(script.contains("hasTextSelectionInside"));
        assertTrue(script.contains("hasFocusedControlInside"));
        assertTrue(script.contains("document.addEventListener(\"selectionchange\""));
        assertFalse(script.contains("toggle.disabled"));
        assertTrue(script.contains("await navigator.clipboard.writeText(markdown)"));
        assertTrue(script.contains("markdown = await loadContext(copyButton.dataset.contextUrl)"));
        assertTrue(script.contains("if (!response.ok || !/^text"));
        assertTrue(script.contains("textarea.value = markdown"));
        assertTrue(script.contains("textarea.select()"));
        assertFalse(script.contains("localStorage"));
        assertFalse(script.contains("innerHTML"));
    }

    @Test
    void markdownPreviewUsesNativeDialogWithSafeAsyncLoadingAndCopyControls() throws IOException {
        String detail = readResource("templates/incidents/detail.html");
        String script = readResource("static/js/incidents.js");

        assertTrue(detail.contains("data-view-context aria-haspopup=\"dialog\""));
        assertTrue(detail.contains("<dialog id=\"context-markdown-modal\""));
        assertTrue(detail.contains("aria-labelledby=\"context-modal-title\""));
        assertTrue(detail.contains("data-close-context autofocus"));
        assertTrue(detail.contains("data-modal-textarea readonly"));
        assertTrue(detail.contains("data-modal-copy"));
        assertFalse(detail.contains("data-modal-select"));
        assertTrue(detail.contains("aria-label=\"Fechar modal\""));
        assertTrue(detail.contains("width=\"24\" height=\"24\""));
        assertTrue(detail.contains("aria-hidden=\"true\" focusable=\"false\""));
        assertTrue(detail.contains("<noscript>"));
        assertTrue(script.contains("modal.showModal()"));
        assertTrue(script.contains("modal.close()"));
        assertTrue(script.contains("pointerStartedOutside && isOutsideModal(event)"));
        assertTrue(script.contains("request.abort()"));
        assertTrue(script.contains("request !== current || !modal.open"));
        assertTrue(script.contains("trigger.focus({ preventScroll: true })"));
        assertTrue(script.contains("await navigator.clipboard.writeText(textarea.value)"));
        assertTrue(script.contains("cache: \"no-store\""));
        assertTrue(script.contains("redirect: \"error\""));
        assertTrue(script.contains("response.headers.get(\"Content-Type\")"));
    }

    private static String readResource(String path) throws IOException {
        try (InputStream stream = IncidentsTemplateStructureTest.class.getClassLoader().getResourceAsStream(path)) {
            if (stream == null) throw new IOException("Recurso não encontrado: " + path);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
