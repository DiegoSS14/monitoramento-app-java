package dev.logcontext.monitor.integration.adapter.in.web;

import dev.logcontext.monitor.application.target.TargetApplicationException;
import dev.logcontext.monitor.application.target.TargetErrorCode;
import dev.logcontext.monitor.core.model.ApplicationValidation;
import dev.logcontext.monitor.integration.application.IntegratedApplicationManagementService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.InitBinder;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/applications/integrated")
public class IntegratedApplicationsController {
    private final IntegratedApplicationManagementService service;

    public IntegratedApplicationsController(IntegratedApplicationManagementService service) { this.service = service; }

    @ModelAttribute
    void csrf(HttpServletRequest request) {
        Object token = request.getAttribute(CsrfToken.class.getName());
        if (token instanceof CsrfToken csrf) csrf.getToken();
    }

    @InitBinder("integrationForm")
    void binding(WebDataBinder binder) { binder.setAllowedFields("name", "basePackage", "version"); }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable UUID id, Model model) {
        var application = service.find(id);
        var form = new IntegrationForm();
        form.setName(application.name());
        form.setBasePackage(application.basePackage());
        form.setVersion(application.version());
        model.addAttribute("integrationForm", form);
        populate(model, id);
        return "applications/integrated-form";
    }

    @PostMapping("/{id}")
    public String update(@PathVariable UUID id, @ModelAttribute("integrationForm") IntegrationForm form,
                         BindingResult errors, Model model) {
        service.find(id);
        if (!ApplicationValidation.isValidName(form.getName())) {
            errors.rejectValue("name", "invalid", "Informe um nome de até 80 caracteres.");
        }
        if (!ApplicationValidation.isValidBasePackage(form.getBasePackage())) {
            errors.rejectValue("basePackage", "invalid", "Informe um pacote Java válido.");
        }
        if (!errors.hasErrors()) {
            try {
                service.edit(id, form.getName(), form.getBasePackage(), form.getVersion());
            } catch (TargetApplicationException failure) {
                if (failure.code() != TargetErrorCode.VERSION_CONFLICT) throw failure;
                errors.reject("conflict", "Configuração alterada. Recarregue antes de salvar.");
            }
        }
        if (errors.hasErrors()) { populate(model, id); return "applications/integrated-form"; }
        return "redirect:/incidents?applicationId=" + id;
    }

    @PostMapping("/{id}/enabled")
    public String enabled(@PathVariable UUID id, @RequestParam boolean enabled, @RequestParam long expectedVersion,
                          RedirectAttributes redirect) {
        service.setEnabled(id, enabled, expectedVersion);
        redirect.addFlashAttribute("applicationStateMessage", enabled
                ? "Aplicação habilitada. O monitoramento pode retomar."
                : "Aplicação desabilitada. Monitoramento pausado; histórico preservado.");
        return "redirect:/applications?applicationId=" + id;
    }

    @ExceptionHandler(TargetApplicationException.class)
    ResponseEntity<Void> safeError(TargetApplicationException failure) {
        HttpStatus status = switch (failure.code()) {
            case APPLICATION_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case VERSION_CONFLICT, ENABLED_LIMIT_REACHED, INGESTION_ACTIVE -> HttpStatus.CONFLICT;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status).build();
    }

    private void populate(Model model, UUID id) {
        model.addAttribute("integrationApplicationId", id);
        model.addAttribute("selectedApplicationId", id);
        model.addAttribute("pageTitle", "Editar aplicação integrada");
    }
}
