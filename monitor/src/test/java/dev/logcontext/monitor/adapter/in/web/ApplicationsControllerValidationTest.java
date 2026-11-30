package dev.logcontext.monitor.adapter.in.web;

import dev.logcontext.monitor.application.target.TargetApplicationUseCases;
import dev.logcontext.monitor.core.port.LogSourceAccess;
import org.junit.jupiter.api.Test;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ApplicationsControllerValidationTest {
    @Test
    void sourceValidationErrorsAreAssociatedWithMatchingFormFields() {
        LogSourceAccess sourceAccess = mock(LogSourceAccess.class);
        when(sourceAccess.allowedRoots()).thenReturn(List.of());
        ApplicationsController controller = new ApplicationsController(mock(TargetApplicationUseCases.class), sourceAccess);
        ApplicationForm form = new ApplicationForm();
        form.setName("app");
        form.setBasePackage("dev.example.app");
        ApplicationForm.SourceForm source = new ApplicationForm.SourceForm();
        source.setRelativePath(" ");
        form.setSources(List.of(source));
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(form, "applicationForm");

        controller.create(form, binding, new ExtendedModelMap(), new RedirectAttributesModelMap());

        assertThat(binding.getFieldErrors()).extracting("field")
                .contains("sources[0].type", "sources[0].rootId", "sources[0].relativePath");
        assertThat(binding.getFieldErrors()).extracting(error -> error.getDefaultMessage())
                .doesNotContain(" ").allSatisfy(message -> assertThat(message).doesNotContain("app"));
    }

    @Test
    void relativePathOverLimitGetsFieldErrorWithoutEchoingSubmittedValue() {
        LogSourceAccess sourceAccess = mock(LogSourceAccess.class);
        when(sourceAccess.allowedRoots()).thenReturn(List.of());
        ApplicationsController controller = new ApplicationsController(mock(TargetApplicationUseCases.class), sourceAccess);
        ApplicationForm form = new ApplicationForm();
        form.setName("app");
        form.setBasePackage("dev.example.app");
        ApplicationForm.SourceForm source = new ApplicationForm.SourceForm();
        source.setType(dev.logcontext.monitor.core.model.SourceType.FILE);
        source.setRootId("root");
        source.setRelativePath("x".repeat(1025));
        form.setSources(List.of(source));
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(form, "applicationForm");

        controller.create(form, binding, new ExtendedModelMap(), new RedirectAttributesModelMap());

        assertThat(binding.getFieldError("sources[0].relativePath").getDefaultMessage())
                .isEqualTo("O caminho relativo deve ter no máximo 1024 caracteres.");
        assertThat(binding.getFieldError("sources[0].relativePath").getDefaultMessage()).doesNotContain("x".repeat(50));
    }
}
