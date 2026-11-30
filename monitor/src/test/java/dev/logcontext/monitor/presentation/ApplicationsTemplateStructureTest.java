package dev.logcontext.monitor.presentation;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplicationsTemplateStructureTest {

    @Test
    void applicationPagesKeepBindingSecurityAccessibleContentAndSafeRendering() throws IOException {
        String list = readTemplate("templates/applications/list.html");
        String connect = readTemplate("templates/applications/connect.html");
        String form = readTemplate("templates/applications/form.html");
        String home = readTemplate("templates/home.html");
        String header = readTemplate("templates/fragments/header.html");

        assertTrue(list.contains("fragments/layout :: layout('Aplicações', ~{::main})"));
        assertTrue(list.contains("${applications}"));
        assertTrue(list.contains("${integratedApplications}"));
        assertTrue(list.contains("selectedApplicationId"));
        assertTrue(list.contains("Conectar aplicação"));
        assertTrue(list.contains("Adicione a dependência à sua aplicação Spring Boot. Ela aparecerá aqui quando iniciar."));
        assertTrue(list.contains("Arquivo de log (avançado)"));
        assertTrue(list.contains("Aguardando conexão"));
        assertTrue(list.contains("Conectada"));
        assertTrue(list.contains("Sem conexão"));
        assertTrue(list.contains("Desabilitada"));
        assertTrue(list.contains("integratedApp.enabled ? '' : 'application-inactive '"));
        assertTrue(list.contains("targetApp.enabled ? '' : 'application-inactive '"));
        assertTrue(list.contains("Inativa · monitoramento pausado"));
        assertTrue(list.contains("applicationStateMessage"));
        assertTrue(list.contains("A integração enviou presença recente. Isso não confirma que eventos foram analisados ou que incidentes foram ingeridos."));
        assertTrue(list.contains("monitor.allowed-roots"));
        assertTrue(list.contains("th:each=\"integratedApp : ${integratedApplications}\""));
        assertFalse(list.contains("th:each=\"application :"));
        assertTrue(list.contains("<details"));
        assertTrue(list.contains("Detalhes técnicos"));
        assertTrue(list.indexOf("<details") < list.indexOf("${integratedApp.applicationKey}"));
        assertFalse(list.contains("connectionState.name()"));
        assertFalse(list.contains("#strings.matches"));
        assertTrue(list.contains("${integratedApp.connectionState == 'CONNECTED'}"));
        assertTrue(list.contains("${integratedApp.connectionState == 'CONFIGURATION_REQUIRED'}"));
        assertTrue(list.contains("${instance.connectionState == 'CONFIGURATION_REQUIRED'}"));
        assertTrue(list.contains("${instance.connectionState == 'CONNECTED'}"));
        assertTrue(list.contains("th:text=\"${instance.port}\""));
        assertFalse(list.contains("instance.advertisedBaseUrl"));
        assertTrue(list.contains("@{/incidents(applicationId=${integratedApp.id})}"));
        assertTrue(list.contains("@{/applications/integrated/{id}/edit(id=${integratedApp.id})}"));
        assertTrue(list.contains("@{/applications/integrated/{id}/enabled(id=${integratedApp.id})}"));
        assertTrue(list.contains("th:value=\"${integratedApp.version}\""));
        assertTrue(list.contains("@{/applications/new}"));
        assertTrue(list.contains("@{/incidents(applicationId=${targetApp.id})}"));
        assertTrue(list.contains("@{/applications/{id}/edit(id=${targetApp.id})}"));
        assertTrue(list.contains("@{/applications/{id}/enabled(id=${targetApp.id})}"));
        assertTrue(list.contains("${_csrf.parameterName}"));
        assertTrue(list.contains("${_csrf.token}"));
        assertTrue(list.contains("name=\"enabled\""));
        assertTrue(list.contains("name=\"expectedVersion\""));
        assertTrue(list.contains("READY"));
        assertTrue(list.contains("WAITING_FILE"));
        assertTrue(list.contains("UNREADABLE"));
        assertTrue(list.contains("th:each=\"targetApp : ${applications}\""));
        assertTrue(list.contains("th:text=\"${targetApp.name}\""));
        assertTrue(list.contains("th:text=\"${targetApp.basePackage}\""));
        assertFalse(list.contains("th:each=\"application :"));
        assertFalse(list.contains("${application."));
        assertTrue(list.contains("th:text=\"${source.relativePath}\""));
        assertTrue(list.contains("th:text=\"${source.rootId}\""));
        assertTrue(list.contains("aria-label=${'Ver incidentes de ' + targetApp.name}"));
        assertTrue(list.contains("Identificador da raiz:"));
        assertFalse(list.contains("${root.displayPath}"));
        assertFalse(list.contains("delete"));

        assertTrue(form.contains("th:object=\"${applicationForm}\""));
        assertTrue(form.contains("*{sources[__${sourceStat.index}__].type}"));
        assertTrue(form.contains("*{sources[__${sourceStat.index}__].rootId}"));
        assertTrue(form.contains("*{sources[__${sourceStat.index}__].relativePath}"));
        assertTrue(form.contains("*{sources[__${sourceStat.index}__].initialPosition}"));
        assertTrue(form.contains("*{sources[__${sourceStat.index}__].initialPositionExplicit}"));
        assertTrue(form.contains("name=\"sources[0].type\""));
        assertTrue(form.contains("name=\"sources[0].rootId\""));
        assertTrue(form.contains("name=\"sources[0].relativePath\""));
        assertTrue(form.contains("name=\"sources[0].initialPosition\""));
        assertTrue(form.contains("name=\"sources[0].initialPositionExplicit\""));
        assertTrue(form.contains("th:field=\"*{name}\""));
        assertTrue(form.contains("th:field=\"*{basePackage}\""));
        assertTrue(form.contains("th:field=\"*{parserId}\""));
        assertTrue(form.contains("th:field=\"*{version}\""));
        assertTrue(form.contains("th:errors"));
        assertTrue(form.contains("th:errors=\"*{name}\""));
        assertTrue(form.contains("th:errors=\"*{basePackage}\""));
        assertTrue(form.contains("th:errors=\"*{parserId}\""));
        assertTrue(form.contains("aria-invalid"));
        assertTrue(form.contains("aria-describedby"));
        assertTrue(form.contains("#fields.hasGlobalErrors()"));
        assertTrue(form.contains("#fields.hasErrors('sources[' + sourceStat.index + '].relativePath')"));
        assertTrue(form.contains("#fields.hasErrors('sources[' + sourceStat.index + '].type')"));
        assertTrue(form.contains("#fields.hasErrors('sources[' + sourceStat.index + '].rootId')"));
        assertTrue(form.contains("or #fields.hasErrors('sources[' + sourceStat.index + '].relativePath')"));
        assertTrue(form.contains("th:errors=\"*{sources[__${sourceStat.index}__].type}\""));
        assertTrue(form.contains("th:errors=\"*{sources[__${sourceStat.index}__].rootId}\""));
        assertTrue(form.contains("th:errors=\"*{sources[__${sourceStat.index}__].relativePath}\""));
        assertTrue(form.contains("aria-describedby=${#fields.hasErrors('sources[' + sourceStat.index + '].type') ? 'source-' + sourceStat.index + '-type-help source-' + sourceStat.index + '-type-error'"));
        assertTrue(form.contains("aria-describedby=${#fields.hasErrors('sources[' + sourceStat.index + '].rootId') ? 'source-' + sourceStat.index + '-root-help source-' + sourceStat.index + '-root-error'"));
        assertTrue(form.contains("aria-describedby=${#fields.hasErrors('sources[' + sourceStat.index + '].relativePath') ? 'source-' + sourceStat.index + '-path-help source-' + sourceStat.index + '-path-error'"));
        assertTrue(form.contains("th:text=\"${root.id}\""));
        assertFalse(form.contains("${root.displayPath}"));
        assertTrue(form.contains("O caminho real configurado pelo operador não é exposto"));
        assertFalse(form.contains("solicite essa configuração ao operador"));
        assertFalse(form.contains("Solicite ao operador"));
        assertTrue(form.contains("Configure monitor.allowed-roots"));
        assertTrue(form.contains("MONITOR_ALLOWEDROOTS_0_ID"));
        assertTrue(form.contains("MONITOR_ALLOWEDROOTS_0_PATH"));
        assertTrue(form.contains("mount somente leitura"));
        assertTrue(form.contains("type=\"hidden\" th:field=\"*{parserId}\" value=\"java-spring\""));
        assertFalse(form.contains("<select id=\"application-parser\""));
        assertTrue(form.contains("Informe o pacote Java onde ficam as classes da sua aplicação"));
        assertTrue(form.contains("th:field=\"*{basePackage}\" maxlength=\"255\""));
        assertTrue(form.contains("th:if=\"${#lists.isEmpty(allowedRoots)}\""));
        assertTrue(form.contains("name=\"sources[0].rootId\""));
        assertTrue(form.contains("data-control=\"root\" type=\"hidden\""));
        assertTrue(form.contains("gestão dinâmica de fontes (adicionar ou remover linhas) exige JavaScript habilitado"));
        assertTrue(form.contains("fonte inicial quando houver uma raiz configurada"));
        assertTrue(form.contains("type=\"button\" hidden disabled aria-disabled=\"true\" class=\"hidden"));
        assertTrue(form.contains("type=\"button\" hidden disabled aria-disabled=\"true\" data-add-source class=\"hidden"));
        assertTrue(form.contains("th:attr=\"aria-describedby=${#fields.hasErrors('sources') ? 'sources-group-error'"));
        assertTrue(form.contains("id=\"sources-group-error\""));
        assertTrue(form.contains("data-group-error"));
        assertTrue(form.contains("th:field=\"*{sources[__${sourceStat.index}__].initialPositionExplicit}\""));
        assertTrue(form.contains("value=\"BEGINNING\""));
        assertTrue(form.contains("${_csrf.parameterName}"));
        assertTrue(form.contains("${_csrf.token}"));
        assertTrue(form.contains("@{/js/applications.js}"));
        assertTrue(form.contains("/logs/app-a/service.log"));
        assertTrue(form.contains("não informe um caminho do computador host"));
        assertTrue(form.contains("aplicação estiver habilitada"));
        assertTrue(form.contains("leitura histórica"));
        assertTrue(form.contains("<label for=\"application-name\""));
        assertTrue(form.contains("<input id=\"application-name\""));
        assertTrue(form.contains("<label for=\"application-base-package\""));
        assertTrue(form.contains("<input id=\"application-base-package\""));
        assertTrue(form.contains("data-label-for=\"type\""));
        assertTrue(form.contains("data-label-for=\"root\""));
        assertTrue(form.contains("data-label-for=\"path\""));
        assertTrue(form.contains("data-label-for=\"position\""));
        assertTrue(form.contains("data-label-for=\"explicit\""));

        assertTrue(home.contains("@{/applications/connect}"));
        assertTrue(home.contains("@{/applications/new}"));
        assertTrue(header.contains("@{/applications(applicationId=${selectedApplicationId})}"));
        assertTrue(header.contains("@{/applications/connect}"));
        assertTrue(connect.contains("${pageTitle}"));
        assertTrue(connect.contains("${starterDependency}"));
        assertTrue(connect.contains("${localInstallCommand}"));
        assertTrue(connect.contains("${configSnippet}"));
        assertTrue(connect.contains("id=\"starter-dependency\""));
        assertTrue(connect.contains("&lt;dependency&gt;"));
        assertTrue(connect.contains("Copiar dependência"));
        assertTrue(connect.contains("data-copy-target=\"starter-dependency\""));
        assertTrue(connect.contains("data-select-fallback=\"starter-dependency-text\""));
        assertTrue(connect.contains("logcontext.advertised-base-url"));
        assertTrue(connect.contains("/log-context/v1"));
        assertTrue(connect.contains("endereço do monitor sem path"));
        assertTrue(connect.contains("próprio ambiente do processo"));
        assertTrue(connect.contains("logcontext.allowed-monitor-targets=host.docker.internal:8090,host.docker.internal:8080"));
        assertTrue(connect.contains("MONITOR_INTEGRATION_ALLOWED_TARGETS=host.docker.internal:8080"));
        assertTrue(connect.contains("MONITOR_INTEGRATION_TOKEN"));
        assertTrue(connect.contains("LOGCONTEXT_INTEGRATION_TOKEN"));
        assertTrue(connect.contains("32 a 512 caracteres"));
        assertTrue(connect.contains("tanto pelo destino do monitor quanto pelo endereço anunciado"));
        assertTrue(connect.contains("mvn -pl logcontext-protocol,logcontext-spring-boot-starter -am install"));
        assertTrue(connect.contains("logcontext.integration-token=${LOGCONTEXT_INTEGRATION_TOKEN}"));
        assertTrue(connect.contains("O monitor reconhece a aplicação quando ela inicia."));
        assertTrue(connect.contains("127.0.0.1"));
        assertTrue(connect.contains("lista de endereços permitidos"));
        assertTrue(connect.contains("data-copy-target"));
        assertTrue(connect.contains("data-select-fallback"));
        assertTrue(connect.contains("readonly"));
        assertTrue(connect.contains("O valor do token não é mostrado nem copiado"));
        assertFalse(connect.contains("th:utext"));
        assertFalse(connect.contains("applicationKey}"));
        assertFalse(connect.contains("integration-token=actual"));
        assertFalse(list.contains("th:utext"));
        assertFalse(form.contains("th:utext"));
        assertFalse(list.contains("<script"));
        assertFalse(form.contains("https://"));
        assertFalse(list.contains("https://"));
        assertFalse(form.contains("stackTrace"));
        assertFalse(form.contains("exception"));
    }

    @Test
    void integratedEditorKeepsBindingCsrfAndAssociatedErrorsWithoutSecrets() throws IOException {
        String form = readTemplate("templates/applications/integrated-form.html");

        assertTrue(form.contains("fragments/layout :: layout('Editar aplicação integrada', ~{::main})"));
        assertTrue(form.contains("th:object=\"${integrationForm}\""));
        assertTrue(form.contains("@{/applications/integrated/{id}(id=${integrationApplicationId})}"));
        assertTrue(form.contains("@{/incidents(applicationId=${integrationApplicationId})}"));
        assertTrue(form.contains("method=\"post\""));
        assertTrue(form.contains("${_csrf.parameterName}"));
        assertTrue(form.contains("${_csrf.token}"));
        assertTrue(form.contains("th:field=\"*{name}\""));
        assertTrue(form.contains("th:field=\"*{basePackage}\""));
        assertTrue(form.contains("th:field=\"*{version}\""));
        assertTrue(form.contains("th:errors=\"*{name}\""));
        assertTrue(form.contains("th:errors=\"*{basePackage}\""));
        assertTrue(form.contains("th:errors=\"*{version}\""));
        assertTrue(form.contains("#fields.hasGlobalErrors()"));
        assertTrue(form.contains("aria-invalid"));
        assertTrue(form.contains("integration-name-help integration-name-error"));
        assertTrue(form.contains("integration-base-package-help integration-base-package-error"));
        assertTrue(form.contains("<label for=\"integration-name\""));
        assertTrue(form.contains("<input id=\"integration-name\""));
        assertTrue(form.contains("<label for=\"integration-base-package\""));
        assertTrue(form.contains("<input id=\"integration-base-package\""));
        assertFalse(form.contains("th:utext"));
        assertFalse(form.contains("integration-token"));
        assertFalse(form.contains("applicationKey"));
        assertFalse(form.contains("<script"));
    }

    @Test
    void sourceReindexMapsEveryUiControlToItsActualFormProperty() throws IOException {
        String script = readTemplate("static/js/applications.js");
        String form = readTemplate("templates/applications/form.html");
        String sourceTemplate = form.substring(form.indexOf("<template id=\"source-template\">"),
                form.indexOf("</template>", form.indexOf("<template id=\"source-template\">")));

        assertTrue(script.contains("type: \"type\""));
        assertTrue(script.contains("root: \"rootId\""));
        assertTrue(script.contains("path: \"relativePath\""));
        assertTrue(script.contains("position: \"initialPosition\""));
        assertTrue(script.contains("explicit: \"initialPositionExplicit\""));
        assertTrue(script.contains("const fieldName = sourceFieldNames[field]"));
        assertTrue(script.contains("if (!fieldName) return"));
        assertTrue(script.contains("control.name = `sources[${index}].${fieldName}`"));
        assertFalse(script.contains("field === \"explicit\" ? \"initialPositionExplicit\" : field"));
        assertTrue(sourceTemplate.contains("<select data-control=\"type\""));
        assertTrue(sourceTemplate.contains("data-label-for=\"type\""));
        assertTrue(sourceTemplate.contains("data-help-id=\"type\""));
        assertTrue(sourceTemplate.contains("value=\"FILE\" selected"));
        assertTrue(sourceTemplate.contains("value=\"DIRECTORY\""));
        assertTrue(sourceTemplate.contains("data-control=\"root\""));
        assertTrue(sourceTemplate.contains("data-control=\"path\""));
        assertTrue(sourceTemplate.contains("data-control=\"position\""));
        assertTrue(sourceTemplate.contains("data-control=\"explicit\""));
    }

    @Test
    void sourceEditorLimitsRowsAndUsesTextNodesInsteadOfHtmlInjection() throws IOException {
        String script = readTemplate("static/js/applications.js");
        String form = readTemplate("templates/applications/form.html");

        assertTrue(script.contains("const maxSources = 10"));
        assertTrue(script.contains("const sourceMinimum = 1"));
        assertTrue(script.contains("navigator.clipboard.writeText(source.textContent)"));
        assertTrue(script.contains("fallback.hidden = false"));
        assertTrue(script.contains("field.select()"));
        assertTrue(script.contains("Copiado para a área de transferência."));
        assertFalse(script.contains("createElement"));
        assertTrue(script.contains("textContent"));
        assertTrue(script.contains("cloneNode(true)"));
        assertTrue(script.contains("row.remove()"));
        assertTrue(script.contains("currentRows.length <= sourceMinimum"));
        assertTrue(script.contains("const shouldHide = total <= sourceMinimum"));
        assertTrue(script.contains("remove.hidden = shouldHide"));
        assertTrue(script.contains("remove.classList.toggle(\"hidden\", shouldHide)"));
        assertTrue(script.contains("remove.disabled = total <= sourceMinimum"));
        assertTrue(script.contains("remove.disabled = false"));
        assertTrue(script.contains("addButton.hidden = false"));
        assertTrue(script.contains("if (currentRows.length <= sourceMinimum)"));
        assertTrue(script.contains("row.remove();"));
        assertTrue(script.indexOf("row.remove();") < script.indexOf("reindex();", script.indexOf("row.remove();")));
        assertTrue(script.contains("addButton.classList.remove(\"hidden\")"));
        assertTrue(script.contains(".focus()"));
        assertTrue(script.contains("`_sources[${index}].initialPositionExplicit`"));
        assertFalse(script.contains("innerHTML"));
        assertFalse(script.contains("outerHTML"));
        assertTrue(form.contains("data-add-source"));
        assertTrue(form.contains("data-remove-source"));
        assertTrue(form.contains("<fieldset"));
    }

    private static String readTemplate(String resourcePath) throws IOException {
        try (InputStream stream = ApplicationsTemplateStructureTest.class.getClassLoader()
                .getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IOException("Recurso não encontrado: " + resourcePath);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
