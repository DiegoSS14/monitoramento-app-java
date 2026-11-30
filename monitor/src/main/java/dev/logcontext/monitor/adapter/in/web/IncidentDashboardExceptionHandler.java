package dev.logcontext.monitor.adapter.in.web;

import dev.logcontext.monitor.application.incident.IncidentDashboardException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

@ControllerAdvice
public class IncidentDashboardExceptionHandler {
    @ExceptionHandler(IncidentDashboardException.class)
    public ResponseEntity<String> dashboardFailure(IncidentDashboardException exception) {
        return switch (exception.code()) {
            case NOT_FOUND -> ResponseEntity.status(HttpStatus.NOT_FOUND).body("Recurso não encontrado.");
            case INVALID_QUERY -> ResponseEntity.badRequest().body("Solicitação inválida.");
            case STATUS_CONFLICT -> ResponseEntity.status(HttpStatus.CONFLICT)
                    .body("O incidente foi alterado em outra operação. Recarregue e tente novamente.");
        };
    }
}
