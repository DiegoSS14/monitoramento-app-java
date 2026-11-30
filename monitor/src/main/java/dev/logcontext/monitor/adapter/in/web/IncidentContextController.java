package dev.logcontext.monitor.adapter.in.web;

import dev.logcontext.monitor.application.context.ContextGenerationService;
import dev.logcontext.monitor.application.context.ContextNotFoundException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@RestController
@RequestMapping("/incidents")
public final class IncidentContextController {
    private final ContextGenerationService contexts;
    public IncidentContextController(ContextGenerationService contexts) { this.contexts = contexts; }

    @GetMapping(value = "/{id}/context", produces = "text/plain;charset=UTF-8")
    public ResponseEntity<String> context(@PathVariable UUID id,
                                          @RequestParam(required = false) UUID applicationId) {
        try {
            return ResponseEntity.ok().contentType(new MediaType("text", "plain", StandardCharsets.UTF_8))
                    .cacheControl(CacheControl.noStore()).header(HttpHeaders.PRAGMA, "no-cache")
                    .body(contexts.generate(id, applicationId));
        } catch (ContextNotFoundException absent) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.TEXT_PLAIN)
                    .cacheControl(CacheControl.noStore()).body("Recurso não encontrado.");
        } catch (RuntimeException failure) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).contentType(MediaType.TEXT_PLAIN)
                    .cacheControl(CacheControl.noStore()).body("Erro interno.");
        }
    }
}
