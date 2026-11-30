package dev.logcontext.monitor.adapter.in.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

@ControllerAdvice
public class ApplicationExceptionHandler {
    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<String> invalidBody() { return ResponseEntity.badRequest().body("Solicitação inválida."); }
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<String> invalidArgument() {
        return ResponseEntity.badRequest().body("Solicitação inválida.");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<String> status(ResponseStatusException exception) {
        HttpStatus status = HttpStatus.resolve(exception.getStatusCode().value());
        if (status == null) status = HttpStatus.INTERNAL_SERVER_ERROR;
        return ResponseEntity.status(status).body(status == HttpStatus.NOT_FOUND ? "Recurso não encontrado."
                : status.is5xxServerError() ? "Erro interno."
                : status == HttpStatus.BAD_REQUEST ? "Solicitação inválida." : "Solicitação rejeitada.");
    }
}
