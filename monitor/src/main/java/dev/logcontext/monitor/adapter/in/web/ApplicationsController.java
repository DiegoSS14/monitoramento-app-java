package dev.logcontext.monitor.adapter.in.web;

import dev.logcontext.monitor.application.target.TargetApplicationException;
import dev.logcontext.monitor.application.target.TargetApplicationUseCases;
import dev.logcontext.monitor.application.target.TargetApplicationUseCases.CreateApplication;
import dev.logcontext.monitor.application.target.TargetApplicationUseCases.SourceInput;
import dev.logcontext.monitor.application.target.TargetApplicationUseCases.UpdateApplication;
import dev.logcontext.monitor.application.target.TargetErrorCode;
import dev.logcontext.monitor.core.model.AllowedLogRoot;
import dev.logcontext.monitor.core.model.ApplicationValidation;
import dev.logcontext.monitor.core.model.InitialPosition;
import dev.logcontext.monitor.core.model.LogSource;
import dev.logcontext.monitor.core.model.MonitoredApplication;
import dev.logcontext.monitor.core.model.SourceType;
import dev.logcontext.monitor.core.port.LogSourceAccess;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.UUID;

@Controller
@RequestMapping("/applications")
public class ApplicationsController {
    private final TargetApplicationUseCases applications;
    private final LogSourceAccess sourceAccess;
    @org.springframework.beans.factory.annotation.Autowired
    private dev.logcontext.monitor.integration.application.IntegrationUseCases integrations;

    public ApplicationsController(TargetApplicationUseCases applications, LogSourceAccess sourceAccess) {
        this.applications = applications;
        this.sourceAccess = sourceAccess;
    }
    @ModelAttribute
    void initializeCsrf(jakarta.servlet.http.HttpServletRequest request) {
        Object token = request.getAttribute(org.springframework.security.web.csrf.CsrfToken.class.getName());
        if (token instanceof org.springframework.security.web.csrf.CsrfToken csrf) csrf.getToken();
    }

    @InitBinder("applicationForm")
    void configureApplicationFormBinding(WebDataBinder binder) {
        binder.setAllowedFields("name", "basePackage", "parserId", "version", "sources[*].type",
                "sources[*].rootId", "sources[*].relativePath", "sources[*].initialPosition",
                "sources[*].initialPositionExplicit");
    }

    @GetMapping
    public String list(@RequestParam(required = false) UUID applicationId, Model model) {
        List<MonitoredApplication> entries = applications.listApplications().stream()
                .map(this::configuredSourcesOnly).toList();
        var integrated = integrations == null ? List.<dev.logcontext.monitor.integration.model.IntegratedApplication>of() : integrations.listApplications();
        if (applicationId != null && entries.stream().noneMatch(item -> item.id().equals(applicationId))
                && integrated.stream().noneMatch(item -> item.id().equals(applicationId))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        model.addAttribute("applications", entries);
        model.addAttribute("integratedApplications", integrated);
        model.addAttribute("selectedApplicationId", applicationId);
        model.addAttribute("pageTitle", "Aplicações monitoradas");
        return "applications/list";
    }

    @GetMapping("/new")
    public String newApplication(Model model) {
        model.addAttribute("applicationForm", new ApplicationForm());
        populateForm(model, false);
        return "applications/form";
    }

    @GetMapping("/connect")
    public String connect(Model model) {
        model.addAttribute("pageTitle", "Conectar aplicação");
        model.addAttribute("starterDependency", "<dependency>\n  <groupId>dev.logcontext</groupId>\n  <artifactId>logcontext-spring-boot-starter</artifactId>\n  <version>0.2.0-SNAPSHOT</version>\n</dependency>");
        model.addAttribute("localInstallCommand", "mvn -pl logcontext-protocol,logcontext-spring-boot-starter -am install");
        model.addAttribute("configSnippet", "logcontext.enabled=true\nlogcontext.monitor-url=http://127.0.0.1:8080\nlogcontext.application-id=pedidos-api\nlogcontext.base-package=com.exemplo.pedidos\nlogcontext.integration-token=${LOGCONTEXT_INTEGRATION_TOKEN}");
        return "applications/connect";
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        MonitoredApplication application = applications.findApplication(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("applicationForm", from(configuredSourcesOnly(application)));
        model.addAttribute("applicationId", id);
        model.addAttribute("selectedApplicationId", id);
        model.addAttribute("editingEnabled", application.enabled());
        populateForm(model, true);
        return "applications/form";
    }

    @PostMapping
    public String create(@ModelAttribute("applicationForm") ApplicationForm form, BindingResult binding,
                         Model model, RedirectAttributes redirect) {
        if (binding.hasErrors() || !validateForm(form, binding)) {
            populateForm(model, false);
            return "applications/form";
        }
        try {
            MonitoredApplication created = applications.create(command(form));
            redirect.addAttribute("applicationId", created.id());
            redirect.addFlashAttribute("workflowMessage", "Aplicação cadastrada. Confira a origem abaixo; novos incidentes aparecerão nesta área.");
            return "redirect:/incidents";
        } catch (TargetApplicationException exception) {
            binding.reject("application." + exception.code().name(), safeMessage(exception.code()));
            populateForm(model, false);
            return "applications/form";
        }
    }

    @PostMapping("/{id}")
    public String update(@PathVariable UUID id, @ModelAttribute("applicationForm") ApplicationForm form,
                         BindingResult binding, Model model, RedirectAttributes redirect) {
        if (binding.hasErrors() || !validateForm(form, binding)) {
            model.addAttribute("applicationId", id);
            model.addAttribute("selectedApplicationId", id);
            model.addAttribute("editingEnabled", applications.findApplication(id).map(MonitoredApplication::enabled).orElse(false));
            populateForm(model, true);
            return "applications/form";
        }
        try {
            MonitoredApplication updated = applications.update(id, new UpdateApplication(form.getName(),
                    form.getBasePackage(), form.getParserId(), form.getVersion(), sourceInputs(form)));
            redirect.addAttribute("applicationId", updated.id());
            redirect.addFlashAttribute("workflowMessage", "Configuração salva. O estado de habilitação foi preservado.");
            return "redirect:/incidents";
        } catch (TargetApplicationException exception) {
            if (exception.code() == TargetErrorCode.APPLICATION_NOT_FOUND) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            binding.reject("application." + exception.code().name(), safeMessage(exception.code()));
            model.addAttribute("applicationId", id);
            model.addAttribute("selectedApplicationId", id);
            model.addAttribute("editingEnabled", applications.findApplication(id).map(MonitoredApplication::enabled).orElse(false));
            populateForm(model, true);
            return "applications/form";
        }
    }

    @PostMapping("/{id}/enabled")
    public String setEnabled(@PathVariable UUID id, @RequestParam boolean enabled,
                             @RequestParam long expectedVersion, RedirectAttributes redirect) {
        try {
            MonitoredApplication changed = applications.setEnabled(id, enabled, expectedVersion);
            redirect.addAttribute("applicationId", changed.id());
            redirect.addFlashAttribute("applicationStateMessage", changed.enabled()
                    ? "Aplicação habilitada. O monitoramento pode retomar."
                    : "Aplicação desabilitada. Monitoramento pausado; histórico preservado.");
        } catch (TargetApplicationException exception) {
            if (exception.code() == TargetErrorCode.APPLICATION_NOT_FOUND) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            redirect.addFlashAttribute("globalError", safeMessage(exception.code()));
            redirect.addAttribute("applicationId", id);
        }
        return "redirect:/applications";
    }

    private void populateForm(Model model, boolean edit) {
        model.addAttribute("allowedRoots", sourceAccess.allowedRoots());
        model.addAttribute("isEdit", edit);
        model.addAttribute("pageTitle", edit ? "Editar aplicação" : "Nova aplicação");
    }

    private boolean validateForm(ApplicationForm form, BindingResult binding) {
        boolean valid = true;
        if (!ApplicationValidation.isValidName(form.getName())) {
            binding.rejectValue("name", "application.invalidName", "Informe um nome válido (até 80 caracteres).");
            valid = false;
        }
        if (!ApplicationValidation.isValidBasePackage(form.getBasePackage())) {
            binding.rejectValue("basePackage", "application.invalidBasePackage", "Informe um pacote Java válido.");
            valid = false;
        }
        if (form.getSources() == null || form.getSources().isEmpty()) {
            binding.rejectValue("sources", "application.sourceRequired", "Cadastre ao menos uma fonte.");
            return false;
        }
        for (int index = 0; index < form.getSources().size(); index++) {
            ApplicationForm.SourceForm source = form.getSources().get(index);
            if (source.getType() == null) {
                binding.rejectValue("sources[" + index + "].type", "application.sourceTypeRequired",
                        "Selecione o tipo da fonte.");
                valid = false;
            }
            if (source.getRootId() == null || source.getRootId().isBlank()) {
                binding.rejectValue("sources[" + index + "].rootId", "application.sourceRootRequired",
                        "Selecione uma raiz configurada.");
                valid = false;
            }
            if (source.getRelativePath() == null || source.getRelativePath().isBlank()) {
                binding.rejectValue("sources[" + index + "].relativePath", "application.sourcePathRequired",
                        "Informe o caminho relativo da fonte.");
                valid = false;
            } else if (source.getRelativePath().length() > 1024) {
                binding.rejectValue("sources[" + index + "].relativePath", "application.sourcePathTooLong",
                        "O caminho relativo deve ter no máximo 1024 caracteres.");
                valid = false;
            }
        }
        return valid;
    }

    private CreateApplication command(ApplicationForm form) {
        return new CreateApplication(form.getName(), form.getBasePackage(), form.getParserId(), sourceInputs(form));
    }

    private List<SourceInput> sourceInputs(ApplicationForm form) {
        return form.getSources().stream().map(source -> new SourceInput(source.getType(), source.getRootId(),
                source.getRelativePath(), source.getInitialPosition() == null ? InitialPosition.END
                : source.getInitialPosition(), source.isInitialPositionExplicit())).toList();
    }

    private ApplicationForm from(MonitoredApplication application) {
        ApplicationForm form = new ApplicationForm();
        form.setName(application.name());
        form.setBasePackage(application.basePackage());
        form.setParserId(application.parserId());
        form.setVersion(application.version());
        form.setSources(application.sources().stream().map(source -> {
            ApplicationForm.SourceForm item = new ApplicationForm.SourceForm();
            item.setType(source.type());
            item.setRootId(source.rootId());
            item.setRelativePath(source.relativePath());
            item.setInitialPosition(source.initialPosition());
            item.setInitialPositionExplicit(true);
            return item;
        }).toList());
        return form;
    }

    private MonitoredApplication configuredSourcesOnly(MonitoredApplication application) {
        return new MonitoredApplication(application.id(), application.name(), application.basePackage(),
                application.parserId(), application.enabled(), application.createdAt(), application.updatedAt(),
                application.version(), application.configurationRevision(), application.sources().stream()
                .filter(LogSource::configured).toList());
    }

    private String safeMessage(TargetErrorCode code) {
        return switch (code) {
            case APPLICATION_LIMIT_REACHED -> "O limite de aplicações cadastradas foi atingido.";
            case ENABLED_LIMIT_REACHED -> "O limite de aplicações habilitadas foi atingido.";
            case INVALID_NAME -> "Informe um nome válido.";
            case INVALID_BASE_PACKAGE -> "Informe um pacote Java válido.";
            case INVALID_PARSER -> "Parser não suportado.";
            case SOURCE_REQUIRED -> "Cadastre ao menos uma fonte.";
            case SOURCE_LIMIT_REACHED -> "O limite de fontes por aplicação foi atingido.";
            case INVALID_SOURCE -> "A fonte informada é inválida ou inacessível.";
            case DUPLICATE_SOURCE -> "A mesma fonte foi informada mais de uma vez.";
            case INVALID_ROOT -> "A raiz de logs configurada não está disponível.";
            case VERSION_CONFLICT -> "A aplicação foi alterada em outra operação. Recarregue e tente novamente.";
            case APPLICATION_NOT_FOUND -> "A aplicação não foi encontrada.";
            case INGESTION_ACTIVE -> "Pause a aplicação antes de alterar fontes ou pacote-base.";
        };
    }
}
